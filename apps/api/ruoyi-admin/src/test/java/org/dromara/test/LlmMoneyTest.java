package org.dromara.test;

import org.dromara.scj.llm.service.LlmMoney;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("dev")
@DisplayName("金额折算：两项各自向上取整后相加")
public class LlmMoneyTest {

    @Test
    @DisplayName("零单价永远零成本")
    public void zeroPriceCostsNothing() {
        assertEquals(0L, LlmMoney.costFen(123456, 0, 789, 0));
    }

    @Test
    @DisplayName("整千 token 按单价整除")
    public void exactThousand() {
        assertEquals(3L, LlmMoney.costFen(1000, 3, 0, 0));
    }

    @Test
    @DisplayName("不足一千也按一分计，不能整体取整后抹零")
    public void oneTokenRoundsUpToOneFen() {
        assertEquals(1L, LlmMoney.costFen(1, 3, 0, 0));
    }

    @Test
    @DisplayName("1001 token 是 4 分，不是 3 分")
    public void justOverThousand() {
        assertEquals(4L, LlmMoney.costFen(1001, 3, 0, 0));
    }

    @Test
    @DisplayName("输入与输出两项分别取整，不能先加 token 再取整")
    public void eachTermCeilsSeparately() {
        assertEquals(2L, LlmMoney.costFen(1, 1, 1, 1));
    }

    @Test
    @DisplayName("负 token 视为 0（端点缺 usage 时的兜底输入）")
    public void negativeTokensClampToZero() {
        assertEquals(0L, LlmMoney.costFen(-5, 10, -1, 10));
    }

    @Test
    @DisplayName("负单价是配置错误，直接拒绝")
    public void negativePriceRejected() {
        assertThrows(IllegalArgumentException.class, () -> LlmMoney.costFen(10, -1, 10, 0));
        assertThrows(IllegalArgumentException.class, () -> LlmMoney.costFen(10, 0, 10, -1));
    }
}
