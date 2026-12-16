package org.dromara.scj.problem.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.scj.problem.domain.ScjProblem;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 客观题自动判分。
 *
 * <p>计分口径（与 PTA 常见的多选题给分习惯一致，写死在此处便于审计）：
 * <ul>
 *   <li>判断 / 单选：对得满分，错得 0。</li>
 *   <li>多选：全选对满分；漏选且无错选得一半；有错选得 0。</li>
 *   <li>程序填空：按空的个数等比给分（逐空精确匹配，忽略首尾空白）。</li>
 * </ul>
 */
@Service
public class ObjectiveGrader {

    public static final String JUDGEMENT = "judgement";
    public static final String SINGLE = "single";
    public static final String MULTIPLE = "multiple";
    public static final String BLANK = "blank";

    private static final BigDecimal HALF = new BigDecimal("0.5");

    /** 系统当前支持的题型全集 */
    public static boolean isKnown(String type) {
        return "programming".equals(type) || "subjective".equals(type)
            || JUDGEMENT.equals(type) || SINGLE.equals(type) || MULTIPLE.equals(type) || BLANK.equals(type);
    }

    public boolean isObjective(String type) {
        return JUDGEMENT.equals(type) || SINGLE.equals(type) || MULTIPLE.equals(type) || BLANK.equals(type);
    }

    /**
     * @return 客观题得分；非客观题或题目标答缺失时返回 null（表示不自动判分）
     */
    public BigDecimal grade(ScjProblem problem, String payloadJson, BigDecimal maxScore) {
        if (problem == null || !isObjective(problem.getType()) || maxScore == null || maxScore.signum() <= 0) {
            return null;
        }
        JSONObject expected = parse(problem.getAnswerJson());
        JSONObject actual = parse(payloadJson);
        if (expected == null || actual == null) {
            return BigDecimal.ZERO;
        }
        return switch (problem.getType()) {
            case JUDGEMENT -> {
                String right = expected.getStr("value");
                String left = actual.getStr("value");
                // 题目标答缺失或学生未作答时不能因"两边都为空"判满分
                if (right == null || right.isBlank() || left == null || left.isBlank()) {
                    yield BigDecimal.ZERO;
                }
                yield normalizeBool(right) == normalizeBool(left) ? maxScore : BigDecimal.ZERO;
            }
            case SINGLE -> norm(expected.getStr("key")).equals(norm(actual.getStr("key"))) && !norm(actual.getStr("key")).isEmpty()
                ? maxScore : BigDecimal.ZERO;
            case MULTIPLE -> gradeMultiple(keys(expected.get("keys")), keys(actual.get("keys")), maxScore);
            case BLANK -> gradeBlank(strList(expected.get("blanks")), strList(actual.get("blanks")), maxScore);
            default -> null;
        };
    }

    private BigDecimal gradeMultiple(Set<String> expected, Set<String> actual, BigDecimal maxScore) {
        if (actual.isEmpty() || expected.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (actual.equals(expected)) {
            return maxScore;
        }
        boolean subset = expected.containsAll(actual);
        return subset ? maxScore.multiply(HALF).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
    }

    private BigDecimal gradeBlank(java.util.List<String> expected, java.util.List<String> actual, BigDecimal maxScore) {
        int slots = 0;
        int hit = 0;
        for (int i = 0; i < expected.size(); i++) {
            String right = expected.get(i) == null ? "" : expected.get(i).trim();
            if (right.isEmpty()) {
                continue;
            }
            slots++;
            String left = i < actual.size() && actual.get(i) != null ? actual.get(i).trim() : "";
            if (right.equals(left)) {
                hit++;
            }
        }
        if (slots == 0) {
            return BigDecimal.ZERO;
        }
        return maxScore.multiply(new BigDecimal(hit))
            .divide(new BigDecimal(slots), 2, RoundingMode.HALF_UP);
    }

    private JSONObject parse(String json) {
        if (json == null || json.isBlank() || !JSONUtil.isTypeJSONObject(json)) {
            return null;
        }
        return JSONUtil.parseObj(json);
    }

    private Set<String> keys(Object node) {
        Set<String> set = new LinkedHashSet<>();
        for (String item : strList(node)) {
            String key = norm(item);
            if (!key.isEmpty()) {
                set.add(key);
            }
        }
        return set;
    }

    private java.util.List<String> strList(Object node) {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (node instanceof JSONArray array) {
            for (Object element : array) {
                list.add(String.valueOf(element));
            }
        } else if (node != null) {
            list.add(String.valueOf(node));
        }
        return list;
    }

    private String norm(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private boolean normalizeBool(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(v) || "1".equals(v) || "t".equals(v) || "y".equals(v) || "对".equals(v) || "是".equals(v);
    }
}
