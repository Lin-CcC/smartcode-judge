package org.dromara.scj.answer.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.mapper.ScjAnswerMapper;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.service.ObjectiveGrader;
import org.dromara.scj.problem.service.ProblemService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

/**
 * 作答保存：客观题即时判分、主观题与程序题草稿落库（支撑断线续考）。
 */
@Service
@RequiredArgsConstructor
public class AnswerService {

    private static final int MAX_PAYLOAD_BYTES = 64 * 1024;

    private final ScjAnswerMapper answerMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjAttemptMapper attemptMapper;
    private final ActivityService activityService;
    private final ProblemService problemService;
    private final ObjectiveGrader grader;
    private final org.dromara.scj.common.UserRateGuard rateGuard;

    @Transactional(rollbackFor = Exception.class)
    public ScjAnswer save(Long attemptId, Long problemId, String payload) {
        rateGuard.require("answer-save", 180, 60);
        if (payload != null && payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new ServiceException("作答内容超过 64KB 限制");
        }
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!attempt.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("无权作答");
        }
        if (!"in_progress".equals(attempt.getStatus())) {
            throw new ServiceException("本次作答已交卷");
        }
        ScjActivity activity = activityService.getById(attempt.getActivityId());
        if (!"published".equals(activity.getStatus())) {
            throw new ServiceException("活动未发布");
        }
        if (new Date().after(activity.getEndAt())) {
            throw new ServiceException("活动已结束");
        }
        if (attempt.getDeadlineAt() != null && new Date().after(attempt.getDeadlineAt())) {
            throw new ServiceException("已超过本次作答的服务端截止时间");
        }
        ScjActivityProblem item = activityProblemMapper.selectOne(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activity.getId())
            .eq(ScjActivityProblem::getProblemId, problemId));
        if (item == null) {
            throw new ServiceException("题目不在本次活动中");
        }
        ScjProblem problem = problemService.getById(problemId);

        BigDecimal autoScore = grader.grade(problem, payload, item.getScore());
        ScjAnswer exists = answerMapper.selectOne(Wrappers.lambdaQuery(ScjAnswer.class)
            .eq(ScjAnswer::getAttemptId, attemptId)
            .eq(ScjAnswer::getProblemId, problemId));
        Date now = new Date();
        if (exists == null) {
            ScjAnswer answer = new ScjAnswer();
            answer.setAttemptId(attemptId);
            answer.setProblemId(problemId);
            answer.setPayload(payload == null ? "{}" : payload);
            answer.setWordCount(wordCount(problem.getType(), payload));
            answer.setScore(autoScore);
            answer.setVersion(1);
            answer.setSavedAt(now);
            answerMapper.insert(answer);
            return answer;
        }
        exists.setPayload(payload == null ? "{}" : payload);
        exists.setWordCount(wordCount(problem.getType(), payload));
        exists.setScore(autoScore != null ? autoScore : exists.getScore());
        exists.setVersion((exists.getVersion() == null ? 0 : exists.getVersion()) + 1);
        exists.setSavedAt(now);
        answerMapper.updateById(exists);
        return exists;
    }

    public List<ScjAnswer> listByAttempt(Long attemptId) {
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!LoginHelper.isSuperAdmin() && !attempt.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("无权查看该作答");
        }
        return answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
            .eq(ScjAnswer::getAttemptId, attemptId));
    }

    /**
     * 教师端：按活动+题目取全班作答（用于主观题评阅）。
     */
    public List<ScjAnswer> listForReview(Long activityId, Long problemId) {
        List<Long> attemptIds = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
                .select(ScjAttempt::getId)
                .eq(ScjAttempt::getActivityId, activityId))
            .stream().map(ScjAttempt::getId).toList();
        if (attemptIds.isEmpty()) {
            return List.of();
        }
        return answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
            .in(ScjAnswer::getAttemptId, attemptIds)
            .eq(problemId != null, ScjAnswer::getProblemId, problemId));
    }

    public ScjAnswer get(Long attemptId, Long problemId) {
        return answerMapper.selectOne(Wrappers.lambdaQuery(ScjAnswer.class)
            .eq(ScjAnswer::getAttemptId, attemptId)
            .eq(ScjAnswer::getProblemId, problemId));
    }

    /**
     * 主观题人工终分（LLM 只提供建议，最终分数必须由人写）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void setManualScore(Long answerId, BigDecimal score, BigDecimal maxScore) {
        ScjAnswer answer = answerMapper.selectById(answerId);
        if (answer == null) {
            throw new ServiceException("作答不存在");
        }
        if (score == null || score.signum() < 0 || (maxScore != null && score.compareTo(maxScore) > 0)) {
            throw new ServiceException("分数超出该题分值范围");
        }
        answer.setScore(score);
        answer.setScoredBy(LoginHelper.getUserId());
        answer.setScoredAt(new Date());
        answerMapper.updateById(answer);
    }

    private int wordCount(String type, String payload) {
        if (StringUtils.isBlank(payload)) {
            return 0;
        }
        return payload.codePointCount(0, payload.length());
    }
}
