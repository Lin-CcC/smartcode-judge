package org.dromara.test;

import org.dromara.scj.llm.domain.ScjLlmModel;
import org.dromara.scj.llm.service.TokenEstimator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("token 估算：端点缺 usage 时的兜底口径")
public class TokenEstimatorTest {

    @Test
    @DisplayName("空文本估 0，非空至少 1")
    public void blankIsZeroNonBlankAtLeastOne() {
        assertEquals(0, TokenEstimator.estimate(null));
        assertEquals(0, TokenEstimator.estimate("   "));
        assertEquals(1, TokenEstimator.estimate("a"));
    }

    @Test
    @DisplayName("约每两个字符一个 token，奇数向上取整")
    public void twoCharsPerTokenRoundingUp() {
        assertEquals(2, TokenEstimator.estimate("abcd"));
        assertEquals(2, TokenEstimator.estimate("abc"));
    }

    @Test
    @DisplayName("中英混排同一口径（保守，不区分字符集）")
    public void mixedTextUsesSameRatio() {
        assertEquals(2, TokenEstimator.estimate("你好世界"));
    }

    @Test
    @DisplayName("预检金额 = 输入估算 + 按最大输出计的上限，两项分别向上取整")
    public void estimateCostUsesBothTerms() {
        ScjLlmModel model = new ScjLlmModel();
        model.setPriceIn(1000L);
        model.setPriceOut(2000L);
        assertEquals(1200L, TokenEstimator.estimateCostFen(model, 1000, 100));
    }

    @Test
    @DisplayName("零单价模型预检金额为 0")
    public void zeroPriceCostsNothing() {
        ScjLlmModel model = new ScjLlmModel();
        model.setPriceIn(0L);
        model.setPriceOut(0L);
        assertEquals(0L, TokenEstimator.estimateCostFen(model, 5000, 800));
    }
}
