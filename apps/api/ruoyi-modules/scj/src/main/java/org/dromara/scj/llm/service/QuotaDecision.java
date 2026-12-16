package org.dromara.scj.llm.service;

/**
 * 配额判定（spec §6.4）：0 视为不限；个人覆盖值优先于全局额度；只有 platform 来源受学校额度约束。
 *
 * <p>拦截条件是「已用 + 本次预估 ≥ 额度」而不是「＞」——恰好用满也要拦，否则最后一笔会超支。
 * BYOK 花的是用户自己的钱，学校额度用尽仍放行；按用户的小时级限流另由 UserRateGuard 负责。
 */
public final class QuotaDecision {

    public record Verdict(boolean allowed, String errorCode) {
    }

    private QuotaDecision() {
    }

    public static Verdict decide(String source, long usedFen, long limitFen, long estimatedFen) {
        if (!"platform".equalsIgnoreCase(source)) {
            return new Verdict(true, null);
        }
        if (limitFen <= 0) {
            return new Verdict(true, null);
        }
        long used = Math.max(usedFen, 0);
        long estimate = Math.max(estimatedFen, 0);
        if (used + estimate >= limitFen) {
            return new Verdict(false, "quota_exceeded");
        }
        return new Verdict(true, null);
    }

    public static long effectiveLimit(Long overrideFen, long globalFen) {
        return overrideFen != null ? overrideFen : globalFen;
    }
}
