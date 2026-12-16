package org.dromara.scj.llm.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.scj.problem.domain.ScjProblem;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 把模型输出解析成结构化建议。解析失败只记 {@code failed}，绝不猜测分数。
 */
public final class ReviewParser {

    private ReviewParser() {
    }

    public static ReviewSuggestion parse(ScjProblem problem, String content,
                                         String provider, String model,
                                         Integer latencyMs, Integer tokenIn, Integer tokenOut) {
        ReviewSuggestion suggestion = new ReviewSuggestion();
        suggestion.setProvider(provider);
        suggestion.setModel(model);
        suggestion.setLatencyMs(latencyMs);
        suggestion.setTokenIn(tokenIn);
        suggestion.setTokenOut(tokenOut);
        if (content == null || content.isBlank()) {
            suggestion.setStatus("failed");
            suggestion.setErrorCode("empty_content");
            suggestion.setConfidence(BigDecimal.ZERO);
            return suggestion;
        }
        String json = extractJson(content);
        if (json == null) {
            suggestion.setStatus("failed");
            suggestion.setErrorCode("unparsable_output");
            suggestion.setComment(content.length() > 500 ? content.substring(0, 500) : content);
            suggestion.setConfidence(BigDecimal.ZERO);
            return suggestion;
        }
        JSONObject node = JSONUtil.parseObj(json);
        BigDecimal maxTotal = rubricMax(problem);
        JSONArray dims = node.getJSONArray("dimensions");
        BigDecimal total = BigDecimal.ZERO;
        if (dims != null) {
            for (Object element : dims) {
                JSONObject dimension = (JSONObject) element;
                ReviewSuggestion.Dimension item = new ReviewSuggestion.Dimension();
                item.setName(dimension.getStr("name", "维度"));
                item.setMax(dimension.getBigDecimal("max"));
                item.setScore(dimension.getBigDecimal("score") == null ? BigDecimal.ZERO : dimension.getBigDecimal("score"));
                item.setEvidence(dimension.getStr("evidence", ""));
                suggestion.getDimensions().add(item);
                total = total.add(item.getScore());
            }
        }
        if (node.getBigDecimal("total") != null) {
            total = node.getBigDecimal("total");
        }
        if (maxTotal.signum() > 0 && total.compareTo(maxTotal) > 0) {
            // 模型给出超过满分的答案时夹回满分并压低置信度，交由人工
            total = maxTotal;
            suggestion.setErrorCode("clamped_to_max");
        }
        suggestion.setTotal(total.setScale(2, RoundingMode.HALF_UP));
        BigDecimal confidence = node.getBigDecimal("confidence") == null ? BigDecimal.ZERO : node.getBigDecimal("confidence");
        suggestion.setConfidence(confidence.min(BigDecimal.ONE).max(BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP));
        suggestion.setComment(node.getStr("comment", ""));
        suggestion.setStatus("succeeded");
        return suggestion;
    }

    private static BigDecimal rubricMax(ScjProblem problem) {
        if (problem.getRubricJson() == null || !JSONUtil.isTypeJSONArray(problem.getRubricJson())) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (Object element : JSONUtil.parseArray(problem.getRubricJson())) {
            BigDecimal max = ((JSONObject) element).getBigDecimal("max");
            sum = sum.add(max == null ? BigDecimal.ZERO : max);
        }
        return sum;
    }

    private static String extractJson(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        return (start >= 0 && end > start) ? content.substring(start, end + 1) : null;
    }
}
