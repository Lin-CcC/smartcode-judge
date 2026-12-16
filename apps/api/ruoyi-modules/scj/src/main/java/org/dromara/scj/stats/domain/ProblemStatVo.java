package org.dromara.scj.stats.domain;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 题目维度的提交与通过率统计（对应 PTA 题目列表的“提交通过率”列）。
 */
@Data
public class ProblemStatVo {

    private Long problemId;
    private String title;
    /** 活动内分值；非活动场景为 null */
    private BigDecimal score;

    private Integer submitCount = 0;
    private Integer acceptCount = 0;
    private Integer submitUsers = 0;
    private Integer acceptUsers = 0;
    /** 通过人数 / 提交人数（%），无人提交为 0 */
    private BigDecimal passRate = BigDecimal.ZERO;
    /** 提交者的最高得分均值 */
    private BigDecimal avgScore = BigDecimal.ZERO;
}
