package org.dromara.scj.submission.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.CodeSize;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.service.FunctionHarness;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.submission.domain.ScjSubmission;
import org.dromara.scj.submission.domain.ScjSubmissionCase;
import org.dromara.scj.submission.domain.vo.SubmissionCaseVo;
import org.dromara.scj.submission.domain.vo.SubmissionDetailVo;
import org.dromara.scj.submission.domain.vo.SubmissionRowVo;
import org.dromara.scj.submission.mapper.ScjSubmissionCaseMapper;
import org.dromara.scj.submission.mapper.ScjSubmissionMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SubmissionService {

    private final ScjSubmissionMapper submissionMapper;
    private final ScjSubmissionCaseMapper submissionCaseMapper;
    private final ActivityService activityService;
    private final ProblemService problemService;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjProblemMapper problemMapper;
    private final GradeService gradeService;
    private final JudgeResultWriter resultWriter;
    private final org.dromara.scj.common.UserRateGuard rateGuard;
    private final StringRedisTemplate redisTemplate;
    private final org.dromara.scj.course.service.LanguagePolicyService languagePolicy;

    @Value("${scj.judge.queue-key:scj:judge:queue}")
    private String queueKey;

    @Value("${scj.judge.callback-token:}")
    private String callbackToken;

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long attemptId, Long problemId, String language, String sourceCode) {
        if (StringUtils.isBlank(sourceCode)) {
            throw new ServiceException("代码不能为空");
        }
        CodeSize.requireWithin(sourceCode);
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!attempt.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("无权提交");
        }
        if (!"in_progress".equals(attempt.getStatus())) {
            throw new ServiceException("本次作答已交卷");
        }
        rateGuard.require("submit", 30, 60);
        ScjActivity activity = activityService.getById(attempt.getActivityId());
        if (!"published".equals(activity.getStatus())) {
            throw new ServiceException("活动未发布");
        }
        Date now = new Date();
        if (now.after(activity.getEndAt())) {
            throw new ServiceException("活动已结束");
        }
        if (attempt.getDeadlineAt() != null && now.after(attempt.getDeadlineAt())) {
            throw new ServiceException("已超过本次作答的服务端截止时间");
        }
        ScjActivityProblem item = activityProblemMapper.selectOne(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activity.getId())
            .eq(ScjActivityProblem::getProblemId, problemId));
        if (item == null) {
            throw new ServiceException("题目不在本次活动中");
        }
        ScjProblem problem = problemService.getById(problemId);
        languagePolicy.requireAllowed(activity, problem, language);
        List<ScjProblemCase> cases = problemService.listCases(problemId);
        if (cases.isEmpty()) {
            throw new ServiceException("题目没有测试用例，暂不能评测");
        }

        ScjSubmission submission = new ScjSubmission();
        submission.setAttemptId(attemptId);
        submission.setActivityId(activity.getId());
        submission.setProblemId(problemId);
        submission.setUserId(attempt.getUserId());
        submission.setLanguage(language);
        submission.setSourceCode(sourceCode);
        submission.setStatus("queued");
        submissionMapper.insert(submission);

        Map<String, Object> payload = buildPayload(submission.getId(), language, sourceCode, problem, cases);
        enqueueAfterCommit(JSONUtil.toJsonStr(payload));
        return submission.getId();
    }

    /**
     * 教师重测：以同一份源码新建一次提交，不改动历史提交（评测结果视为可重建的派生数据）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long rejudge(Long submissionId, ScjActivity activity) {
        ScjSubmission source = getById(submissionId);
        if (!source.getActivityId().equals(activity.getId())) {
            throw new ServiceException("提交不属于该活动");
        }
        ScjProblem problem = problemService.getById(source.getProblemId());
        List<ScjProblemCase> cases = problemService.listCases(source.getProblemId());
        if (cases.isEmpty()) {
            throw new ServiceException("题目没有测试用例，暂不能评测");
        }

        ScjSubmission submission = new ScjSubmission();
        submission.setAttemptId(source.getAttemptId());
        submission.setActivityId(source.getActivityId());
        submission.setProblemId(source.getProblemId());
        submission.setUserId(source.getUserId());
        submission.setLanguage(source.getLanguage());
        submission.setSourceCode(source.getSourceCode());
        submission.setStatus("queued");
        submissionMapper.insert(submission);

        Map<String, Object> payload = buildPayload(submission.getId(), source.getLanguage(),
            source.getSourceCode(), problem, cases);
        enqueueAfterCommit(JSONUtil.toJsonStr(payload));
        return submission.getId();
    }

    /**
     * 入队必须在事务提交后执行：先入队后回滚会留下指向不存在提交的孤儿任务，
     * Worker 回调 404 还会反复重试。
     */
    private void enqueueAfterCommit(String payload) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        redisTemplate.opsForList().leftPush(queueKey, payload);
                    }
                });
        } else {
            redisTemplate.opsForList().leftPush(queueKey, payload);
        }
    }

    private Map<String, Object> buildPayload(Long submissionId, String language, String sourceCode,
                                             ScjProblem problem, List<ScjProblemCase> cases) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("submissionId", submissionId);
        payload.put("language", language);
        payload.put("sourceCode", FunctionHarness.compose(problem, language, sourceCode));
        payload.put("timeLimitMs", problem.getTimeLimitMs());
        payload.put("memoryLimitMb", problem.getMemoryLimitMb());
        List<Map<String, Object>> casePayload = new ArrayList<>();
        for (ScjProblemCase itemCase : cases) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", itemCase.getId());
            row.put("input", itemCase.getInputData() == null ? "" : itemCase.getInputData());
            row.put("expected", itemCase.getExpectedOutput());
            row.put("score", itemCase.getScore());
            casePayload.add(row);
        }
        payload.put("cases", casePayload);
        return payload;
    }

    /**
     * 补偿重投：队列用 BRPOP 是破坏性读取，Worker 取走后若崩溃或回调失败，提交会永久停在 queued。
     * 这里把超时未完成的提交重新入队（回调按 submissionId 幂等，已完成的不受影响）。
     */
    public int requeueStale(long olderThanSeconds) {
        Date cutoff = new Date(System.currentTimeMillis() - olderThanSeconds * 1000L);
        List<ScjSubmission> stale = submissionMapper.selectList(Wrappers.lambdaQuery(ScjSubmission.class)
            .in(ScjSubmission::getStatus, List.of("queued", "judging"))
            .lt(ScjSubmission::getCreateTime, cutoff));
        int requeued = 0;
        for (ScjSubmission submission : stale) {
            ScjProblem problem = problemMapper.selectById(submission.getProblemId());
            List<ScjProblemCase> cases = problemService.listCases(submission.getProblemId());
            if (problem == null || cases.isEmpty()) {
                submission.setStatus("failed");
                submission.setVerdict("SE");
                submissionMapper.updateById(submission);
                continue;
            }
            submission.setStatus("queued");
            submissionMapper.updateById(submission);
            Map<String, Object> payload = buildPayload(submission.getId(), submission.getLanguage(),
                submission.getSourceCode(), problem, cases);
            redisTemplate.opsForList().leftPush(queueKey, JSONUtil.toJsonStr(payload));
            requeued++;
        }
        return requeued;
    }

    public ScjSubmission getById(Long id) {
        ScjSubmission submission = submissionMapper.selectById(id);
        if (submission == null) {
            throw new ServiceException("提交不存在");
        }
        return submission;
    }

    public List<ScjSubmission> listByAttempt(Long attemptId) {
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!LoginHelper.isSuperAdmin() && !LoginHelper.getUserId().equals(attempt.getUserId())) {
            throw new ServiceException("无权查看该作答");
        }
        return submissionMapper.selectList(Wrappers.lambdaQuery(ScjSubmission.class)
            .eq(ScjSubmission::getAttemptId, attemptId)
            .orderByDesc(ScjSubmission::getId));
    }

    public List<ScjSubmissionCase> caseResults(Long submissionId) {
        return submissionCaseMapper.selectList(Wrappers.lambdaQuery(ScjSubmissionCase.class)
            .eq(ScjSubmissionCase::getSubmissionId, submissionId)
            .orderByAsc(ScjSubmissionCase::getId));
    }

    /**
     * 教师端提交列表（可按题目、考生过滤）。
     */
    public TableDataInfo<SubmissionRowVo> pageByActivity(Long activityId, Long problemId, Long userId, PageQuery pageQuery) {
        LambdaQueryWrapper<ScjSubmission> lqw = Wrappers.lambdaQuery(ScjSubmission.class)
            .eq(ScjSubmission::getActivityId, activityId)
            .eq(problemId != null, ScjSubmission::getProblemId, problemId)
            .eq(userId != null, ScjSubmission::getUserId, userId)
            .orderByDesc(ScjSubmission::getId);
        return toRows(submissionMapper.selectPage(pageQuery.build(), lqw));
    }

    /**
     * 学生端自己的提交列表。
     */
    public TableDataInfo<SubmissionRowVo> pageMine(Long userId, Long activityId, PageQuery pageQuery) {
        LambdaQueryWrapper<ScjSubmission> lqw = Wrappers.lambdaQuery(ScjSubmission.class)
            .eq(ScjSubmission::getUserId, userId)
            .eq(activityId != null, ScjSubmission::getActivityId, activityId)
            .orderByDesc(ScjSubmission::getId);
        return toRows(submissionMapper.selectPage(pageQuery.build(), lqw));
    }

    private TableDataInfo<SubmissionRowVo> toRows(Page<ScjSubmission> page) {
        List<Long> problemIds = page.getRecords().stream().map(ScjSubmission::getProblemId).distinct().toList();
        Map<Long, String> titles = new HashMap<>();
        if (!problemIds.isEmpty()) {
            for (ScjProblem problem : problemMapper.selectList(Wrappers.lambdaQuery(ScjProblem.class)
                .in(ScjProblem::getId, problemIds))) {
                titles.put(problem.getId(), problem.getTitle());
            }
        }
        Map<String, BigDecimal> maxScores = new HashMap<>();
        Set<Long> activityIds = new LinkedHashSet<>();
        for (ScjSubmission submission : page.getRecords()) {
            activityIds.add(submission.getActivityId());
        }
        if (!problemIds.isEmpty() && !activityIds.isEmpty()) {
            for (ScjActivityProblem item : activityProblemMapper.selectList(Wrappers.lambdaQuery(ScjActivityProblem.class)
                .in(ScjActivityProblem::getActivityId, activityIds)
                .in(ScjActivityProblem::getProblemId, problemIds))) {
                maxScores.put(item.getActivityId() + ":" + item.getProblemId(), item.getScore());
            }
        }
        List<SubmissionRowVo> rows = new ArrayList<>();
        for (ScjSubmission submission : page.getRecords()) {
            rows.add(toRow(submission, titles.get(submission.getProblemId()),
                maxScores.get(submission.getActivityId() + ":" + submission.getProblemId())));
        }
        return new TableDataInfo<>(rows, page.getTotal());
    }

    private SubmissionRowVo toRow(ScjSubmission submission, String title, BigDecimal maxScore) {
        SubmissionRowVo row = new SubmissionRowVo();
        row.setId(submission.getId());
        row.setActivityId(submission.getActivityId());
        row.setAttemptId(submission.getAttemptId());
        row.setProblemId(submission.getProblemId());
        row.setProblemTitle(title);
        row.setUserId(submission.getUserId());
        row.setLanguage(submission.getLanguage());
        row.setStatus(submission.getStatus());
        row.setVerdict(submission.getVerdict());
        row.setScore(submission.getScore());
        row.setMaxScore(maxScore);
        row.setTimeMs(submission.getTimeMs());
        row.setMemoryKb(submission.getMemoryKb());
        row.setCreateTime(submission.getCreateTime());
        row.setJudgeAt(submission.getJudgeAt());
        return row;
    }

    /**
     * 提交详情（证据页）：资源用量 + 测试点表 + 源码 + 编译输出。
     */
    public SubmissionDetailVo detail(Long submissionId) {
        ScjSubmission submission = getById(submissionId);
        ScjProblem problem = problemMapper.selectById(submission.getProblemId());
        SubmissionDetailVo vo = new SubmissionDetailVo();
        vo.setId(submission.getId());
        vo.setActivityId(submission.getActivityId());
        vo.setAttemptId(submission.getAttemptId());
        vo.setProblemId(submission.getProblemId());
        vo.setUserId(submission.getUserId());
        vo.setLanguage(submission.getLanguage());
        vo.setStatus(submission.getStatus());
        vo.setVerdict(submission.getVerdict());
        vo.setScore(submission.getScore());
        vo.setTimeMs(submission.getTimeMs());
        vo.setMemoryKb(submission.getMemoryKb());
        vo.setCreateTime(submission.getCreateTime());
        vo.setJudgeAt(submission.getJudgeAt());
        vo.setSourceCode(submission.getSourceCode());
        vo.setCompileOutput(submission.getCompileOutput());
        if (problem != null) {
            vo.setProblemTitle(problem.getTitle());
            vo.setTimeLimitMs(problem.getTimeLimitMs());
            vo.setMemoryLimitMb(problem.getMemoryLimitMb());
        }
        ScjActivityProblem item = activityProblemMapper.selectOne(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, submission.getActivityId())
            .eq(ScjActivityProblem::getProblemId, submission.getProblemId()));
        if (item != null) {
            vo.setMaxScore(item.getScore());
        }

        Map<Long, ScjProblemCase> caseById = new HashMap<>();
        for (ScjProblemCase problemCase : problemService.listCases(submission.getProblemId())) {
            caseById.put(problemCase.getId(), problemCase);
        }
        List<SubmissionCaseVo> cases = new ArrayList<>();
        for (ScjSubmissionCase result : caseResults(submissionId)) {
            ScjProblemCase problemCase = caseById.get(result.getCaseId());
            SubmissionCaseVo caseVo = new SubmissionCaseVo();
            caseVo.setCaseId(result.getCaseId());
            caseVo.setVerdict(result.getVerdict());
            caseVo.setTimeMs(result.getTimeMs());
            caseVo.setMemoryKb(result.getMemoryKb());
            caseVo.setOutputExcerpt(result.getOutputExcerpt());
            if (problemCase != null) {
                caseVo.setSortNo(problemCase.getSortNo());
                caseVo.setCaseScore(problemCase.getScore());
                caseVo.setEarnedScore("AC".equals(result.getVerdict()) ? problemCase.getScore() : BigDecimal.ZERO);
            }
            cases.add(caseVo);
        }
        vo.setCases(cases);
        return vo;
    }
    @SuppressWarnings("unchecked")
    public void handleCallback(String token, Map<String, Object> body) {
        if (StringUtils.isBlank(callbackToken) || !callbackToken.equals(token)) {
            throw new ServiceException("评测回调令牌无效");
        }
        Long submissionId = Long.valueOf(String.valueOf(body.get("submissionId")));
        ScjSubmission submission = getById(submissionId);
        // 原子认领：重复/并发回调只有一个能把状态推进到 judging，其余直接返回
        int claimed = submissionMapper.update(null, Wrappers.lambdaUpdate(ScjSubmission.class)
            .eq(ScjSubmission::getId, submissionId)
            .ne(ScjSubmission::getStatus, "finished")
            .set(ScjSubmission::getStatus, "judging"));
        if (claimed == 0) {
            return;
        }
        submission.setStatus("judging");
        Map<Long, ScjProblemCase> caseMap = new HashMap<>();
        for (ScjProblemCase item : problemService.listCases(submission.getProblemId())) {
            caseMap.put(item.getId(), item);
        }
        ScjActivityProblem item = activityProblemMapper.selectOne(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, submission.getActivityId())
            .eq(ScjActivityProblem::getProblemId, submission.getProblemId()));
        ScjSubmission applied = resultWriter.write(submission, caseMap,
            (List<Map<String, Object>>) body.get("cases"), item == null ? null : item.getScore());
        if (applied == null) {
            return;
        }
        // 成绩重算在结果事务之外执行；并发回调下 MySQL 可能判本事务为死锁牺牲者，重算幂等可重试
        for (int attempt = 1; ; attempt++) {
            try {
                gradeService.recompute(applied.getActivityId(), applied.getUserId());
                break;
            } catch (org.springframework.dao.ConcurrencyFailureException e) {
                if (attempt >= 3) {
                    throw e;
                }
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
