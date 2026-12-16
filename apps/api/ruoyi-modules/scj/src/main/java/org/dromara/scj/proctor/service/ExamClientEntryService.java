package org.dromara.scj.proctor.service;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.domain.ScjExamRoom;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamRoomMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.exam.service.ExamService;
import org.dromara.scj.proctor.domain.ExamClientDtos;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.domain.ScjExamEntryCode;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.dromara.scj.proctor.mapper.ScjExamEntryCodeMapper;
import org.dromara.scj.proctor.support.ExamClientPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考试客户端双通道入场：监考扫码授权、考前一次性密码。
 *
 * <p>二维码与入场票据只以随机串作 Redis 键，客户端令牌只落 SHA-256；
 * 明文密码和明文令牌都不写库、不进日志。
 */
@Service
@RequiredArgsConstructor
public class ExamClientEntryService {

    private static final String TICKET_KEY = "scj:exam:entry:ticket:";
    private static final String QR_KEY = "scj:exam:entry:qr:";
    private static final String QR_CURRENT_KEY = "scj:exam:entry:qr-current:";
    private static final String DELIVERY_KEY = "scj:exam:entry:token:";
    private static final String PWD_FAIL_KEY = "scj:exam:entry:pwd-fail:";
    private static final String PWD_LOCK_KEY = "scj:exam:entry:pwd-lock:";
    private static final String ONLINE_KEY = "scj:online:";

    private static final Duration TICKET_TTL = Duration.ofMinutes(10);
    private static final Duration QR_TTL = Duration.ofSeconds(60);
    private static final Duration DELIVERY_TTL = Duration.ofMinutes(10);
    private static final Duration PWD_LOCK_TTL = Duration.ofMinutes(10);
    private static final int PWD_MAX_FAILURES = 5;

    private final ScjExamClientSessionMapper clientSessionMapper;
    private final ScjExamEntryCodeMapper entryCodeMapper;
    private final ScjExamSeatMapper seatMapper;
    private final ScjExamSessionMapper sessionMapper;
    private final ScjExamRoomMapper roomMapper;
    private final ScjExamIncidentMapper incidentMapper;
    private final ActivityService activityService;
    private final ExamService examService;
    private final ExamClientTokenService tokenService;
    private final UserService userService;
    private final UserRateGuard rateGuard;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> start(ExamClientDtos.EntryStartBo bo) {
        if (bo == null || bo.activityId() == null) {
            throw new ServiceException("缺少活动编号");
        }
        rateGuard.require("client-entry", 20, 60);
        ScjActivity activity = activityService.getById(bo.activityId());
        if (!"exam".equals(activity.getKind())) {
            throw new ServiceException("本活动无需考试客户端");
        }
        if (!"published".equals(activity.getStatus())) {
            throw new ServiceException("活动未发布");
        }
        Date now = new Date();
        if (activity.getEndAt() != null && now.after(activity.getEndAt())) {
            throw new ServiceException("活动已结束");
        }
        if (!ExamClientPolicy.CONSENT_VERSION.equals(bo.consentVersion())) {
            throw new ServiceException("知情同意版本已更新，请重新阅读并同意");
        }
        String deviceId = bo.deviceId() == null ? "" : bo.deviceId().trim().toLowerCase();
        if (!ExamClientPolicy.isDeviceIdFormat(deviceId)) {
            throw new ServiceException("设备标识格式不正确");
        }
        Long userId = LoginHelper.getUserId();
        SeatAndSession found = findSeatAndSession(activity.getId(), userId);
        ScjExamSession session = found.session();
        ScjExamSeat seat = found.seat();
        if (!"published".equals(session.getStatus())) {
            throw new ServiceException("closed".equals(session.getStatus())
                ? "本场考试已归档，无法入场" : "考试场次尚未发布，请等待监考教师发布");
        }
        if (now.after(session.getEndAt())) {
            throw new ServiceException("本场考试已结束");
        }

        ScjExamClientSession client = clientSessionMapper.selectOne(Wrappers.lambdaQuery(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getSessionId, session.getId())
            .eq(ScjExamClientSession::getUserId, userId)
            .last("limit 1"));
        boolean sameDevice = client != null && deviceId.equals(client.getDeviceId());
        boolean tokenValid = client != null && client.getTokenExpiresAt() != null
            && client.getTokenExpiresAt().after(now);
        boolean resuming = client != null && "authorized".equals(client.getStatus())
            && sameDevice && tokenValid;
        if (client != null && "authorized".equals(client.getStatus()) && !sameDevice) {
            tokenService.revoke(client);
            RedisUtils.deleteObject(ONLINE_KEY + client.getActivityId() + ":" + client.getUserId());
            insertIncident(client, "client_tamper", "critical", "device_changed");
            resetToPending(client);
        } else if (!resuming) {
            resetToPending(client);
        }

        if (client == null) {
            client = new ScjExamClientSession();
            client.setActivityId(activity.getId());
            client.setSessionId(session.getId());
            client.setUserId(userId);
            client.setDeviceId(deviceId);
            client.setClientVersion(trim(bo.clientVersion(), 32));
            client.setOsVersion(trim(bo.osVersion(), 64));
            client.setConsentVersion(ExamClientPolicy.CONSENT_VERSION);
            client.setConsentAt(now);
            client.setStatus("pending");
            client.setRiskLevel("none");
            clientSessionMapper.insert(client);
        } else {
            client.setActivityId(activity.getId());
            client.setSessionId(session.getId());
            client.setDeviceId(deviceId);
            client.setClientVersion(trim(bo.clientVersion(), 32));
            client.setOsVersion(trim(bo.osVersion(), 64));
            client.setConsentVersion(ExamClientPolicy.CONSENT_VERSION);
            client.setConsentAt(now);
            clientSessionMapper.updateById(client);
        }

        if (resuming) {
            client.setStatus("authorized");
            client.setEntryMode("resume");
            clientSessionMapper.updateById(client);
            String token = tokenService.issue(client);
            String ticket = newTicket(client.getId());
            RedisUtils.setCacheObject(DELIVERY_KEY + ticket, token, DELIVERY_TTL);
            return response(client, ticket, rotateQr(ticket), seat, activity, session);
        }

        client.setStatus("pending");
        clientSessionMapper.updateById(client);
        String ticket = newTicket(client.getId());
        QrToken qr = rotateQr(ticket);
        Map<String, Object> data = response(client, ticket, qr, seat, activity, session);
        data.put("status", "pending");
        return data;
    }

    public Map<String, Object> refreshQr(String entryTicket) {
        ScjExamClientSession client = studentByTicket(entryTicket);
        if (!"pending".equals(client.getStatus())) {
            throw new ServiceException("当前入场状态不能刷新二维码");
        }
        QrToken qr = rotateQr(entryTicket);
        client.setQrRotatedAt(new Date());
        clientSessionMapper.updateById(client);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("qrToken", qr.token());
        data.put("qrExpiresAt", qr.expiresAt());
        data.put("status", client.getStatus());
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    public Map<String, Object> status(String entryTicket) {
        String value = RedisUtils.getCacheObject(TICKET_KEY + entryTicket);
        if (StringUtils.isBlank(value)) {
            return statusResponse("expired", null, null, "入场票据已过期，请重新开始入场", null);
        }
        ScjExamClientSession client = clientSessionMapper.selectById(Long.valueOf(value));
        if (client == null) {
            return statusResponse("expired", null, null, "入场票据已失效，请重新开始入场", null);
        }
        tokenService.requireOwner(client);
        String status = client.getStatus();
        ScjExamSession session = client.getSessionId() == null ? null : sessionMapper.selectById(client.getSessionId());
        if ("authorized".equals(status)) {
            String token = RedisUtils.getCacheObject(DELIVERY_KEY + entryTicket);
            if (StringUtils.isBlank(token)) {
                token = tokenService.issue(client);
                RedisUtils.setCacheObject(DELIVERY_KEY + entryTicket, token, DELIVERY_TTL);
            }
            return statusResponse(status, client.getSessionId(), token, "", session);
        }
        String message = "rejected".equals(status) ? "监考已拒绝本次入场，请联系监考教师" : "";
        return statusResponse(status, client.getSessionId(), null, message, session);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> password(String entryTicket, String rawPassword) {
        ScjExamClientSession client = studentByTicket(entryTicket);
        if (!"pending".equals(client.getStatus())) {
            throw new ServiceException("当前入场状态不能使用考试密码");
        }
        String lockKey = PWD_LOCK_KEY + client.getSessionId() + ":" + client.getUserId();
        if (RedisUtils.isExistsObject(lockKey)) {
            throw new ServiceException("考试密码错误次数过多，请 10 分钟后再试");
        }
        String normalized = ExamClientPolicy.normalizeEntryCode(rawPassword);
        if (normalized.isEmpty()) {
            throw new ServiceException("请输入考试密码");
        }
        ScjExamEntryCode code = entryCodeMapper.selectOne(Wrappers.lambdaQuery(ScjExamEntryCode.class)
            .eq(ScjExamEntryCode::getSessionId, client.getSessionId())
            .eq(ScjExamEntryCode::getUserId, client.getUserId())
            .last("limit 1"));
        Date now = new Date();
        if (code == null || !"active".equals(code.getStatus()) || code.getExpiresAt() == null
            || code.getExpiresAt().before(now)) {
            if (code != null && "active".equals(code.getStatus())) {
                code.setStatus("expired");
                entryCodeMapper.updateById(code);
            }
            throw new ServiceException("考试密码已失效，请联系监考教师");
        }
        if (!BCrypt.checkpw(normalized, code.getCodeHash())) {
            recordFailure(code, lockKey, client);
            throw new ServiceException("考试密码错误");
        }
        RedisUtils.deleteObject(PWD_FAIL_KEY + client.getSessionId() + ":" + client.getUserId());
        RedisUtils.deleteObject(lockKey);

        examService.checkIn(client.getSessionId(), client.getUserId(), false);

        code.setStatus("used");
        code.setUsedAt(now);
        entryCodeMapper.updateById(code);

        clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getId, client.getId())
            .set(ScjExamClientSession::getStatus, "authorized")
            .set(ScjExamClientSession::getEntryMode, "password")
            .set(ScjExamClientSession::getAuthorizedAt, now));
        client.setStatus("authorized");
        client.setEntryMode("password");
        String token = tokenService.issue(client);
        RedisUtils.setCacheObject(DELIVERY_KEY + entryTicket, token, DELIVERY_TTL);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "authorized");
        data.put("clientToken", token);
        data.put("sessionId", client.getSessionId());
        data.put("serverTime", System.currentTimeMillis());
        data.put("message", "");
        return data;
    }

    public Map<String, Object> preview(String qrToken) {
        ScjExamClientSession client = clientByQr(qrToken);
        ScjActivity activity = requireTeacher(client);
        ScjExamSession session = examService.getSession(client.getSessionId());
        ScjExamSeat seat = examService.mySeat(client.getSessionId(), client.getUserId());
        ScjExamRoom room = session.getRoomId() == null ? null : roomMapper.selectById(session.getRoomId());
        long ttl = RedisUtils.getTimeToLive(QR_KEY + ExamClientPolicy.sha256Hex(qrToken.trim()));
        long expiresAt = ttl > 0 ? System.currentTimeMillis() + ttl : System.currentTimeMillis() + QR_TTL.toMillis();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("activityId", client.getActivityId());
        data.put("sessionId", client.getSessionId());
        data.put("userId", client.getUserId());
        data.put("studentName", nickname(client.getUserId()));
        data.put("seatNo", seat == null ? "" : seat.getSeatNo());
        data.put("ticketNo", seat == null ? "" : seat.getTicketNo());
        data.put("room", room == null ? "" : ((room.getBuilding() == null ? "" : room.getBuilding())
            + " " + (room.getRoomNo() == null ? "" : room.getRoomNo())).trim());
        data.put("status", client.getStatus());
        data.put("expiresAt", expiresAt);
        return data;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> authorize(String qrToken, String action, String note) {
        ScjExamClientSession client = clientByQr(qrToken);
        ScjActivity activity = requireTeacher(client);
        if (!"pending".equals(client.getStatus())) {
            throw new ServiceException("该二维码已处理");
        }
        Date now = new Date();
        if ("reject".equals(action)) {
            int updated = clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
                .eq(ScjExamClientSession::getId, client.getId())
                .eq(ScjExamClientSession::getStatus, "pending")
                .set(ScjExamClientSession::getStatus, "rejected")
                .set(ScjExamClientSession::getAuthorizedBy, LoginHelper.getUserId())
                .set(ScjExamClientSession::getAuthorizedAt, now));
            if (updated == 0) {
                throw new ServiceException("该二维码已处理");
            }
            if (StringUtils.isNotBlank(note)) {
                insertIncident(client, "entry_rejected", "info", ExamClientPolicy.truncateDetail(note.trim()));
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("status", "rejected");
            data.put("message", StringUtils.isBlank(note) ? "已拒绝该考生入场" : note.trim());
            return data;
        }
        if (!"approve".equals(action)) {
            throw new ServiceException("授权动作只能是 approve 或 reject");
        }
        examService.checkIn(client.getSessionId(), client.getUserId(), false);
        int updated = clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getId, client.getId())
            .eq(ScjExamClientSession::getStatus, "pending")
            .set(ScjExamClientSession::getStatus, "authorized")
            .set(ScjExamClientSession::getEntryMode, "qr")
            .set(ScjExamClientSession::getAuthorizedBy, LoginHelper.getUserId())
            .set(ScjExamClientSession::getAuthorizedAt, now));
        if (updated == 0) {
            throw new ServiceException("该二维码已处理");
        }
        client.setStatus("authorized");
        client.setEntryMode("qr");
        String ticket = ticketOfQr(qrToken);
        String token = tokenService.issue(client);
        RedisUtils.setCacheObject(DELIVERY_KEY + ticket, token, DELIVERY_TTL);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "authorized");
        data.put("activityId", activity.getId());
        data.put("sessionId", client.getSessionId());
        data.put("userId", client.getUserId());
        data.put("message", "已授权 " + nickname(client.getUserId()) + " 入场");
        return data;
    }

    private void recordFailure(ScjExamEntryCode code, String lockKey, ScjExamClientSession client) {
        code.setAttempts((code.getAttempts() == null ? 0 : code.getAttempts()) + 1);
        entryCodeMapper.updateById(code);
        String failKey = PWD_FAIL_KEY + client.getSessionId() + ":" + client.getUserId();
        long failures = RedisUtils.incrAtomicValue(failKey);
        if (failures == 1) {
            RedisUtils.expire(failKey, PWD_LOCK_TTL);
        }
        if (failures >= PWD_MAX_FAILURES) {
            RedisUtils.setCacheObject(lockKey, "1", PWD_LOCK_TTL);
            RedisUtils.deleteObject(failKey);
            throw new ServiceException("考试密码错误次数过多，已锁定 10 分钟");
        }
        throw new ServiceException("考试密码错误，还可尝试 " + (PWD_MAX_FAILURES - failures) + " 次");
    }

    private void resetToPending(ScjExamClientSession client) {
        if (client == null) {
            return;
        }
        clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getId, client.getId())
            .set(ScjExamClientSession::getStatus, "pending")
            .set(ScjExamClientSession::getEntryMode, null)
            .set(ScjExamClientSession::getAuthorizedBy, null)
            .set(ScjExamClientSession::getAuthorizedAt, null)
            .set(ScjExamClientSession::getClientTokenHash, null)
            .set(ScjExamClientSession::getTokenExpiresAt, null)
            .set(ScjExamClientSession::getEndedAt, null));
        client.setStatus("pending");
        client.setEntryMode(null);
        client.setAuthorizedBy(null);
        client.setAuthorizedAt(null);
        client.setClientTokenHash(null);
        client.setTokenExpiresAt(null);
        client.setEndedAt(null);
    }

    private SeatAndSession findSeatAndSession(Long activityId, Long userId) {
        List<ScjExamSession> sessions = sessionMapper.selectList(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(ScjExamSession::getActivityId, activityId)
            .orderByDesc(ScjExamSession::getStartAt));
        for (ScjExamSession candidate : sessions) {
            ScjExamSeat seat = seatMapper.selectOne(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getSessionId, candidate.getId())
                .eq(ScjExamSeat::getUserId, userId)
                .last("limit 1"));
            if (seat != null) {
                return new SeatAndSession(candidate, seat);
            }
        }
        throw new ServiceException("本场考试尚未为你分配座位，请联系监考教师");
    }

    private ScjExamClientSession studentByTicket(String entryTicket) {
        ScjExamClientSession client = clientByTicket(entryTicket);
        tokenService.requireOwner(client);
        return client;
    }

    private ScjExamClientSession clientByTicket(String entryTicket) {
        if (StringUtils.isBlank(entryTicket)) {
            throw new ServiceException("缺少入场票据", 410);
        }
        String value = RedisUtils.getCacheObject(TICKET_KEY + entryTicket);
        if (StringUtils.isBlank(value)) {
            throw new ServiceException("入场票据已过期，请重新开始入场", 410);
        }
        ScjExamClientSession client;
        try {
            client = clientSessionMapper.selectById(Long.valueOf(value));
        } catch (NumberFormatException e) {
            throw new ServiceException("入场票据已失效，请重新开始入场", 410);
        }
        if (client == null) {
            throw new ServiceException("入场票据已失效，请重新开始入场", 410);
        }
        return client;
    }

    private ScjExamClientSession clientByQr(String qrToken) {
        String ticket = ticketOfQr(qrToken);
        return clientByTicket(ticket);
    }

    private String ticketOfQr(String qrToken) {
        if (StringUtils.isBlank(qrToken)) {
            throw new ServiceException("缺少二维码内容", 410);
        }
        String ticket = RedisUtils.getCacheObject(QR_KEY + ExamClientPolicy.sha256Hex(qrToken.trim()));
        if (StringUtils.isBlank(ticket)) {
            throw new ServiceException("二维码已过期，请刷新二维码", 410);
        }
        return ticket;
    }

    private ScjActivity requireTeacher(ScjExamClientSession client) {
        ScjActivity activity = activityService.getById(client.getActivityId());
        activityService.requireTeacher(activity);
        return activity;
    }

    private String newTicket(Long clientSessionId) {
        String ticket = ExamClientPolicy.randomHex(16);
        RedisUtils.setCacheObject(TICKET_KEY + ticket, String.valueOf(clientSessionId), TICKET_TTL);
        return ticket;
    }

    private QrToken rotateQr(String ticket) {
        String previous = RedisUtils.getCacheObject(QR_CURRENT_KEY + ticket);
        if (StringUtils.isNotBlank(previous)) {
            RedisUtils.deleteObject(QR_KEY + previous);
        }
        String token = ExamClientPolicy.randomHex(16);
        RedisUtils.setCacheObject(QR_KEY + ExamClientPolicy.sha256Hex(token), ticket, QR_TTL);
        RedisUtils.setCacheObject(QR_CURRENT_KEY + ticket, ExamClientPolicy.sha256Hex(token), TICKET_TTL);
        return new QrToken(token, System.currentTimeMillis() + QR_TTL.toMillis());
    }

    private Map<String, Object> response(ScjExamClientSession client, String ticket, QrToken qr,
                                         ScjExamSeat seat, ScjActivity activity, ScjExamSession session) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("entryTicket", ticket);
        data.put("qrToken", qr.token());
        data.put("qrExpiresAt", qr.expiresAt());
        data.put("status", client.getStatus());
        data.put("entryModes", List.of("qr", "password"));
        data.put("activityId", activity.getId());
        data.put("sessionId", session.getId());
        data.put("seatNo", seat.getSeatNo());
        data.put("ticketNo", seat.getTicketNo());
        data.put("studentName", nickname(client.getUserId()));
        data.put("activityTitle", activity.getTitle());
        putSessionWindow(data, session);
        data.put("serverTime", System.currentTimeMillis());
        data.put("consentVersion", ExamClientPolicy.CONSENT_VERSION);
        return data;
    }

    private Map<String, Object> statusResponse(String status, Long sessionId, String token, String message,
                                               ScjExamSession session) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", status);
        data.put("serverTime", System.currentTimeMillis());
        data.put("message", message == null ? "" : message);
        if (sessionId != null) {
            data.put("sessionId", sessionId);
        }
        if (token != null) {
            data.put("clientToken", token);
        }
        putSessionWindow(data, session);
        return data;
    }

    /**
     * 等待室按服务端时间到点自动开考，客户端画倒计时需要场次窗口；只给时间，不给题目内容。
     */
    private void putSessionWindow(Map<String, Object> data, ScjExamSession session) {
        if (session == null) {
            return;
        }
        data.put("sessionStartAt", session.getStartAt() == null ? null : session.getStartAt().getTime());
        data.put("sessionEndAt", session.getEndAt() == null ? null : session.getEndAt().getTime());
    }

    private void insertIncident(ScjExamClientSession client, String type, String level, String detail) {
        ScjExamIncident incident = new ScjExamIncident();
        incident.setSessionId(client.getSessionId());
        incident.setActivityId(client.getActivityId());
        incident.setUserId(client.getUserId());
        incident.setClientSessionId(client.getId());
        incident.setType(type);
        incident.setLevel(level);
        incident.setDetail(detail);
        incident.setStatus("open");
        incidentMapper.insert(incident);
    }

    private String nickname(Long userId) {
        String name = userService.selectNicknameById(userId);
        return StringUtils.isBlank(name) ? "考生" : name;
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.length() <= max ? v : v.substring(0, max);
    }

    private record SeatAndSession(ScjExamSession session, ScjExamSeat seat) {
    }

    private record QrToken(String token, long expiresAt) {
    }
}
