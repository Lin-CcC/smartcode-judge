package org.dromara.scj.proctor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.proctor.domain.ExamClientDtos;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.dromara.scj.proctor.support.ExamClientPolicy;
import org.dromara.scj.proctor.support.ExamClientRules;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端考试期间：心跳、事件上报、离线扫描与教师侧状态。
 *
 * <p>自动事件只落 {@code scj_exam_incident} 并刷新风险级别，不修改作答状态、不写成绩。
 */
@Service
@RequiredArgsConstructor
public class ExamClientService {

    private static final String ONLINE_KEY = "scj:online:";
    private static final String DEDUPE_KEY = "scj:exam:client-dedupe:";
    private static final Duration ONLINE_TTL = Duration.ofSeconds(60);
    private static final Duration DEDUPE_TTL = Duration.ofSeconds(30);
    private static final long OFFLINE_AFTER_MS = 60 * 1000L;

    private final ScjExamClientSessionMapper clientSessionMapper;
    private final ScjExamIncidentMapper incidentMapper;
    private final ScjExamSeatMapper seatMapper;
    private final ActivityService activityService;
    private final ExamClientTokenService tokenService;
    private final UserService userService;
    private final UserRateGuard rateGuard;

    public Map<String, Object> heartbeat(String token, ExamClientDtos.HeartbeatBo bo) {
        ScjExamClientSession client = requireClient(token);
        rateGuard.require("client-heartbeat", 180, 60);
        String risk = client.getRiskLevel() == null ? "none" : client.getRiskLevel();
        if (bo != null && bo.matchedRules() != null) {
            if (bo.matchedRules().size() > ExamClientPolicy.MAX_REPORT_EVENTS) {
                throw new ServiceException("单次心跳最多携带 20 条命中规则");
            }
            if (StringUtils.isNotBlank(bo.foregroundCategory())
                && !"exam".equals(bo.foregroundCategory()) && !"other".equals(bo.foregroundCategory())) {
                throw new ServiceException("前台窗口类别不合法");
            }
            for (ExamClientDtos.HeartbeatBo.MatchedRule rule : bo.matchedRules()) {
                validateRule(rule.ruleId(), rule.category());
                risk = ExamClientPolicy.riskMax(risk, ExamClientPolicy.levelOfCategory(rule.category()));
            }
        }
        String onlineKey = ONLINE_KEY + client.getActivityId() + ":" + client.getUserId();
        boolean wasOnline = RedisUtils.isExistsObject(onlineKey);
        RedisUtils.setCacheObject(onlineKey, String.valueOf(System.currentTimeMillis()), ONLINE_TTL);
        if (!wasOnline) {
            closeOffline(client);
        }
        client.setLastSeenAt(new Date());
        client.setRiskLevel(risk);
        clientSessionMapper.updateById(client);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("serverTime", System.currentTimeMillis());
        data.put("rulesVersion", ExamClientRules.VERSION);
        data.put("command", "none");
        data.put("message", "");
        return data;
    }

    public Map<String, Object> report(String token, ExamClientDtos.ReportBo bo) {
        ScjExamClientSession client = requireClient(token);
        if (bo == null || bo.events() == null || bo.events().isEmpty()) {
            throw new ServiceException("没有可上报的事件");
        }
        if (bo.events().size() > ExamClientPolicy.MAX_REPORT_EVENTS) {
            throw new ServiceException("单次最多上报 20 条事件");
        }
        rateGuard.require("client-report", 120, 60);
        String risk = client.getRiskLevel() == null ? "none" : client.getRiskLevel();
        int accepted = 0;
        int suppressed = 0;
        for (ExamClientDtos.ReportBo.Event event : bo.events()) {
            if (!ExamClientPolicy.isEventTypeAllowed(event.type())) {
                throw new ServiceException("不支持的事件类型：" + event.type());
            }
            validateRule(event.ruleId(), event.category());
            String key = DEDUPE_KEY + ExamClientPolicy.dedupeKey(
                client.getActivityId(), client.getUserId(), event.type(), event.ruleId());
            if (RedisUtils.isExistsObject(key)) {
                suppressed++;
                continue;
            }
            RedisUtils.setCacheObject(key, "1", DEDUPE_TTL);
            ScjExamIncident incident = new ScjExamIncident();
            incident.setSessionId(client.getSessionId());
            incident.setActivityId(client.getActivityId());
            incident.setUserId(client.getUserId());
            incident.setClientSessionId(client.getId());
            incident.setType(event.type());
            incident.setLevel(ExamClientPolicy.levelOf(event.type()));
            incident.setDetail(detailOf(event));
            incident.setStatus("open");
            incidentMapper.insert(incident);
            accepted++;
            risk = ExamClientPolicy.riskMax(risk, incident.getLevel());
        }
        if (!java.util.Objects.equals(risk, client.getRiskLevel())) {
            client.setRiskLevel(risk);
            clientSessionMapper.updateById(client);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accepted", accepted);
        data.put("suppressed", suppressed);
        return data;
    }

    public Map<String, Object> end(String token, String reason) {
        ScjExamClientSession client = requireClient(token);
        if (StringUtils.isNotBlank(reason)
            && !List.of("submit", "close", "crash").contains(reason)) {
            throw new ServiceException("结束原因只能是 submit / close / crash");
        }
        tokenService.revoke(client);
        RedisUtils.deleteObject(ONLINE_KEY + client.getActivityId() + ":" + client.getUserId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "ended");
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }

    public Map<String, Object> rules() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ExamClientRules.Rule rule : ExamClientRules.all()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ruleId", rule.ruleId());
            item.put("processName", rule.processName());
            item.put("category", rule.category());
            item.put("action", rule.action());
            rows.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("version", ExamClientRules.VERSION);
        data.put("updatedAt", System.currentTimeMillis());
        data.put("rules", rows);
        data.put("signature", "");
        return data;
    }

    public List<Map<String, Object>> teacherStatus(Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        List<ScjExamClientSession> clients = clientSessionMapper.selectList(
            Wrappers.lambdaQuery(ScjExamClientSession.class)
                .eq(ScjExamClientSession::getActivityId, activityId)
                .orderByDesc(ScjExamClientSession::getId));
        Map<String, ScjExamSeat> seats = new HashMap<>();
        for (ScjExamClientSession client : clients) {
            ScjExamSeat seat = seatMapper.selectOne(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getSessionId, client.getSessionId())
                .eq(ScjExamSeat::getUserId, client.getUserId())
                .last("limit 1"));
            if (seat != null) {
                seats.put(client.getSessionId() + ":" + client.getUserId(), seat);
            }
        }
        Date now = new Date();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScjExamClientSession client : clients) {
            ScjExamSeat seat = seats.get(client.getSessionId() + ":" + client.getUserId());
            String status = "authorized".equals(client.getStatus()) && client.getTokenExpiresAt() != null
                && client.getTokenExpiresAt().before(now) ? "expired" : client.getStatus();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", client.getUserId());
            row.put("studentName", nickname(client.getUserId()));
            row.put("sessionId", client.getSessionId());
            row.put("seatNo", seat == null ? "" : seat.getSeatNo());
            row.put("status", status);
            row.put("entryMode", client.getEntryMode());
            row.put("clientVersion", client.getClientVersion());
            row.put("riskLevel", client.getRiskLevel());
            row.put("clientOnline", RedisUtils.isExistsObject(
                ONLINE_KEY + client.getActivityId() + ":" + client.getUserId()));
            row.put("authorizedAt", client.getAuthorizedAt());
            row.put("lastSeenAt", client.getLastSeenAt());
            row.put("endedAt", client.getEndedAt());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 离线扫描：授权后 60 秒无心跳落一条 {@code client_offline}，同一次离线只落一条。
     */
    public int markOfflineSessions() {
        Date cutoff = new Date(System.currentTimeMillis() - OFFLINE_AFTER_MS);
        Date now = new Date();
        List<ScjExamClientSession> clients = clientSessionMapper.selectList(
            Wrappers.lambdaQuery(ScjExamClientSession.class)
                .eq(ScjExamClientSession::getStatus, "authorized")
                .and(w -> w.lt(ScjExamClientSession::getLastSeenAt, cutoff)
                    .or(x -> x.isNull(ScjExamClientSession::getLastSeenAt)
                        .lt(ScjExamClientSession::getAuthorizedAt, cutoff))));
        int marked = 0;
        for (ScjExamClientSession client : clients) {
            if (client.getTokenExpiresAt() != null && client.getTokenExpiresAt().before(now)) {
                clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
                    .eq(ScjExamClientSession::getId, client.getId())
                    .set(ScjExamClientSession::getStatus, "expired"));
                continue;
            }
            Long open = incidentMapper.selectCount(Wrappers.lambdaQuery(ScjExamIncident.class)
                .eq(ScjExamIncident::getClientSessionId, client.getId())
                .eq(ScjExamIncident::getType, "client_offline")
                .eq(ScjExamIncident::getStatus, "open"));
            if (open != null && open > 0) {
                continue;
            }
            ScjExamIncident incident = new ScjExamIncident();
            incident.setSessionId(client.getSessionId());
            incident.setActivityId(client.getActivityId());
            incident.setUserId(client.getUserId());
            incident.setClientSessionId(client.getId());
            incident.setType("client_offline");
            incident.setLevel(ExamClientPolicy.levelOf("client_offline"));
            incident.setDetail("超过 60 秒无客户端心跳");
            incident.setStatus("open");
            incidentMapper.insert(incident);
            client.setRiskLevel(ExamClientPolicy.riskMax(client.getRiskLevel(), "warn"));
            clientSessionMapper.updateById(client);
            marked++;
        }
        return marked;
    }

    private ScjExamClientSession requireClient(String token) {
        ScjExamClientSession client = tokenService.resolve(token);
        tokenService.requireOwner(client);
        return client;
    }

    private void closeOffline(ScjExamClientSession client) {
        List<ScjExamIncident> open = incidentMapper.selectList(Wrappers.lambdaQuery(ScjExamIncident.class)
            .eq(ScjExamIncident::getClientSessionId, client.getId())
            .eq(ScjExamIncident::getType, "client_offline")
            .eq(ScjExamIncident::getStatus, "open"));
        if (open.isEmpty()) {
            return;
        }
        for (ScjExamIncident incident : open) {
            incident.setStatus("handled");
            incident.setHandledAt(new Date());
            incidentMapper.updateById(incident);
        }
        ScjExamIncident back = new ScjExamIncident();
        back.setSessionId(client.getSessionId());
        back.setActivityId(client.getActivityId());
        back.setUserId(client.getUserId());
        back.setClientSessionId(client.getId());
        back.setType("reconnect");
        back.setLevel("info");
        back.setDetail("客户端恢复心跳");
        back.setStatus("open");
        incidentMapper.insert(back);
    }

    private void validateRule(String ruleId, String category) {
        if (StringUtils.isNotBlank(ruleId) && !ExamClientPolicy.isRuleIdFormat(ruleId)) {
            throw new ServiceException("规则 ID 不合法");
        }
        if (StringUtils.isNotBlank(category) && !ExamClientPolicy.isCategoryAllowed(category)) {
            throw new ServiceException("规则类别不合法");
        }
    }

    private String detailOf(ExamClientDtos.ReportBo.Event event) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.isNotBlank(event.ruleId())) {
            sb.append("rule=").append(event.ruleId().trim());
        }
        if (StringUtils.isNotBlank(event.processName())) {
            if (!sb.isEmpty()) {
                sb.append(";");
            }
            sb.append("proc=").append(trim(event.processName(), 64));
        }
        if (StringUtils.isNotBlank(event.category())) {
            if (!sb.isEmpty()) {
                sb.append(";");
            }
            sb.append("category=").append(event.category().trim());
        }
        if (event.count() != null) {
            if (!sb.isEmpty()) {
                sb.append(";");
            }
            sb.append("count=").append(Math.max(1, Math.min(1000, event.count())));
        }
        return ExamClientPolicy.truncateDetail(sb.toString());
    }

    private String nickname(Long userId) {
        String name = userService.selectNicknameById(userId);
        return StringUtils.isBlank(name) ? "考生" : name;
    }

    private static String trim(String value, int max) {
        String v = value.trim();
        return v.length() <= max ? v : v.substring(0, max);
    }
}
