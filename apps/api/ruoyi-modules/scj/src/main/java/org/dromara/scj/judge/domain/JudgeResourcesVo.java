package org.dromara.scj.judge.domain;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端评测资源快照。只读：判题 Worker 心跳、队列积压、卡住的自测与告警。
 *
 * <p>{@code status} 三态：{@code online} / {@code offline} / {@code missing}。
 * missing 表示从未收到心跳（Worker 没启动或键被清），不能和"刚好离线 0 秒"混为一谈。
 */
@Data
public class JudgeResourcesVo {

    private String status;
    private Long heartbeatAgeSeconds;
    private Worker worker;
    private List<QueueRow> queues = new ArrayList<>();
    private int staleSelftests;
    private List<Alert> alerts = new ArrayList<>();
    private Thresholds thresholds = new Thresholds();

    @Data
    public static class Worker {
        private Long pid;
        private String host;
        private String startedAt;

        public Worker() {
        }

        public Worker(Long pid, String host, String startedAt) {
            this.pid = pid;
            this.host = host;
            this.startedAt = startedAt;
        }
    }

    @Data
    public static class QueueRow {
        private String key;
        private String label;
        private int depth;
        private boolean alert;
    }

    @Data
    public static class Alert {
        private String level;
        private String code;
        private String message;

        public Alert() {
        }

        public Alert(String level, String code, String message) {
            this.level = level;
            this.code = code;
            this.message = message;
        }
    }

    @Data
    public static class Thresholds {
        private long offlineSeconds;
        private int queueDepth;
        private long staleSeconds;
    }
}
