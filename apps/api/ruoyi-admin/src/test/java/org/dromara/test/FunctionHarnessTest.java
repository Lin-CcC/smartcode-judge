package org.dromara.test;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.service.FunctionHarness;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 函数题的学生代码要在入队前被模板包起来，三条提交路径（正式提交、样例运行、教师自测）
 * 共用这一个出处，避免出现"提交能跑、自测跑不了"的错位。
 */
@Tag("dev")
@DisplayName("函数题模板：只在装配评测载荷时拼接")
public class FunctionHarnessTest {

    private ScjProblem functionProblem(String template, String language) {
        ScjProblem problem = new ScjProblem();
        problem.setType("programming");
        problem.setFunctionTemplate(template);
        problem.setFunctionLanguage(language);
        return problem;
    }

    @Test
    @DisplayName("非函数题原样返回学生代码")
    void passthroughWhenNoTemplate() {
        ScjProblem problem = new ScjProblem();
        assertEquals("print(1)", FunctionHarness.compose(problem, "python", "print(1)"));
    }

    @Test
    @DisplayName("模板为空串也视为非函数题")
    void passthroughWhenBlankTemplate() {
        assertEquals("print(1)", FunctionHarness.compose(functionProblem("  ", "python"), "python", "print(1)"));
    }

    @Test
    @DisplayName("语言与函数题指定语言不一致时拒绝")
    void rejectLanguageMismatch() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> FunctionHarness.compose(functionProblem("import sys\n{{code}}\nmain()", "python"), "java", "int x;"));
        assertEquals("本题为函数题，只支持 python", ex.getMessage());
    }

    @Test
    @DisplayName("模板缺少占位时拒绝，而不是把学生代码悄悄丢掉")
    void rejectMissingPlaceholder() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> FunctionHarness.compose(functionProblem("print('hi')", "python"), "python", "def f(): pass"));
        assertEquals("函数题模板缺少 {{code}} 占位", ex.getMessage());
    }

    @Test
    @DisplayName("模板已有但语言缺失时给出明确错误，而不是 NPE")
    void rejectMissingLanguage() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> FunctionHarness.compose(functionProblem("{{code}}", null), "python", "x"));
        assertEquals("函数题未指定语言", ex.getMessage());
    }

    @Test
    @DisplayName("学生代码被替换进占位，模板前后缀保留")
    void composeIntoPlaceholder() {
        String template = "import sys\n\n{{code}}\n\nif __name__ == '__main__':\n    main()";
        assertEquals(
            "import sys\n\ndef solve(x):\n    return x * 2\n\nif __name__ == '__main__':\n    main()",
            FunctionHarness.compose(functionProblem(template, "python"), "python", "def solve(x):\n    return x * 2"));
    }

    @Test
    @DisplayName("占位出现多次时全部替换")
    void composeReplacesEveryPlaceholder() {
        assertEquals("a\nx\nb\nx", FunctionHarness.compose(functionProblem("a\n{{code}}\nb\n{{code}}", "cpp"), "cpp", "x"));
    }
}
