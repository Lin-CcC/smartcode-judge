package org.dromara.scj.llm.service;

import lombok.RequiredArgsConstructor;
import org.dromara.scj.llm.domain.ScjLlmUsage;
import org.dromara.scj.llm.mapper.ScjLlmUsageMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用量台账（spec §5.3 / §6.4）。调用失败也记一行（status=error/blocked），
 * 但不落 prompt 与回答正文——正文只存在于评阅结果与（M2 的）答疑消息表。
 */
@Service
@RequiredArgsConstructor
public class UsageLedger {

    private final ScjLlmUsageMapper usageMapper;

    /** 写一行台账并返回主键（评阅结果用 usage_id 反向关联） */
    public Long record(ScjLlmUsage usage) {
        if (usage.getPromptTokens() == null) {
            usage.setPromptTokens(0);
        }
        if (usage.getCompletionTokens() == null) {
            usage.setCompletionTokens(0);
        }
        if (usage.getCostFen() == null) {
            usage.setCostFen(0L);
        }
        if (usage.getLatencyMs() == null) {
            usage.setLatencyMs(0);
        }
        usageMapper.insert(usage);
        return usage.getId();
    }

    public long monthlyUsedFen(Long userId) {
        return usageMapper.sumPlatformCostFen(userId, monthStart());
    }

    /** 本人本月用量（金额、token、额度、剩余）；剩余 -1 表示不限 */
    public Map<String, Object> mine(Long userId, long limitFen) {
        long used = monthlyUsedFen(userId);
        long prompt = usageMapper.sumPromptTokens(userId, monthStart());
        long completion = usageMapper.sumCompletionTokens(userId, monthStart());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", LocalDate.now().toString().substring(0, 7));
        out.put("usedFen", used);
        out.put("promptTokens", prompt);
        out.put("completionTokens", completion);
        out.put("limitFen", limitFen);
        out.put("remainingFen", limitFen > 0 ? Math.max(0L, limitFen - used) : -1L);
        return out;
    }

    public List<Map<String, Object>> summary() {
        return usageMapper.summary(monthStart());
    }

    public static LocalDateTime monthStart() {
        return LocalDate.now().withDayOfMonth(1).atStartOfDay();
    }
}
