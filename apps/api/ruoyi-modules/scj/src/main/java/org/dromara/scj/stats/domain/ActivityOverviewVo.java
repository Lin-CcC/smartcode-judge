package org.dromara.scj.stats.domain;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 活动概览指标（对应 PTA 题目集概览：规模指标 + 试卷 + 考生 + 时间线）。
 */
@Data
public class ActivityOverviewVo {

    private Long activityId;
    private String title;
    private String kind;
    private String status;
    private Date startAt;
    private Date endAt;
    private Integer durationMin;
    private Long classId;
    private String className;

    /** 应考人数（班级成员中的学生） */
    private Integer memberCount;
    private Integer problemCount;
    /** 试卷总分 */
    private BigDecimal totalScore = BigDecimal.ZERO;

    private Integer startedCount;
    private Integer submittedCount;
    private Integer gradedCount;
    private Integer submissionCount;

    private BigDecimal avgScore = BigDecimal.ZERO;
    private BigDecimal maxScore = BigDecimal.ZERO;
    private BigDecimal minScore = BigDecimal.ZERO;
    /** 及格率：得分率不低于 60% 的考生占比 */
    private BigDecimal passRate = BigDecimal.ZERO;
    /** 平均得分率（%） */
    private BigDecimal avgScoreRate = BigDecimal.ZERO;

    private List<Bucket> scoreBuckets = new ArrayList<>();
    private List<ProblemStatVo> problems = new ArrayList<>();

    @Data
    public static class Bucket {
        private String label;
        private Integer count;

        public Bucket() {
        }

        public Bucket(String label, Integer count) {
            this.label = label;
            this.count = count;
        }
    }
}
