package org.dromara.scj.llm.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.mapper.ScjAnswerMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.domain.ScjLlmReview;
import org.dromara.scj.llm.domain.ScjLlmReviewDecision;
import org.dromara.scj.llm.mapper.ScjLlmReviewDecisionMapper;
import org.dromara.scj.llm.mapper.ScjLlmReviewMapper;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.service.ProblemService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 主观题评阅编排：取建议 → 落库 → 人工终审 → 计分。
 *
 * <p>铁律：模型只写 {@code scj_llm_review}，最终分数只能由 {@link #decide} 由人写入。
 * 来源三档：{@code local}（不联网启发式）、{@code platform}（学校额度）、{@code byok}（本人 KEY）；
 * 后两者统一走 {@link LlmGateway}，台账与错误码由网关负责。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmReviewService {

    private static final List<String> GATE_ERRORS = List.of(
        "consent_required", "quota_exceeded", "no_credential", "rate_limited",
        "disabled", "endpoint_blocked", "no_model", "key_invalid");

    private final ScjLlmReviewMapper reviewMapper;
    private final ScjLlmReviewDecisionMapper decisionMapper;
    private final ScjAnswerMapper answerMapper;
    private final ScjAttemptMapper attemptMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ProblemService problemService;
    private final GradeService gradeService;
    private final LlmProperties properties;
    private final List<LlmReviewer> reviewers;
    private final LocalHeuristicReviewer localReviewer;
    private final LlmGateway gateway;

    public record Options(String source, Long modelId, Long credentialId) {
    }

    public static final Options DEFAULT_OPTIONS = new Options("local", null, null);

    /**
     * 单份评阅：先取数，再取建议（本地或网关），最后落库。
     *
     * <p>刻意不加 {@code @Transactional}：模型调用是网络阻塞操作，放在事务里会长时间占用数据库连接。
     * 评阅建议本身是"追加记录"，不需要与取数/落库保持同一事务。
     */
    public ScjLlmReview review(ScjActivity activity, Long problemId, Long userId, Options options) {
        ScjProblem problem = problemService.getById(problemId);
        ScjAnswer answer = findAnswer(activity.getId(), problemId, userId);

        Options opts = options == null ? DEFAULT_OPTIONS : options;
        String requested = StringUtils.isBlank(opts.source()) ? "local" : opts.source().trim().toLowerCase();
        if (List.of("local", "platform", "byok").indexOf(requested) < 0) {
            throw new ServiceException("未知来源：" + requested);
        }
        // L-11：总闸关闭时一切外发关闭，评阅退回本地启发式并如实标注
        boolean forcedLocal = !properties.isEnabled();
        String source = forcedLocal ? "local" : requested;

        ScjLlmReview review = baseReview(activity, problemId, userId, answer);
        review.setSource(source);
        Map<String, Object> extra = new LinkedHashMap<>();
        if (forcedLocal) {
            extra.put("fallback", "disabled");
        }

        ReviewSuggestion suggestion;
        if ("local".equals(source)) {
            LlmReviewer reviewer = forcedLocal
                ? localReviewer
                : reviewers.stream().filter(item -> item.supports(properties.getProvider())).findFirst()
                    .orElseThrow(() -> new ServiceException("未找到评阅器：" + properties.getProvider()));
            suggestion = reviewer.review(problem, textOf(answer), properties);
            review.setProvider(suggestion.getProvider());
            review.setModel(suggestion.getModel());
        } else {
            // 网关的 userId 是"发起人"：同意、配额、限流、台账都记在登录教师名下；
            // 被评学生只写在 scj_llm_review.user_id，不承担计费
            LlmGateway.Result call = gateway.call(new LlmGateway.Request(
                "review", source, opts.modelId(), opts.credentialId(), LoginHelper.getUserId(),
                ReviewPrompts.system(), ReviewPrompts.user(problem, textOf(answer)),
                properties.getTemperature(), properties.getMaxTokens(),
                activity.getId(), problemId, null));
            review.setProvider("openai");
            review.setModel(call.modelCode());
            review.setModelId(call.modelId());
            review.setUsageId(call.usageId());
            extra.put("costFen", call.costFen());
            extra.put("tokenEstimated", call.tokenEstimated());
            suggestion = call.ok()
                ? ReviewParser.parse(problem, call.content(), "openai", call.modelName(),
                    (int) call.latencyMs(), call.promptTokens(), call.completionTokens())
                : failed(call);
        }

        applySuggestion(review, suggestion, extra);
        review.setFinishedAt(new Date());
        reviewMapper.insert(review);
        return review;
    }

    /**
     * 批量给建议（不写分数）。返回成功份数。
     *
     * <p>不加事务：每份建议独立落库，单份失败不拖累整批，也不会在事务里串行等待多次模型调用。
     * 但闸门类错误（未同意、超额、限流、总闸关闭）是系统性失败，必须整批中止而不是静默返回 0。
     */
    public int reviewBatch(ScjActivity activity, Long problemId, Options options) {
        List<Long> userIds = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
                .select(ScjAttempt::getUserId)
                .eq(ScjAttempt::getActivityId, activity.getId()))
            .stream().map(ScjAttempt::getUserId).distinct().limit(properties.getMaxBatch()).toList();
        int done = 0;
        for (Long userId : userIds) {
            try {
                ScjLlmReview review = review(activity, problemId, userId, options);
                if ("succeeded".equals(review.getStatus())) {
                    done++;
                }
            } catch (ServiceException e) {
                if (isGateError(e.getMessage())) {
                    throw e;
                }
                log.warn("批量评阅跳过 activity={} problem={} user={}：{}",
                    activity.getId(), problemId, userId, e.getMessage());
            } catch (Exception e) {
                log.warn("批量评阅跳过 activity={} problem={} user={}：{}",
                    activity.getId(), problemId, userId, e.getMessage());
            }
        }
        return done;
    }

    public ScjLlmReview getById(Long reviewId) {
        ScjLlmReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new ServiceException("评阅记录不存在");
        }
        return review;
    }

    public List<ScjLlmReview> listByProblem(Long activityId, Long problemId) {
        List<ScjLlmReview> rows = reviewMapper.selectList(Wrappers.lambdaQuery(ScjLlmReview.class)
            .eq(ScjLlmReview::getActivityId, activityId)
            .eq(problemId != null, ScjLlmReview::getProblemId, problemId)
            .orderByDesc(ScjLlmReview::getId));
        if (rows.isEmpty()) {
            return rows;
        }
        // 同一目标可能因重复评阅产生多条建议，评阅台只保留每人最新一条
        Map<Long, ScjLlmReview> keep = new LinkedHashMap<>();
        for (ScjLlmReview row : rows) {
            keep.putIfAbsent(row.getUserId(), row);
        }
        List<ScjLlmReview> latest = new ArrayList<>(keep.values());
        List<Long> ids = latest.stream().map(ScjLlmReview::getId).toList();
        Map<Long, ScjLlmReviewDecision> byReview = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ScjLlmReviewDecision decision : decisionMapper.selectList(Wrappers.lambdaQuery(ScjLlmReviewDecision.class)
                .in(ScjLlmReviewDecision::getLlmReviewId, ids))) {
                byReview.put(decision.getLlmReviewId(), decision);
            }
        }
        latest.forEach(row -> row.setDecision(byReview.get(row.getId())));
        return latest;
    }

    /**
     * 人工终审：accept 采纳建议分，override 用给定分，reject 记 0 分。
     */
    @Transactional(rollbackFor = Exception.class)
    public void decide(Long reviewId, String decision, BigDecimal finalScore, String comment) {
        ScjLlmReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new ServiceException("评阅记录不存在");
        }
        ScjActivityProblem item = activityProblemMapper.selectOne(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, review.getActivityId())
            .eq(ScjActivityProblem::getProblemId, review.getProblemId()));
        BigDecimal maxScore = item == null ? null : item.getScore();
        BigDecimal score;
        if ("accept".equals(decision)) {
            score = suggestedTotal(review);
        } else if ("override".equals(decision)) {
            if (finalScore == null) {
                throw new ServiceException("改分必须给出分数");
            }
            score = finalScore;
        } else if ("reject".equals(decision)) {
            score = BigDecimal.ZERO;
        } else {
            throw new ServiceException("未知决定：" + decision);
        }
        if (score.signum() < 0 || (maxScore != null && score.compareTo(maxScore) > 0)) {
            throw new ServiceException("分数超出该题分值范围（0 ~ " + (maxScore == null ? "?" : maxScore.toPlainString()) + "）");
        }

        ScjLlmReviewDecision exists = decisionMapper.selectOne(Wrappers.lambdaQuery(ScjLlmReviewDecision.class)
            .eq(ScjLlmReviewDecision::getLlmReviewId, reviewId));
        ScjLlmReviewDecision record = exists == null ? new ScjLlmReviewDecision() : exists;
        record.setLlmReviewId(reviewId);
        record.setReviewerId(LoginHelper.getUserId());
        record.setDecision(decision);
        record.setFinalScore(score.setScale(2, RoundingMode.HALF_UP));
        record.setComment(comment);
        if (exists == null) {
            decisionMapper.insert(record);
        } else {
            decisionMapper.updateById(record);
        }

        if (review.getAnswerId() != null) {
            ScjAnswer answer = answerMapper.selectById(review.getAnswerId());
            if (answer != null) {
                answer.setScore(record.getFinalScore());
                answer.setScoredBy(LoginHelper.getUserId());
                answer.setScoredAt(new Date());
                answerMapper.updateById(answer);
            }
        }
        gradeService.recompute(review.getActivityId(), review.getUserId());
    }

    private ScjAnswer findAnswer(Long activityId, Long problemId, Long userId) {
        ScjAttempt attempt = attemptMapper.selectOne(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activityId)
            .eq(ScjAttempt::getUserId, userId));
        return attempt == null ? null : answerMapper.selectOne(Wrappers.lambdaQuery(ScjAnswer.class)
            .eq(ScjAnswer::getAttemptId, attempt.getId())
            .eq(ScjAnswer::getProblemId, problemId));
    }

    private ScjLlmReview baseReview(ScjActivity activity, Long problemId, Long userId, ScjAnswer answer) {
        ScjLlmReview review = new ScjLlmReview();
        review.setActivityId(activity.getId());
        review.setProblemId(problemId);
        review.setUserId(userId);
        review.setAnswerId(answer == null ? null : answer.getId());
        review.setMode("subjective");
        review.setPromptVersion(properties.getPromptVersion());
        review.setNeedsHumanReview(1);
        review.setStatus("running");
        review.setConfidence(BigDecimal.ZERO);
        return review;
    }

    private ReviewSuggestion failed(LlmGateway.Result call) {
        ReviewSuggestion suggestion = new ReviewSuggestion();
        suggestion.setProvider("openai");
        suggestion.setModel(call.modelName());
        suggestion.setStatus("failed");
        suggestion.setErrorCode(call.errorCode());
        suggestion.setComment(call.errorMessage() == null ? "" : call.errorMessage());
        suggestion.setConfidence(BigDecimal.ZERO);
        suggestion.setLatencyMs((int) call.latencyMs());
        suggestion.setTokenIn(call.promptTokens());
        suggestion.setTokenOut(call.completionTokens());
        return suggestion;
    }

    private void applySuggestion(ScjLlmReview review, ReviewSuggestion suggestion, Map<String, Object> extra) {
        review.setStatus(suggestion.getStatus());
        review.setErrorCode(suggestion.getErrorCode());
        Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("source", review.getSource());
        parsed.put("dimensions", suggestion.getDimensions());
        parsed.put("total", suggestion.getTotal());
        parsed.put("comment", suggestion.getComment() == null ? "" : suggestion.getComment());
        parsed.put("provider", suggestion.getProvider() == null ? "" : suggestion.getProvider());
        parsed.put("model", suggestion.getModel() == null ? "" : suggestion.getModel());
        parsed.putAll(extra);
        review.setParsedJson(JSONUtil.toJsonStr(parsed));
        review.setConfidence(suggestion.getConfidence() == null ? BigDecimal.ZERO : suggestion.getConfidence());
        review.setLatencyMs(suggestion.getLatencyMs());
        review.setTokenIn(suggestion.getTokenIn());
        review.setTokenOut(suggestion.getTokenOut());
        // 政策：无论置信度高低，LLM 建议一律需要人工终审；置信度只用于教师端排序与提示
        review.setNeedsHumanReview(1);
    }

    private boolean isGateError(String message) {
        if (message == null) {
            return false;
        }
        return GATE_ERRORS.stream().anyMatch(message::startsWith);
    }

    private BigDecimal suggestedTotal(ScjLlmReview review) {
        if (review.getParsedJson() == null || !JSONUtil.isTypeJSONObject(review.getParsedJson())) {
            throw new ServiceException("该评阅没有可用建议，请改分");
        }
        BigDecimal total = JSONUtil.parseObj(review.getParsedJson()).getBigDecimal("total");
        if (total == null) {
            throw new ServiceException("建议中缺少总分，请改分");
        }
        return total;
    }

    private String textOf(ScjAnswer answer) {
        if (answer == null || answer.getPayload() == null || !JSONUtil.isTypeJSONObject(answer.getPayload())) {
            return "";
        }
        String text = JSONUtil.parseObj(answer.getPayload()).getStr("text");
        return text == null ? "" : text;
    }
}
