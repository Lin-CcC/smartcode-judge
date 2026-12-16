package org.dromara.scj.problem.domain;

import lombok.Data;

/**
 * 参考解入参。语言的合法性由服务按题目的 languages 判定，不在这里写死枚举，
 * 否则新增语言要改两处。
 */
@Data
public class ProblemSolutionBo {

    private String language;

    private String sourceCode;
}
