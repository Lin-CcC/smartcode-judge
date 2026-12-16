package org.dromara.scj.llm.service;

import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.problem.domain.ScjProblem;

/**
 * 评阅建议器。实现必须只产出**建议**，不直接写最终分数。
 */
public interface LlmReviewer {

    boolean supports(String provider);

    ReviewSuggestion review(ScjProblem problem, String studentAnswer, LlmProperties properties);
}
