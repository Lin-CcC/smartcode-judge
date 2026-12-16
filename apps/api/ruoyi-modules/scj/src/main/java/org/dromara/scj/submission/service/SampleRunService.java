package org.dromara.scj.submission.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.CodeSize;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.domain.vo.SelftestCaseVo;
import org.dromara.scj.selftest.domain.vo.SelftestRunVo;
import org.dromara.scj.selftest.service.SelftestService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 编程题「运行样例」：只跑 sampleFlag=Y 的公开用例，不建提交、不写成绩。
 *
 * <p>结果落到 {@code scj_selftest_run}（actorRole=student、caseScope=sample），
 * 与教师自测共用一条队列与一个回调。接口路径与响应形状保持学生端原样，
 * 只在内部把 sink 从一次性 Redis 缓存换成持久化表——这样可以跨会话回看，
 * 也避免再养第二条判题通道。
 */
@Service
@RequiredArgsConstructor
public class SampleRunService {

    private final ActivityService activityService;
    private final ProblemService problemService;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final UserRateGuard rateGuard;
    private final SelftestService selftestService;
    private final LanguagePolicyService languagePolicy;

    public String start(Long attemptId, Long problemId, String language, String sourceCode) {
        if (StringUtils.isBlank(sourceCode)) {
            throw new ServiceException("代码不能为空");
        }
        CodeSize.requireWithin(sourceCode);
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!attempt.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("无权自测");
        }
        if (!"in_progress".equals(attempt.getStatus())) {
            throw new ServiceException("本次作答已交卷");
        }
        rateGuard.require("sample", 20, 60);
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
        if (StringUtils.isBlank(language)) {
            throw new ServiceException("请选择编程语言");
        }
        languagePolicy.requireAllowed(activity, problem, language);
        List<ScjProblemCase> cases = new ArrayList<>();
        for (ScjProblemCase candidate : problemService.listCases(problemId)) {
            if ("Y".equals(candidate.getSampleFlag())) {
                cases.add(candidate);
            }
        }
        if (cases.isEmpty()) {
            throw new ServiceException("该题暂无可运行的样例");
        }
        Long runId = selftestService.startForStudent(problem, language, sourceCode, cases);
        return String.valueOf(runId);
    }

    /** 按旧版字段名回读，学生端无需改动即可从 Redis 缓存切到持久化结果。 */
    public Map<String, Object> poll(String runId) {
        Long id = parseRunId(runId);
        if (id == null) {
            throw new ServiceException("自测结果已过期，请重新运行");
        }
        SelftestRunVo run = selftestService.studentSampleRun(id, LoginHelper.getUserId());
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("status", run.getStatus());
        record.put("verdict", run.getVerdict());
        record.put("compileOutput", run.getCompileOutput() == null ? "" : run.getCompileOutput());
        List<Map<String, Object>> cases = new ArrayList<>();
        for (SelftestCaseVo one : run.getCases()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("caseId", one.getCaseId());
            row.put("verdict", one.getVerdict());
            row.put("timeMs", one.getTimeMs());
            row.put("memoryKb", one.getMemoryKb());
            row.put("output", one.getOutputExcerpt() == null ? "" : one.getOutputExcerpt());
            cases.add(row);
        }
        record.put("cases", cases);
        return record;
    }

    /** 只接受自增主键形态，挡掉路径穿越与 32 位 hex 时代的旧链接。 */
    private static Long parseRunId(String runId) {
        if (StringUtils.isBlank(runId) || runId.length() > 19) {
            return null;
        }
        for (int i = 0; i < runId.length(); i++) {
            if (!Character.isDigit(runId.charAt(i))) {
                return null;
            }
        }
        try {
            return Long.valueOf(runId);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
