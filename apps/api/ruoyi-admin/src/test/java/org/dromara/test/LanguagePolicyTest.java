package org.dromara.test;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.course.service.LanguagePolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("语言有效集解析：三层优先级与交集")
public class LanguagePolicyTest {

    @Test
    @DisplayName("活动覆盖课程，不叠加")
    public void activityOverridesCourse() {
        assertEquals(List.of("c"), LanguagePolicy.resolve("c,cpp,java", "c,cpp", "c"));
    }

    @Test
    @DisplayName("活动为空时退回课程默认")
    public void courseUsedWhenActivityBlank() {
        assertEquals(List.of("c", "cpp"), LanguagePolicy.resolve("c,cpp,java", "c,cpp", null));
    }

    @Test
    @DisplayName("两层都没要求时等于题目上限")
    public void neitherSetReturnsCap() {
        assertEquals(List.of("java", "c"), LanguagePolicy.resolve("java,c", "", "  "));
    }

    @Test
    @DisplayName("题目上限为空时按四种全允许")
    public void blankCapIsFull() {
        assertEquals(LanguagePolicy.FULL, LanguagePolicy.resolve(null, null, null));
    }

    @Test
    @DisplayName("结果顺序以题目声明为准，不受教师勾选顺序影响")
    public void orderFollowsProblemDeclaration() {
        assertEquals(List.of("c", "java"), LanguagePolicy.resolve("c,java,python", "java,c", null));
    }

    @Test
    @DisplayName("要求比上限宽时结果等于上限")
    public void wantWiderThanCapReturnsCap() {
        assertEquals(List.of("python"), LanguagePolicy.resolve("python", "python,java,c,cpp", null));
    }

    @Test
    @DisplayName("要求与上限无交集得到空集，发布期必须拒绝")
    public void disjointGivesEmpty() {
        assertEquals(List.of(), LanguagePolicy.resolve("java", "c", null));
    }

    @Test
    @DisplayName("解析阶段丢弃未知语言，防历史脏数据炸掉判据")
    public void unknownTokenDroppedWhenParsing() {
        assertEquals(List.of("c"), LanguagePolicy.resolve("c,java", "c,csharp", null));
    }

    @Test
    @DisplayName("保存阶段拒绝未知语言，绝不静默丢弃")
    public void unknownTokenRejectedWhenSaving() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> LanguagePolicy.normalizeRequired("c,csharp"));
        assertTrue(ex.getMessage().contains("csharp"), ex.getMessage());
    }

    @Test
    @DisplayName("去空白与去重")
    public void trimsAndDedupes() {
        assertEquals(List.of("c", "java"), LanguagePolicy.required(" c , java ,,c"));
    }

    @Test
    @DisplayName("全空字符串归一化为 null 即不限")
    public void blankNormalizesToNull() {
        assertNull(LanguagePolicy.normalizeRequired("   ,  "));
    }

    @Test
    @DisplayName("归一化后保持教师勾选顺序，稳定可回显")
    public void normalizeKeepsGivenOrder() {
        assertEquals("java,c", LanguagePolicy.normalizeRequired("java,c"));
    }

    @Test
    @DisplayName("supported 认 FULL 里的四种，其他不认")
    public void supportedCheck() {
        assertTrue(LanguagePolicy.supported("cpp"));
        assertFalse(LanguagePolicy.supported("go"));
        assertFalse(LanguagePolicy.supported(null));
    }
}
