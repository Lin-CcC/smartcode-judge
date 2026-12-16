package org.dromara.test;

import org.dromara.scj.judge.domain.JudgeResourcesVo;
import org.dromara.scj.judge.support.JudgeResourceRules;
import org.dromara.scj.judge.support.QueueDepth;
import org.dromara.scj.judge.support.WorkerHeartbeat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("评测资源：心跳龄期、队列积压与卡住自测的告警口径")
public class JudgeResourceRulesTest {

    private static final long NOW = 1_800_000_000_000L;

    private JudgeResourcesVo evaluate(Long heartbeatAt, List<QueueDepth> queues, int stale) {
        WorkerHeartbeat heartbeat = heartbeatAt == null
            ? null : new WorkerHeartbeat(heartbeatAt, 4321L, "judge-host", "2026-10-31T09:00:00Z");
        return JudgeResourceRules.evaluate(heartbeat, NOW, queues, stale);
    }

    private boolean hasCode(JudgeResourcesVo vo, String code) {
        return vo.getAlerts().stream().anyMatch(alert -> code.equals(alert.getCode()));
    }

    @Test
    @DisplayName("心跳恰在 60 秒仍算在线，不产生告警")
    public void onlineAtBoundary() {
        JudgeResourcesVo vo = evaluate(NOW - 60_000L, List.of(), 0);

        assertEquals("online", vo.getStatus());
        assertEquals(60L, vo.getHeartbeatAgeSeconds());
        assertTrue(vo.getAlerts().isEmpty());
    }

    @Test
    @DisplayName("心跳超过 60 秒判离线，告警点名龄期")
    public void offlineAfterSixtySeconds() {
        JudgeResourcesVo vo = evaluate(NOW - 61_000L, List.of(), 0);

        assertEquals("offline", vo.getStatus());
        assertEquals(61L, vo.getHeartbeatAgeSeconds());
        assertTrue(hasCode(vo, "worker-offline"));
        assertTrue(vo.getAlerts().stream()
            .anyMatch(alert -> alert.getMessage().contains("61")));
    }

    @Test
    @DisplayName("没有心跳键时状态是 missing，而不是离线 0 秒")
    public void missingHeartbeatIsNotOnline() {
        JudgeResourcesVo vo = evaluate(null, List.of(), 0);

        assertEquals("missing", vo.getStatus());
        assertEquals(null, vo.getHeartbeatAgeSeconds());
        assertTrue(hasCode(vo, "worker-missing"));
        assertFalse(hasCode(vo, "worker-offline"));
    }

    @Test
    @DisplayName("队列积压 50 不告警，51 告警并点名队列")
    public void queueBacklogThreshold() {
        JudgeResourcesVo ok = evaluate(NOW, List.of(new QueueDepth("scj:judge:queue", "正式评测", 50)), 0);
        assertTrue(ok.getAlerts().isEmpty());
        assertEquals(50, ok.getQueues().get(0).getDepth());

        JudgeResourcesVo over = evaluate(NOW, List.of(new QueueDepth("scj:judge:queue", "正式评测", 51)), 0);
        assertTrue(over.getQueues().get(0).isAlert());
        assertTrue(over.getAlerts().stream()
            .anyMatch(alert -> "queue-backlog".equals(alert.getCode())
                && alert.getMessage().contains("正式评测")));
    }

    @Test
    @DisplayName("卡住的自测哪怕 1 条也告警")
    public void anyStaleRunAlerts() {
        JudgeResourcesVo vo = evaluate(NOW, List.of(), 1);

        assertEquals(1, vo.getStaleSelftests());
        assertTrue(hasCode(vo, "stale-selftests"));
    }

    @Test
    @DisplayName("健康时告警为空，阈值原样回显给前端")
    public void healthySnapshotCarriesThresholds() {
        JudgeResourcesVo vo = evaluate(NOW - 1_000L,
            List.of(new QueueDepth("scj:judge:queue", "正式评测", 0),
                new QueueDepth("scj:judge:selftest:queue", "非计分自测", 3)), 0);

        assertEquals("online", vo.getStatus());
        assertTrue(vo.getAlerts().isEmpty());
        assertEquals(2, vo.getQueues().size());
        assertFalse(vo.getQueues().get(1).isAlert());
        assertEquals(JudgeResourceRules.OFFLINE_SECONDS, vo.getThresholds().getOfflineSeconds());
        assertEquals(JudgeResourceRules.QUEUE_ALERT_DEPTH, vo.getThresholds().getQueueDepth());
        assertEquals(JudgeResourceRules.STALE_SECONDS, vo.getThresholds().getStaleSeconds());
    }

    @Test
    @DisplayName("心跳的 pid/host/startedAt 原样带出，缺省时为空")
    public void heartbeatIdentityPassesThrough() {
        JudgeResourcesVo vo = evaluate(NOW, List.of(), 0);

        assertEquals(4321L, vo.getWorker().getPid());
        assertEquals("judge-host", vo.getWorker().getHost());
        assertEquals("2026-10-31T09:00:00Z", vo.getWorker().getStartedAt());
    }
}
