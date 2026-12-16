package org.dromara.test;

import org.dromara.scj.llm.service.QuotaDecision;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("配额判定：0 为不限，覆盖值优先，BYOK 不受学校额度约束")
public class QuotaDecisionTest {

    @Test
    @DisplayName("额度为 0 表示不限")
    public void zeroLimitIsUnlimited() {
        assertTrue(QuotaDecision.decide("platform", 999_999L, 0L, 10_000L).allowed());
    }

    @Test
    @DisplayName("已用加预估恰好等于额度时拦截（>= 而非 >）")
    public void exactlyAtLimitBlocks() {
        QuotaDecision.Verdict d = QuotaDecision.decide("platform", 90L, 100L, 10L);
        assertFalse(d.allowed());
        assertEquals("quota_exceeded", d.errorCode());
    }

    @Test
    @DisplayName("还差一分时放行")
    public void belowLimitAllows() {
        QuotaDecision.Verdict d = QuotaDecision.decide("platform", 90L, 100L, 9L);
        assertTrue(d.allowed());
        assertNull(d.errorCode());
    }

    @Test
    @DisplayName("BYOK 走自己的钱，学校额度用尽也放行（限流另算）")
    public void byokBypassesQuota() {
        assertTrue(QuotaDecision.decide("byok", 1000L, 10L, 1000L).allowed());
    }

    @Test
    @DisplayName("未知来源不做配额拦截，交给上游校验")
    public void localSourceNotQuotaGated() {
        assertTrue(QuotaDecision.decide("local", 1000L, 10L, 1000L).allowed());
    }

    @Test
    @DisplayName("负的预估值按 0 处理")
    public void negativeEstimateClamped() {
        assertTrue(QuotaDecision.decide("platform", 90L, 100L, -5L).allowed());
    }

    @Test
    @DisplayName("个人覆盖值优先于全局额度")
    public void overrideWins() {
        assertEquals(500L, QuotaDecision.effectiveLimit(500L, 1000L));
        assertEquals(1000L, QuotaDecision.effectiveLimit(null, 1000L));
    }
}
