package org.dromara.test;

import org.dromara.scj.llm.service.ReviewParser;
import org.dromara.scj.llm.service.ReviewSuggestion;
import org.dromara.scj.problem.domain.ScjProblem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("dev")
@DisplayName("模型输出解析：解析失败只记 failed，不猜分数")
public class ReviewParserTest {

    private static ScjProblem problem(String rubric) {
        ScjProblem problem = new ScjProblem();
        problem.setTitle("两数之和");
        problem.setRubricJson(rubric);
        return problem;
    }

    @Test
    @DisplayName("正常 JSON：维度求和、置信度保留三位")
    public void parsesDimensionsAndConfidence() {
        String content = "```json\n{\"dimensions\":[{\"name\":\"正确性\",\"max\":10,\"score\":8,\"evidence\":\"hash 表\"}],"
            + "\"total\":8,\"confidence\":0.8123,\"comment\":\"思路正确\"}\n```";
        ReviewSuggestion s = ReviewParser.parse(problem("[{\"name\":\"正确性\",\"max\":10}]"), content,
            "openai", "mock-gpt", 123, 100, 50);
        assertEquals("succeeded", s.getStatus());
        assertEquals(new BigDecimal("8.00"), s.getTotal());
        assertEquals(new BigDecimal("0.812"), s.getConfidence());
        assertEquals(1, s.getDimensions().size());
        assertEquals(123, s.getLatencyMs());
        assertEquals(100, s.getTokenIn());
        assertNull(s.getErrorCode());
    }

    @Test
    @DisplayName("超过满分的建议夹回满分并留痕 clamped_to_max")
    public void clampsOverMax() {
        String content = "{\"total\":99,\"confidence\":0.9,\"comment\":\"\"}";
        ReviewSuggestion s = ReviewParser.parse(problem("[{\"max\":10},{\"max\":5}]"), content,
            "openai", "m", 1, 1, 1);
        assertEquals(new BigDecimal("15.00"), s.getTotal());
        assertEquals("clamped_to_max", s.getErrorCode());
    }

    @Test
    @DisplayName("没有 JSON 大括号：unparsable_output，绝不返回分数")
    public void unparsableContentFails() {
        ReviewSuggestion s = ReviewParser.parse(problem("[]"), "抱歉，我无法评阅", "openai", "m", 1, 1, 1);
        assertEquals("failed", s.getStatus());
        assertEquals("unparsable_output", s.getErrorCode());
        assertEquals(BigDecimal.ZERO, s.getTotal());
    }

    @Test
    @DisplayName("空内容：empty_content")
    public void blankContentFails() {
        ReviewSuggestion s = ReviewParser.parse(problem("[]"), "  ", "openai", "m", 1, 1, 1);
        assertEquals("failed", s.getStatus());
        assertEquals("empty_content", s.getErrorCode());
    }

    @Test
    @DisplayName("置信度夹到 [0,1]")
    public void confidenceClamped() {
        String content = "{\"total\":1,\"confidence\":7,\"comment\":\"\"}";
        assertEquals(new BigDecimal("1.000"),
            ReviewParser.parse(problem("[]"), content, "openai", "m", 1, 1, 1).getConfidence());
        String negative = "{\"total\":1,\"confidence\":-2,\"comment\":\"\"}";
        assertEquals(new BigDecimal("0.000"),
            ReviewParser.parse(problem("[]"), negative, "openai", "m", 1, 1, 1).getConfidence());
    }
}
