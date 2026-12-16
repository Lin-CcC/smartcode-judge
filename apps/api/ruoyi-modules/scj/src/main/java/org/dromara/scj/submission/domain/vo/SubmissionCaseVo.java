package org.dromara.scj.submission.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 测试点结果行（对应 PTA 提交详情的“评测详情”表：测试点/结果/用时/内存/得分）。
 */
@Data
public class SubmissionCaseVo {

    private Long caseId;
    private Integer sortNo;
    private String verdict;
    private Integer timeMs;
    private Integer memoryKb;
    /** 该测试点分值 */
    private BigDecimal caseScore;
    /** 本提交在该测试点得到的分数 */
    private BigDecimal earnedScore;
    private String outputExcerpt;
}
