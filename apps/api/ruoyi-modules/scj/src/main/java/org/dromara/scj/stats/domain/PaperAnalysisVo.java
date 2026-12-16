package org.dromara.scj.stats.domain;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 试卷分析（对应 PTA 的题目统计与教学常考的难度/区分度指标）。
 */
@Data
public class PaperAnalysisVo {

    private Long activityId;
    private String title;
    private String kind;
    private BigDecimal totalScore = BigDecimal.ZERO;
    private int studentCount;
    private BigDecimal avgScore = BigDecimal.ZERO;
    private BigDecimal avgScoreRate = BigDecimal.ZERO;
    private BigDecimal passRate = BigDecimal.ZERO;
    private BigDecimal maxScore = BigDecimal.ZERO;
    private BigDecimal minScore = BigDecimal.ZERO;
    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        private Long problemId;
        private String title;
        private String type;
        private BigDecimal maxScore = BigDecimal.ZERO;
        private int answeredCount;
        private BigDecimal avgScore = BigDecimal.ZERO;
        /** 难度系数 P = 平均得分 / 满分（越大越易） */
        private BigDecimal difficulty = BigDecimal.ZERO;
        private BigDecimal scoreRate = BigDecimal.ZERO;
        private int fullScoreCount;
        private int zeroScoreCount;
        /** 区分度 D = 高分组得分率 − 低分组得分率（27% 分组法） */
        private BigDecimal discrimination = BigDecimal.ZERO;
        /** 编程题判定分布 */
        private Map<String, Integer> verdicts = new LinkedHashMap<>();
        /** 客观题选项分布 */
        private Map<String, Integer> options = new LinkedHashMap<>();
        private String suggestion;
    }
}
