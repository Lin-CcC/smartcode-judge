package org.dromara.scj.grade.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.mapper.ScjAnswerMapper;
import org.dromara.scj.grade.domain.GradeRowVo;
import org.dromara.scj.grade.domain.ScjGrade;
import org.dromara.scj.grade.domain.ScjGradeAdjustment;
import org.dromara.scj.grade.mapper.ScjGradeAdjustmentMapper;
import org.dromara.scj.grade.mapper.ScjGradeMapper;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.submission.domain.ScjSubmission;
import org.dromara.scj.submission.mapper.ScjSubmissionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class GradeService {

    private final ScjGradeMapper gradeMapper;
    private final ScjSubmissionMapper submissionMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjAttemptMapper attemptMapper;
    private final ScjAnswerMapper answerMapper;
    private final ScjProblemMapper problemMapper;
    private final ScjGradeAdjustmentMapper adjustmentMapper;

    /**
     * 按每题历史最高分重算成绩。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjGrade recompute(Long activityId, Long userId) {
        List<ScjActivityProblem> problems = activityProblemMapper.selectList(
            Wrappers.lambdaQuery(ScjActivityProblem.class)
                .eq(ScjActivityProblem::getActivityId, activityId)
                .orderByAsc(ScjActivityProblem::getSortNo));
        List<ScjSubmission> submissions = submissionMapper.selectList(
            Wrappers.lambdaQuery(ScjSubmission.class)
                .eq(ScjSubmission::getActivityId, activityId)
                .eq(ScjSubmission::getUserId, userId)
                .eq(ScjSubmission::getStatus, "finished"));

        Map<Long, ScjSubmission> best = new HashMap<>();
        for (ScjSubmission submission : submissions) {
            best.merge(submission.getProblemId(), submission, (a, b) -> {
                BigDecimal sa = a.getScore() == null ? BigDecimal.ZERO : a.getScore();
                BigDecimal sb = b.getScore() == null ? BigDecimal.ZERO : b.getScore();
                return sa.compareTo(sb) >= 0 ? a : b;
            });
        }

        Map<Long, ScjAnswer> answers = new HashMap<>();
        ScjAttempt attemptRow = attemptMapper.selectOne(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activityId)
            .eq(ScjAttempt::getUserId, userId));
        if (attemptRow != null) {
            for (ScjAnswer answer : answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
                .eq(ScjAnswer::getAttemptId, attemptRow.getId()))) {
                answers.put(answer.getProblemId(), answer);
            }
        }

        BigDecimal total = BigDecimal.ZERO;
        BigDecimal maxTotal = BigDecimal.ZERO;
        boolean pendingReview = false;
        boolean hasSubjective = false;
        List<Map<String, Object>> detail = new ArrayList<>();
        for (ScjActivityProblem item : problems) {
            ScjProblem problem = problemMapper.selectById(item.getProblemId());
            String type = problem == null || problem.getType() == null ? "programming" : problem.getType();
            BigDecimal score;
            String verdict = null;
            Long submissionId = null;
            if ("programming".equals(type)) {
                ScjSubmission submission = best.get(item.getProblemId());
                score = submission == null || submission.getScore() == null
                    ? BigDecimal.ZERO : submission.getScore();
                if (submission != null) {
                    verdict = submission.getVerdict();
                    submissionId = submission.getId();
                }
            } else {
                ScjAnswer answer = answers.get(item.getProblemId());
                if (answer == null || answer.getScore() == null) {
                    score = BigDecimal.ZERO;
                    // 主观题没有终分就是"待评阅"；客观题在保存时已判分，不会走到这里
                    pendingReview = pendingReview || "subjective".equals(type);
                } else {
                    score = answer.getScore();
                }
                hasSubjective = hasSubjective || "subjective".equals(type);
            }
            total = total.add(score);
            maxTotal = maxTotal.add(item.getScore() == null ? BigDecimal.ZERO : item.getScore());
            Map<String, Object> row = new HashMap<>();
            row.put("problemId", item.getProblemId());
            row.put("type", type);
            row.put("maxScore", item.getScore());
            row.put("score", score);
            row.put("verdict", verdict);
            row.put("submissionId", submissionId);
            detail.add(row);
        }
        BigDecimal autoTotal = total.setScale(2, RoundingMode.HALF_UP);

        List<ScjGradeAdjustment> adjustments = adjustmentMapper.selectList(Wrappers.lambdaQuery(ScjGradeAdjustment.class)
            .eq(ScjGradeAdjustment::getActivityId, activityId)
            .eq(ScjGradeAdjustment::getUserId, userId));
        BigDecimal adjust = adjustments.stream().map(ScjGradeAdjustment::getDelta).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal finalTotal = autoTotal.add(adjust);
        if (finalTotal.signum() < 0) {
            // 允许调到 0，不允许负分
            adjust = adjust.subtract(finalTotal);
            finalTotal = BigDecimal.ZERO;
        } else if (maxTotal.signum() > 0 && finalTotal.compareTo(maxTotal) > 0) {
            // 人工加分不能把总分抬过卷面满分
            adjust = adjust.subtract(finalTotal.subtract(maxTotal));
            finalTotal = maxTotal;
        }

        ScjGrade grade = gradeMapper.selectOne(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activityId)
            .eq(ScjGrade::getUserId, userId));
        String reviewState = !hasSubjective ? "none" : (pendingReview ? "pending_review" : "reviewed");
        boolean scoreChanged = grade != null
            && (grade.getScore() == null || grade.getScore().compareTo(finalTotal) != 0);
        if (grade == null) {
            grade = new ScjGrade();
            grade.setActivityId(activityId);
            grade.setUserId(userId);
            grade.setScore(finalTotal);
            grade.setAdjustScore(adjust);
            grade.setReviewState(reviewState);
            grade.setDetailJson(JSONUtil.toJsonStr(detail));
            grade.setPublished("N");
            gradeMapper.insert(grade);
        } else {
            // 已发布成绩被重算改动时必须退回"未发布"，由教师确认后重新发布，避免学生端分数静默变化
            boolean withdraw = "Y".equals(grade.getPublished()) && scoreChanged;
            gradeMapper.update(null, Wrappers.lambdaUpdate(ScjGrade.class)
                .eq(ScjGrade::getId, grade.getId())
                .set(ScjGrade::getScore, finalTotal)
                .set(ScjGrade::getAdjustScore, adjust)
                .set(ScjGrade::getReviewState, reviewState)
                .set(ScjGrade::getDetailJson, JSONUtil.toJsonStr(detail))
                .set(withdraw, ScjGrade::getPublished, "N"));
            grade.setScore(finalTotal);
            grade.setAdjustScore(adjust);
            grade.setReviewState(reviewState);
            grade.setDetailJson(JSONUtil.toJsonStr(detail));
            if (withdraw) {
                grade.setPublished("N");
            }
        }

        if (attemptRow != null) {
            // 只写分数列：整实体回写会把并发交卷刚写的 submitted 状态覆盖回 in_progress
            attemptMapper.update(null, Wrappers.lambdaUpdate(ScjAttempt.class)
                .eq(ScjAttempt::getId, attemptRow.getId())
                .set(ScjAttempt::getScore, finalTotal));
            attemptRow.setScore(finalTotal);
        }
        return grade;
    }

    /**
     * 人工调分：只追加留痕记录，再由 recompute 统一折算，保证任何时刻都能从事实重算。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjGrade adjust(Long activityId, Long userId, BigDecimal delta, String reason, Long problemId) {
        if (delta == null || delta.signum() == 0) {
            throw new ServiceException("调整分值不能为 0");
        }
        if (reason == null || reason.trim().length() < 4) {
            throw new ServiceException("必须填写调整原因（至少 4 字）");
        }
        ScjGrade grade = get(activityId, userId);
        if (grade == null) {
            grade = recompute(activityId, userId);
        }
        ScjGradeAdjustment record = new ScjGradeAdjustment();
        record.setGradeId(grade.getId());
        record.setActivityId(activityId);
        record.setUserId(userId);
        record.setProblemId(problemId);
        record.setDelta(delta.setScale(2, RoundingMode.HALF_UP));
        record.setReason(reason.trim());
        record.setOperatorId(LoginHelper.getUserId());
        adjustmentMapper.insert(record);
        return recompute(activityId, userId);
    }

    public List<ScjGradeAdjustment> adjustments(Long activityId, Long userId) {
        return adjustmentMapper.selectList(Wrappers.lambdaQuery(ScjGradeAdjustment.class)
            .eq(ScjGradeAdjustment::getActivityId, activityId)
            .eq(userId != null, ScjGradeAdjustment::getUserId, userId)
            .orderByDesc(ScjGradeAdjustment::getId));
    }

    public ScjGrade get(Long activityId, Long userId) {
        return gradeMapper.selectOne(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activityId)
            .eq(ScjGrade::getUserId, userId));
    }

    public List<ScjGrade> listByActivity(Long activityId) {
        return gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activityId)
            .orderByDesc(ScjGrade::getScore));
    }

    /**
     * 教师端成绩行：附带学生昵称，避免只暴露雪花 ID。
     */
    public List<GradeRowVo> listRowsByActivity(Long activityId) {
        List<GradeRowVo> rows = new ArrayList<>();
        for (ScjGrade grade : listByActivity(activityId)) {
            GradeRowVo row = new GradeRowVo();
            row.setActivityId(grade.getActivityId());
            row.setUserId(grade.getUserId());
            row.setScore(grade.getScore());
            row.setAdjustScore(grade.getAdjustScore());
            row.setReviewState(grade.getReviewState());
            row.setPublished(grade.getPublished());
            row.setDetailJson(grade.getDetailJson());
            row.setUpdateTime(grade.getUpdateTime());
            rows.add(row);
        }
        return rows;
    }

    public List<ScjGrade> myGrades() {
        return gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getUserId, LoginHelper.getUserId())
            .eq(ScjGrade::getPublished, "Y")
            .orderByDesc(ScjGrade::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long activityId) {
        List<ScjGrade> grades = listByActivity(activityId);
        for (ScjGrade grade : grades) {
            // 主观题尚未终审（0 分只是占位）不发布，避免学生看到错误分数
            if ("pending_review".equals(grade.getReviewState())) {
                continue;
            }
            // 只写发布标记，避免整实体回写覆盖并发重算刚写入的分数
            gradeMapper.update(null, Wrappers.lambdaUpdate(ScjGrade.class)
                .eq(ScjGrade::getId, grade.getId())
                .set(ScjGrade::getPublished, "Y"));
        }
    }

    public void requirePublishedOrOwner(ScjGrade grade, boolean owner) {
        if (grade == null) {
            throw new ServiceException("成绩不存在");
        }
        if (!owner && !"Y".equals(grade.getPublished())) {
            throw new ServiceException("成绩尚未发布");
        }
    }
}
