package org.dromara.scj.llm.service;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 一次评阅的结构化建议结果。落库到 {@code scj_llm_review.parsed_json}。
 */
@Data
public class ReviewSuggestion {

    private List<Dimension> dimensions = new ArrayList<>();
    private BigDecimal total = BigDecimal.ZERO;
    private BigDecimal confidence = BigDecimal.ZERO;
    private String comment = "";
    private String provider;
    private String model;
    /** succeeded / failed / skipped */
    private String status;
    private String errorCode;
    private Integer latencyMs;
    private Integer tokenIn;
    private Integer tokenOut;

    @Data
    public static class Dimension {
        private String name;
        private BigDecimal max;
        private BigDecimal score;
        private String evidence;
    }
}
