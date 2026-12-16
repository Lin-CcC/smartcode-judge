package org.dromara.scj.stats.domain;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 管理端活动统计行（spec §8）：只有聚合列，不含题面、源码与提交句柄。
 */
@Data
public class AdminActivitySummaryVo {

    private Long activityId;
    private String title;
    private String kind;
    private String status;
    private Long classId;
    private String className;
    private Date startAt;
    private Date endAt;

    /** 应考人数（班级学生数） */
    private Integer memberCount;
    private Integer startedCount;
    private Integer submittedCount;
    private BigDecimal totalScore = BigDecimal.ZERO;
    private BigDecimal avgScore = BigDecimal.ZERO;
    private BigDecimal passRate = BigDecimal.ZERO;
}
