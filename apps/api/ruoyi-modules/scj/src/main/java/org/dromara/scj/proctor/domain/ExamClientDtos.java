package org.dromara.scj.proctor.domain;

import java.util.List;

/**
 * 考试客户端入场的请求体。响应仍用 Map，字段与契约文档逐项对应。
 */
public final class ExamClientDtos {

    private ExamClientDtos() {
    }

    public record EntryStartBo(Long activityId,
                               String deviceId,
                               String clientVersion,
                               String osVersion,
                               String consentVersion) {
    }

    public record EntryRefreshQrBo(String entryTicket) {
    }

    public record EntryPasswordBo(String entryTicket, String password) {
    }

    public record EntryAuthorizeBo(String token, String action, String note) {
    }

    public record HeartbeatBo(Integer seq,
                              Boolean fullscreen,
                              Integer monitorCount,
                              String foregroundCategory,
                              Long clockSkewMs,
                              List<MatchedRule> matchedRules) {
        public record MatchedRule(String ruleId, String processName, String category) {
        }
    }

    public record ReportBo(List<Event> events) {
        public record Event(String type,
                            String ruleId,
                            String processName,
                            String category,
                            Long occurredAt,
                            Integer count) {
        }
    }

    public record EndBo(String reason) {
    }

    public record EntryCodeGenerateBo(Boolean reissue) {
    }

    public record ClientRequiredBo(Boolean required) {
    }
}
