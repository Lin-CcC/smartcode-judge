package org.dromara.scj.llm.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.problem.domain.ScjProblem;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 本地启发式建议器（不联网、不调用模型）。
 *
 * <p>它<b>不判断对错</b>，只按作答的长度与结构完整度给出一个保守的参考分布，
 * 并把置信度固定压到很低，强制走人工终审。用途有两个：
 * ①在没有本地模型的开发/考试机房环境里，把「建议 → 终审 → 计分 → 留痕」这条链路跑通并可测；
 * ②让教师端界面在模型不可用时仍然可用（显示"未接入模型"而不是报错）。
 */
@Service
public class LocalHeuristicReviewer implements LlmReviewer {

    /** 认为"答得比较充分"的字符数 */
    private static final int FULL_LENGTH = 600;

    @Override
    public boolean supports(String provider) {
        return "local".equalsIgnoreCase(provider);
    }

    @Override
    public ReviewSuggestion review(ScjProblem problem, String studentAnswer, LlmProperties properties) {
        ReviewSuggestion suggestion = new ReviewSuggestion();
        suggestion.setProvider("local");
        suggestion.setModel("local-heuristic-v1");
        String text = studentAnswer == null ? "" : studentAnswer.trim();
        if (text.isEmpty()) {
            suggestion.setStatus("succeeded");
            suggestion.setTotal(BigDecimal.ZERO);
            suggestion.setConfidence(BigDecimal.ONE.setScale(3, RoundingMode.HALF_UP));
            suggestion.setComment("空白作答，可直接判 0 分。");
            return suggestion;
        }
        double lengthRatio = Math.min(1.0, text.length() / (double) FULL_LENGTH);
        int lines = text.split("\\R").length;
        // 有分点/换行结构视为组织性更好，最多贡献 0.2 的系数
        double structure = Math.min(1.0, lines / 5.0) * 0.2;
        double ratio = Math.min(1.0, lengthRatio * 0.8 + structure);

        JSONArray rubric = parseRubric(problem.getRubricJson());
        BigDecimal total = BigDecimal.ZERO;
        for (Object element : rubric) {
            if (!(element instanceof cn.hutool.json.JSONObject node)) {
                continue;
            }
            BigDecimal max = node.getBigDecimal("max") == null ? BigDecimal.TEN : node.getBigDecimal("max");
            BigDecimal score = max.multiply(BigDecimal.valueOf(ratio)).setScale(2, RoundingMode.HALF_UP);
            ReviewSuggestion.Dimension dimension = new ReviewSuggestion.Dimension();
            dimension.setName(node.getStr("name", "未命名维度"));
            dimension.setMax(max);
            dimension.setScore(score);
            dimension.setEvidence("按作答长度 " + text.length() + " 字与结构行数 " + lines + " 估算，未判断内容正确性");
            suggestion.getDimensions().add(dimension);
            total = total.add(score);
        }
        if (suggestion.getDimensions().isEmpty()) {
            // 题目没配评分标准时不给假分数，直接要求人工
            suggestion.setStatus("skipped");
            suggestion.setErrorCode("rubric_missing");
            suggestion.setConfidence(BigDecimal.ZERO);
            suggestion.setComment("该题未配置评分标准，无法给出建议，请人工评分。");
            return suggestion;
        }
        suggestion.setTotal(total.setScale(2, RoundingMode.HALF_UP));
        suggestion.setConfidence(BigDecimal.valueOf(0.30).setScale(3, RoundingMode.HALF_UP));
        suggestion.setStatus("succeeded");
        suggestion.setComment("本地启发式建议（未接入模型，不判断正确性），必须由教师终审。");
        return suggestion;
    }

    private JSONArray parseRubric(String rubricJson) {
        if (rubricJson == null || rubricJson.isBlank() || !JSONUtil.isTypeJSONArray(rubricJson)) {
            return new JSONArray();
        }
        return JSONUtil.parseArray(rubricJson);
    }
}
