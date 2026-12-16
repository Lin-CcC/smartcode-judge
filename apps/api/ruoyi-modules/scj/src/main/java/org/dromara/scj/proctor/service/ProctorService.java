package org.dromara.scj.proctor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.mapper.ScjAnswerMapper;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 监考：心跳在线状态、看板、异常事件与实时预警。
 *
 * <p>在线状态只存 Redis（键 {@code scj:online:{activityId}:{userId}}，TTL 60 秒），不落库；
 * 事件与告警落 {@code scj_exam_incident}，便于事后追溯。
 */
@Service
@RequiredArgsConstructor
public class ProctorService {

    private static final String ONLINE_KEY = "scj:online:";
    private static final Duration ONLINE_TTL = Duration.ofSeconds(60);

    private final ScjAttemptMapper attemptMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjAnswerMapper answerMapper;
    private final ScjExamSeatMapper seatMapper;
    private final ScjExamSessionMapper sessionMapper;
    private final ScjExamIncidentMapper incidentMapper;
    private final UserService userService;
    private final org.dromara.scj.common.UserRateGuard rateGuard;

    @Data
    public static class BoardRow {
        private Long userId;
        private String nickName;
        private String seatNo;
        private String ticketNo;
        private Date checkedInAt;
        private boolean online;
        private int answered;
        private int total;
        private String status;
        private Date startedAt;
        private Date deadlineAt;
        private Integer submissionCount;
        private int openIncidents;
        private List<String> alerts = new ArrayList<>();
    }

    /** 心跳：学生端每 20~30 秒一次；恢复心跳时自动关闭上一次的断线告警 */
    public void heartbeat(Long activityId, Long userId) {
        rateGuard.require("heartbeat", 120, 60);
        String key = ONLINE_KEY + activityId + ":" + userId;
        boolean wasOffline = !RedisUtils.isExistsObject(key);
        RedisUtils.setCacheObject(key, String.valueOf(System.currentTimeMillis()), ONLINE_TTL);
        if (wasOffline) {
            List<ScjExamIncident> open = incidentMapper.selectList(Wrappers.lambdaQuery(ScjExamIncident.class)
                .eq(ScjExamIncident::getActivityId, activityId)
                .eq(ScjExamIncident::getUserId, userId)
                .eq(ScjExamIncident::getType, "offline")
                .eq(ScjExamIncident::getStatus, "open"));
            for (ScjExamIncident incident : open) {
                incident.setStatus("handled");
                incident.setHandledAt(new Date());
                incidentMapper.updateById(incident);
                ScjExamIncident back = new ScjExamIncident();
                back.setSessionId(incident.getSessionId());
                back.setActivityId(activityId);
                back.setUserId(userId);
                back.setType("reconnect");
                back.setLevel("info");
                back.setDetail("断线后恢复连接");
                back.setStatus("open");
                incidentMapper.insert(back);
            }
        }
    }

    public boolean online(Long activityId, Long userId) {
        return RedisUtils.isExistsObject(ONLINE_KEY + activityId + ":" + userId);
    }

    public List<BoardRow> board(ScjActivity activity) {
        List<ScjActivityProblem> items = activityProblemMapper.selectList(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activity.getId()));
        List<ScjAttempt> attempts = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activity.getId()));
        ScjExamSession session = sessionMapper.selectOne(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(ScjExamSession::getActivityId, activity.getId())
            .orderByDesc(ScjExamSession::getId).last("limit 1"));
        Map<Long, ScjExamSeat> seats = new HashMap<>();
        if (session != null) {
            for (ScjExamSeat seat : seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getSessionId, session.getId()))) {
                seats.put(seat.getUserId(), seat);
            }
        }
        Map<Long, Integer> answeredByUser = new HashMap<>();
        if (!attempts.isEmpty()) {
            List<Long> attemptIds = attempts.stream().map(ScjAttempt::getId).toList();
            for (ScjAnswer answer : answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
                .in(ScjAnswer::getAttemptId, attemptIds))) {
                if (answer.getPayload() != null && !"{}".equals(answer.getPayload())) {
                    answeredByUser.merge(answer.getAttemptId(), 1, Integer::sum);
                }
            }
        }
        Map<Long, Integer> openIncidents = new HashMap<>();
        for (ScjExamIncident incident : incidentMapper.selectList(Wrappers.lambdaQuery(ScjExamIncident.class)
            .eq(ScjExamIncident::getActivityId, activity.getId())
            .eq(ScjExamIncident::getStatus, "open"))) {
            openIncidents.merge(incident.getUserId(), 1, Integer::sum);
        }
        Map<String, List<Long>> byIp = new HashMap<>();
        for (ScjAttempt attempt : attempts) {
            if (attempt.getIpFirst() != null && !attempt.getIpFirst().isBlank()) {
                byIp.computeIfAbsent(attempt.getIpFirst(), k -> new ArrayList<>()).add(attempt.getUserId());
            }
        }
        Map<Long, ScjAttempt> attemptByUser = new HashMap<>();
        attempts.forEach(a -> attemptByUser.put(a.getUserId(), a));

        // 名册 = 已分配座位 ∪ 已开考作答。只按 attempts 驱动的话，缺考和未签到的考生在监考台上是隐形的，
        // 而这恰恰是监考最需要立刻看见的一类。
        LinkedHashSet<Long> roster = new LinkedHashSet<>(seats.keySet());
        roster.addAll(attemptByUser.keySet());

        List<BoardRow> rows = new ArrayList<>();
        Date now = new Date();
        for (Long userId : roster) {
            ScjAttempt attempt = attemptByUser.get(userId);
            BoardRow row = new BoardRow();
            row.setUserId(userId);
            row.setNickName(userService.selectNicknameById(userId));
            ScjExamSeat seat = seats.get(userId);
            if (seat != null) {
                row.setSeatNo(seat.getSeatNo());
                row.setTicketNo(seat.getTicketNo());
                row.setCheckedInAt(seat.getCheckedInAt());
            }
            row.setOnline(online(activity.getId(), userId));
            row.setTotal(items.size());
            row.setOpenIncidents(openIncidents.getOrDefault(userId, 0));
            if (attempt == null) {
                row.setStatus("not_started");
                row.setAnswered(0);
            } else {
                row.setStatus(attempt.getStatus());
                row.setStartedAt(attempt.getStartedAt());
                row.setDeadlineAt(attempt.getDeadlineAt());
                row.setAnswered(answeredByUser.getOrDefault(attempt.getId(), 0));
            }
            alert(row, activity, attempt, now, byIp);
            rows.add(row);
        }
        rows.sort((a, b) -> Integer.compare(b.getAlerts().size(), a.getAlerts().size()));
        return rows;
    }

    private void alert(BoardRow row, ScjActivity activity, ScjAttempt attempt, Date now, Map<String, List<Long>> byIp) {
        boolean examStarted = activity.getStartAt() != null && now.after(activity.getStartAt());
        if (row.getCheckedInAt() == null && examStarted) {
            row.getAlerts().add("未签到");
        }
        if (attempt == null) {
            if (examStarted) {
                row.getAlerts().add("已开考但未进入作答");
            }
        } else {
            if ("in_progress".equals(attempt.getStatus()) && !row.isOnline()
                && (activity.getEndAt() == null || !now.after(activity.getEndAt()))) {
                // 考程结束后心跳自然停止，此时"超时未交卷"才是准确信号，不再重复报断线
                row.getAlerts().add("断线（超过 60 秒无心跳）");
            }
            if (attempt.getDeadlineAt() != null && now.after(attempt.getDeadlineAt()) && "in_progress".equals(attempt.getStatus())) {
                row.getAlerts().add("已超时未交卷");
            }
            if ("in_progress".equals(attempt.getStatus()) && row.getTotal() > 0 && row.getAnswered() == 0
                && now.getTime() - attempt.getStartedAt().getTime() > 5 * 60 * 1000L) {
                row.getAlerts().add("开考 5 分钟仍无作答");
            }
            List<Long> sameIp = byIp.get(attempt.getIpFirst());
            // 机房考生本就共用出口 IP，分到了座位就不算异常；未分座（居家/线上）共用 IP 才是信号。
            if (row.getSeatNo() == null && sameIp != null && sameIp.size() > 1) {
                row.getAlerts().add("与 " + (sameIp.size() - 1) + " 人共用出口 IP");
            }
        }
        if (row.getOpenIncidents() > 0) {
            row.getAlerts().add("异常事件 " + row.getOpenIncidents() + " 条待处理");
        }
    }

    /**
     * 客户端上报异常（切屏、失焦、大段粘贴、多标签页）。
     */
    public void report(Long activityId, Long userId, String type, String detail) {
        List<String> allowed = List.of("blur", "paste", "multi_tab", "no_answer", "offline");
        if (!allowed.contains(type)) {
            throw new ServiceException("不支持的事件类型：" + type);
        }
        // 失焦/切屏类事件由前端自动上报，正常考试中可达每分钟十余条；限流只拦恶意刷写
        rateGuard.require("proctor-report", 30, 60);
        ScjExamSession session = sessionMapper.selectOne(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(ScjExamSession::getActivityId, activityId)
            .orderByDesc(ScjExamSession::getId).last("limit 1"));
        ScjExamIncident incident = new ScjExamIncident();
        incident.setSessionId(session == null ? null : session.getId());
        incident.setActivityId(activityId);
        incident.setUserId(userId);
        incident.setType(type);
        incident.setLevel("paste".equals(type) || "multi_tab".equals(type) ? "warn" : "info");
        incident.setDetail(detail == null ? "" : detail.substring(0, Math.min(500, detail.length())));
        incident.setStatus("open");
        incidentMapper.insert(incident);
    }

    public List<ScjExamIncident> incidents(Long activityId, String status) {
        List<ScjExamIncident> rows = incidentMapper.selectList(Wrappers.lambdaQuery(ScjExamIncident.class)
            .eq(ScjExamIncident::getActivityId, activityId)
            .eq(status != null && !status.isBlank(), ScjExamIncident::getStatus, status)
            .orderByDesc(ScjExamIncident::getId));
        rows.forEach(row -> row.setNickName(userService.selectNicknameById(row.getUserId())));
        return rows;
    }

    public ScjExamIncident incidentById(Long id) {
        ScjExamIncident incident = incidentMapper.selectById(id);
        if (incident == null) {
            throw new ServiceException("事件不存在");
        }
        return incident;
    }

    public void handleIncident(Long incidentId, Long handledBy) {
        ScjExamIncident incident = incidentMapper.selectById(incidentId);
        if (incident == null) {
            throw new ServiceException("事件不存在");
        }
        incident.setStatus("handled");
        incident.setHandledBy(handledBy);
        incident.setHandledAt(new Date());
        incidentMapper.updateById(incident);
    }

    public void forgetOnline(Long activityId, Long userId) {
        RedisUtils.deleteObject(ONLINE_KEY + activityId + ":" + userId);
    }
}
