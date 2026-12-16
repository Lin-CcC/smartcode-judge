package org.dromara.scj.problem.domain;

import lombok.Data;

import java.util.List;

/**
 * 题目保存请求（题目 + 用例）
 */
@Data
public class ProblemSaveBo {

    private Long id;

    private Long courseId;

    private String title;

    private String type;

    private Integer difficulty;

    private String statementMd;

    private String inputSpec;

    private String outputSpec;

    private String optionsJson;

    private String answerJson;

    private String rubricJson;

    private String languages;

    /** 函数题模板，{{code}} 为学生代码插入点 */
    private String functionTemplate;

    /** 函数题唯一可用语言 */
    private String functionLanguage;

    private Integer timeLimitMs;

    private Integer memoryLimitMb;

    private String status;

    private List<ScjProblemCase> cases;
}
