package org.dromara.test;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.common.CodeSize;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 源码上限只允许有一个出处：提交、运行样例、教师自测三条路都得卡同一条线，
 * 否则会出现"能提交不能自测"这种只在边界上才暴露的错位。
 */
@Tag("dev")
@DisplayName("源码上限：提交与自测共用同一个出处")
public class CodeSizeTest {

    @Test
    @DisplayName("恰好 64KB 放过")
    void exactlyLimitPasses() {
        assertDoesNotThrow(() -> CodeSize.requireWithin("a".repeat(CodeSize.MAX_SOURCE_BYTES)));
    }

    @Test
    @DisplayName("超出 64KB 拒绝，文案与原提交路径逐字一致")
    void overLimitRejected() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> CodeSize.requireWithin("a".repeat(CodeSize.MAX_SOURCE_BYTES + 1)));
        assertEquals("代码超过 64KB 限制", ex.getMessage());
    }
}
