package org.dromara.scj.judge.support;

import org.dromara.scj.judge.domain.JudgeResourcesVo;

import java.util.ArrayList;
import java.util.List;

/**
 * 评测资源的判定口径：心率、积压、卡住任务各有一条阈值，纯函数便于钉边界。
 *
 * <p>阈值刻意不放进配置：它们对应的是"人还会不会去看一眼"的运营判断，
 * 改配置就能静默关掉告警，等于没有告警。
 */
public final class JudgeResourceRules {

    /** 心跳超过这个龄期判离线。 */
    public static final long OFFLINE_SECONDS = 60;
    /** 单条队列积压超过这个条数告警。 */
    public static final int QUEUE_ALERT_DEPTH = 50;
    /** 自测 queued/running 超过这个时长算卡住。 */
    public static final long STALE_SECONDS = 600;

    private JudgeResourceRules() {
    }

    public static JudgeResourcesVo evaluate(WorkerHeartbeat heartbeat, long nowMillis,
                                            List<QueueDepth> queues, int staleSelftests) {
        JudgeResourcesVo vo = new JudgeResourcesVo();
        vo.setThresholds(thresholds());

        List<JudgeResourcesVo.QueueRow> rows = new ArrayList<>();
        for (QueueDepth queue : queues == null ? List.<QueueDepth>of() : queues) {
            JudgeResourcesVo.QueueRow row = new JudgeResourcesVo.QueueRow();
            row.setKey(queue.key());
            row.setLabel(queue.label());
            row.setDepth(queue.depth());
            row.setAlert(queue.depth() > QUEUE_ALERT_DEPTH);
            rows.add(row);
        }
        vo.setQueues(rows);

        List<JudgeResourcesVo.Alert> alerts = new ArrayList<>();
        if (heartbeat == null) {
            vo.setStatus("missing");
            alerts.add(new JudgeResourcesVo.Alert("warn", "worker-missing",
                "判题 Worker 未上报心跳：请确认 worker.py 已启动"));
        } else {
            long age = Math.max(0L, (nowMillis - heartbeat.atMillis()) / 1000L);
            vo.setHeartbeatAgeSeconds(age);
            vo.setWorker(new JudgeResourcesVo.Worker(
                heartbeat.pid(), heartbeat.host(), heartbeat.startedAt()));
            if (age <= OFFLINE_SECONDS) {
                vo.setStatus("online");
            } else {
                vo.setStatus("offline");
                alerts.add(new JudgeResourcesVo.Alert("warn", "worker-offline",
                    "判题 Worker 已 " + age + " 秒未上报心跳（阈值 " + OFFLINE_SECONDS + " 秒）"));
            }
        }

        for (JudgeResourcesVo.QueueRow row : rows) {
            if (row.isAlert()) {
                alerts.add(new JudgeResourcesVo.Alert("warn", "queue-backlog",
                    row.getLabel() + "队列积压 " + row.getDepth() + " 条（阈值 " + QUEUE_ALERT_DEPTH + "）"));
            }
        }

        vo.setStaleSelftests(staleSelftests);
        if (staleSelftests > 0) {
            alerts.add(new JudgeResourcesVo.Alert("warn", "stale-selftests",
                staleSelftests + " 条非计分自测超过 " + (STALE_SECONDS / 60) + " 分钟未完成"));
        }
        vo.setAlerts(alerts);
        return vo;
    }

    private static JudgeResourcesVo.Thresholds thresholds() {
        JudgeResourcesVo.Thresholds thresholds = new JudgeResourcesVo.Thresholds();
        thresholds.setOfflineSeconds(OFFLINE_SECONDS);
        thresholds.setQueueDepth(QUEUE_ALERT_DEPTH);
        thresholds.setStaleSeconds(STALE_SECONDS);
        return thresholds;
    }
}
