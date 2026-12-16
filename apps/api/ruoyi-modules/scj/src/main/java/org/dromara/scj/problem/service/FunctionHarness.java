package org.dromara.scj.problem.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.scj.problem.domain.ScjProblem;

/**
 * 函数题：学生只写函数体，入评测前由后端套上题目模板。
 * 提交、样例运行、教师自测三条路径共用这里，保证送进判题机的代码完全一致。
 */
public final class FunctionHarness {

    static final String PLACEHOLDER = "{{code}}";

    private FunctionHarness() {
    }

    public static String compose(ScjProblem problem, String language, String sourceCode) {
        if (problem == null || StringUtils.isBlank(problem.getFunctionTemplate())) {
            return sourceCode;
        }
        if (StringUtils.isBlank(problem.getFunctionLanguage())) {
            throw new ServiceException("函数题未指定语言");
        }
        if (!problem.getFunctionLanguage().equals(language)) {
            throw new ServiceException("本题为函数题，只支持 " + problem.getFunctionLanguage());
        }
        String template = problem.getFunctionTemplate();
        if (!template.contains(PLACEHOLDER)) {
            throw new ServiceException("函数题模板缺少 {{code}} 占位");
        }
        return template.replace(PLACEHOLDER, sourceCode);
    }
}
