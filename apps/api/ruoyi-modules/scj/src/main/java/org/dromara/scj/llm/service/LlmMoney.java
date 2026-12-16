package org.dromara.scj.llm.service;

/**
 * 金额折算的唯一权威实现（spec §6.3）。
 *
 * <p>两项分别向上取整后相加——不是先加 token 再取整。差一分钱会让月度配额判定在边界上
 * 偶尔提前拦截或晚一步拦截，所以取整方式由测试钉死。
 */
public final class LlmMoney {

    private static final long PER_K = 1000L;

    private LlmMoney() {
    }

    public static long costFen(long promptTokens, long priceInPerK, long completionTokens, long priceOutPerK) {
        if (priceInPerK < 0 || priceOutPerK < 0) {
            throw new IllegalArgumentException("单价不能为负");
        }
        long in = Math.max(promptTokens, 0);
        long out = Math.max(completionTokens, 0);
        return ceilDiv(in * priceInPerK, PER_K) + ceilDiv(out * priceOutPerK, PER_K);
    }

    private static long ceilDiv(long value, long divisor) {
        return value == 0 ? 0 : (value + divisor - 1) / divisor;
    }
}
