package org.dromara.scj.llm.service;

import org.dromara.scj.llm.domain.ScjLlmModel;

/**
 * token 估算（spec §12.3）：端点没有返回 usage 时按字符数兜底，
 * 台账里用 {@code token_estimated='Y'} 标明这不是厂商账单读数。
 *
 * <p>口径故意保守（约 2 字符 / token，中英混排与代码不区分）：估算只用于配额预检与
 * 账面对账，宁高勿低，避免"实际花费比预估大"导致最后一笔超支。
 */
public final class TokenEstimator {

    private static final int CHARS_PER_TOKEN = 2;

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, (text.length() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN);
    }

    /** 预检金额：输入按估算 token、输出按模型允许的最大输出计上限 */
    public static long estimateCostFen(ScjLlmModel model, long promptTokens, long maxOutputTokens) {
        return LlmMoney.costFen(promptTokens, model.getPriceIn(), maxOutputTokens, model.getPriceOut());
    }
}
