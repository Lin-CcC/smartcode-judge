package org.dromara.scj.llm.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.domain.ScjLlmQuota;
import org.dromara.scj.llm.mapper.ScjLlmQuotaMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * 配额解析（spec §5.4 / §6.4）：本月覆盖行优先于长期覆盖行，长期覆盖行优先于全局配置；0 表示不限。
 */
@Service
@RequiredArgsConstructor
public class QuotaService {

    private final ScjLlmQuotaMapper quotaMapper;
    private final LlmProperties properties;

    public long effectiveLimit(Long userId) {
        String period = LocalDate.now().toString().substring(0, 7);
        List<ScjLlmQuota> rows = quotaMapper.selectList(Wrappers.lambdaQuery(ScjLlmQuota.class)
            .eq(ScjLlmQuota::getScope, "user")
            .eq(ScjLlmQuota::getScopeId, userId)
            .in(ScjLlmQuota::getPeriod, period, "*")
            .orderByDesc(ScjLlmQuota::getPeriod));
        Long override = null;
        for (ScjLlmQuota row : rows) {
            if (period.equals(row.getPeriod())) {
                return QuotaDecision.effectiveLimit(row.getLimitFen(), properties.getMonthlyLimitFen());
            }
            if ("*".equals(row.getPeriod()) && override == null) {
                override = row.getLimitFen();
            }
        }
        return QuotaDecision.effectiveLimit(override, properties.getMonthlyLimitFen());
    }

    public List<ScjLlmQuota> list(Long userId, String period) {
        return quotaMapper.selectList(Wrappers.lambdaQuery(ScjLlmQuota.class)
            .eq(ScjLlmQuota::getScope, "user")
            .eq(userId != null, ScjLlmQuota::getScopeId, userId)
            .eq(StringUtils.isNotBlank(period), ScjLlmQuota::getPeriod, period)
            .orderByDesc(ScjLlmQuota::getId));
    }

    /** 覆盖行只有一条（唯一键 scope+scope_id+period），重复提交即改额度 */
    public ScjLlmQuota upsert(Long userId, String period, long limitFen) {
        if (userId == null) {
            throw new ServiceException("必须指定用户");
        }
        String normalized = StringUtils.isBlank(period) ? "*" : period.trim();
        if (!"*".equals(normalized) && !normalized.matches("\\d{4}-\\d{2}")) {
            throw new ServiceException("周期格式应为 yyyy-MM 或 *");
        }
        if (limitFen < 0) {
            throw new ServiceException("额度不能为负");
        }
        ScjLlmQuota row = quotaMapper.selectOne(Wrappers.lambdaQuery(ScjLlmQuota.class)
            .eq(ScjLlmQuota::getScope, "user")
            .eq(ScjLlmQuota::getScopeId, userId)
            .eq(ScjLlmQuota::getPeriod, normalized));
        if (row == null) {
            row = new ScjLlmQuota();
            row.setScope("user");
            row.setScopeId(userId);
            row.setPeriod(normalized);
            row.setLimitFen(limitFen);
            quotaMapper.insert(row);
        } else {
            row.setLimitFen(limitFen);
            quotaMapper.updateById(row);
        }
        return row;
    }

    public void delete(Long id) {
        ScjLlmQuota row = id == null ? null : quotaMapper.selectById(id);
        if (row == null) {
            throw new ServiceException("额度覆盖不存在");
        }
        quotaMapper.deleteById(id);
    }
}
