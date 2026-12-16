package org.dromara.scj.selftest.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.common.CodeSize;
import org.dromara.scj.common.JudgeRunQueue;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.service.FunctionHarness;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.domain.ScjSelftestRunCase;
import org.dromara.scj.selftest.domain.vo.SelftestCaseVo;
import org.dromara.scj.selftest.domain.vo.SelftestRunVo;
import org.dromara.scj.selftest.mapper.SelftestRunCaseMapper;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 教师出题自测的发起、回收与查询。
 *
 * <p>与提交的区别是本质性的：自测不建 attempt、不算成绩、不进排名，
 * 所以它既不能复用 {@code scj_submission}（该表 attempt_id/activity_id 均 NOT NULL），
 * 也不能复用提交回调（那段逻辑按 activity_id 取分值折算）。
 *
 * <p>刻意<b>不加事务</b>：入队是 Redis 操作，放进事务里会出现"先入队、后回滚"的孤儿任务，
 * Worker 跑完回调时找不到记录只能反复重试。这里跑的是单条 insert + 立即入队。
 */
@Service
@RequiredArgsConstructor
public class SelftestService {

    public static final String ACTOR_TEACHER = "teacher";
    public static final String ACTOR_STUDENT = "student";
    public static final String SCOPE_ALL = "all";
    public static final String SCOPE_SAMPLE = "sample";
    /** 入队时先占位，Worker 回收后写真实判定 */
    public static final String VERDICT_PENDING = "PENDING";

    private static final int MAX_OUTPUT_CHARS = 2000;
    private static final int MAX_COMPILE_CHARS = 4000;

    private final SelftestRunMapper runMapper;
    private final SelftestRunCaseMapper runCaseMapper;
    private final ProblemService problemService;
    private final JudgeRunQueue judgeQueue;
    private final UserRateGuard rateGuard;
    private final LanguagePolicyService languagePolicy;

    @org.springframework.beans.factory.annotation.Value("${scj.judge.selftest-queue-key:scj:judge:selftest:queue}")
    private String selftestQueueKey;

    @org.springframework.beans.factory.annotation.Value("${scj.judge.callback-token:}")
    private String callbackToken;

    /**
     * 教师自测：跑全部用例（含隐藏点）。源码缺省时取该语言的参考解。
     *
     * <p>不受题目集的语言要求约束——题还没进任何题目集时就要能验，此时没有活动层可解析。
     */
    public Long startByTeacher(Long problemId, String language, String sourceCode) {
        rateGuard.require("selftest-teacher", 10, 60);
        ScjProblem problem = problemService.getById(problemId);
        problemService.checkOwner(problem);
        languagePolicy.requireSupported(problem, language);

        String code = sourceCode;
        if (StringUtils.isBlank(code)) {
            code = problemService.findSolutionCode(problemId, language);
            if (StringUtils.isBlank(code)) {
                throw new ServiceException("请先保存该语言的参考解");
            }
        }
        // 取来的参考解同样要过长度上限：它可能是很久以前存的
        CodeSize.requireWithin(code);

        List<ScjProblemCase> cases = problemService.listCases(problemId);
        if (cases.isEmpty()) {
            throw new ServiceException("题目没有测试用例，暂不能自测");
        }
        return enqueue(problem, language, code, cases, ACTOR_TEACHER, SCOPE_ALL);
    }

    /**
     * 学生「运行样例」的持久化入队：与教师自测同一条队列、同一套结果表，
     * 只差 actorRole/caseScope，用例由调用方先筛成公开样例。
     */
    public Long startForStudent(ScjProblem problem, String language, String sourceCode, List<ScjProblemCase> sampleCases) {
        return enqueue(problem, language, sourceCode, sampleCases, ACTOR_STUDENT, SCOPE_SAMPLE);
    }

    /**
     * 先拼模板再落库：语言与模板不匹配时 {@link FunctionHarness#compose} 会抛错，
     * 放在 insert 之前才不会留下永远排队中的孤儿记录。
     */
    private Long enqueue(ScjProblem problem, String language, String sourceCode, List<ScjProblemCase> cases,
                         String actorRole, String caseScope) {
        String composed = FunctionHarness.compose(problem, language, sourceCode);

        ScjSelftestRun run = new ScjSelftestRun();
        run.setProblemId(problem.getId());
        run.setUserId(LoginHelper.getUserId());
        run.setActorRole(actorRole);
        run.setCaseScope(caseScope);
        run.setLanguage(language);
        run.setSourceCode(sourceCode);
        run.setCaseTotal(cases.size());
        run.setStatus("queued");
        runMapper.insert(run);

        // 用例的 sort_no/sample_flag 在入队这一刻定死，回调时不回查题库
        for (ScjProblemCase item : cases) {
            ScjSelftestRunCase snapshot = new ScjSelftestRunCase();
            snapshot.setRunId(run.getId());
            snapshot.setCaseId(item.getId());
            snapshot.setSortNo(item.getSortNo() == null ? 1 : item.getSortNo());
            snapshot.setSampleFlag(StringUtils.isBlank(item.getSampleFlag()) ? "N" : item.getSampleFlag());
            snapshot.setVerdict(VERDICT_PENDING);
            runCaseMapper.insert(snapshot);
        }

        judgeQueue.push(new JudgeRunQueue.Run(selftestQueueKey, "selftest", "selftestRunId",
            String.valueOf(run.getId()), language, composed,
            problem.getTimeLimitMs(), problem.getMemoryLimitMb(), cases));
        return run.getId();
    }

    /**
     * 回收 Worker 结果。状态机 queued → running → finished，
     * 靠"原子认领"保证重复回调只会写一批用例行。
     */
    public void writeResult(String token, Map<String, Object> body) {
        if (StringUtils.isBlank(callbackToken) || !callbackToken.equals(token)) {
            throw new ServiceException("评测回调令牌无效");
        }
        Object rawRunId = body.get("selftestRunId");
        if (rawRunId == null) {
            return;
        }
        Long runId = Long.valueOf(String.valueOf(rawRunId));
        int claimed = runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getId, runId)
            .eq(ScjSelftestRun::getStatus, "queued")
            .set(ScjSelftestRun::getStatus, "running"));
        if (claimed == 0) {
            return;
        }

        String compileOutput = trim(str(body.get("compileOutput")), MAX_COMPILE_CHARS);
        if (StringUtils.isNotBlank(compileOutput)) {
            runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
                .eq(ScjSelftestRun::getId, runId)
                .set(ScjSelftestRun::getCompileOutput, compileOutput));
        }
        for (Map<String, Object> item : caseRows(body)) {
            Long caseId = toLong(item.get("caseId"));
            if (caseId == null) {
                continue;
            }
            runCaseMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRunCase.class)
                .eq(ScjSelftestRunCase::getRunId, runId)
                .eq(ScjSelftestRunCase::getCaseId, caseId)
                .set(ScjSelftestRunCase::getVerdict, StringUtils.isBlank(str(item.get("verdict"))) ? "SE" : str(item.get("verdict")))
                .set(ScjSelftestRunCase::getTimeMs, toInt(item.get("timeMs")))
                .set(ScjSelftestRunCase::getMemoryKb, toInt(item.get("memoryKb")))
                .set(ScjSelftestRunCase::getOutputExcerpt, trim(str(item.get("output")), MAX_OUTPUT_CHARS)));
        }
        runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getId, runId)
            .eq(ScjSelftestRun::getStatus, "running")
            .set(ScjSelftestRun::getStatus, "finished")
            .set(ScjSelftestRun::getVerdict, StringUtils.isBlank(str(body.get("verdict"))) ? "SE" : str(body.get("verdict")))
            .set(ScjSelftestRun::getFinishAt, new Date()));
    }

    /** 发起者本人才能读；学生侧结果还要裁掉隐藏点。 */
    public SelftestRunVo detailForViewer(Long runId) {
        return trimForViewer(getOwned(runId));
    }

    /**
     * 学生「运行样例」回读：只认本人发起的 student/sample 记录。
     *
     * <p>不复用 {@link #getOwned}——那条路径给超管留了旁路，而样例自测是学生自己的草稿，
     * 旁人（包括超管）没有查看的必要。
     */
    public SelftestRunVo studentSampleRun(Long runId, Long userId) {
        ScjSelftestRun run = runMapper.selectById(runId);
        if (run == null) {
            throw new ServiceException("自测结果已过期，请重新运行");
        }
        if (!ACTOR_STUDENT.equals(run.getActorRole()) || !SCOPE_SAMPLE.equals(run.getCaseScope())
            || !run.getUserId().equals(userId)) {
            throw new ServiceException("无权查看该自测结果");
        }
        return trimForViewer(toVo(run, loadCases(runId)));
    }

    /** 出题页回看：最近一次教师自测（含结果与逐用例），没有则返回 null。 */
    public SelftestRunVo latestTeacherRun(Long problemId) {
        problemService.checkOwner(problemService.getById(problemId));
        ScjSelftestRun run = runMapper.selectOne(Wrappers.lambdaQuery(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getProblemId, problemId)
            .eq(ScjSelftestRun::getActorRole, ACTOR_TEACHER)
            .orderByDesc(ScjSelftestRun::getCreateTime)
            .last("limit 1"));
        if (run == null) {
            return null;
        }
        return trimForViewer(toVo(run, loadCases(run.getId())));
    }

    private SelftestRunVo getOwned(Long runId) {
        ScjSelftestRun run = runMapper.selectById(runId);
        if (run == null) {
            throw new ServiceException("自测记录不存在");
        }
        if (!LoginHelper.isSuperAdmin() && !run.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("无权查看该自测记录");
        }
        return toVo(run, loadCases(runId));
    }

    /**
     * 学生侧裁剪：过滤掉非样例、序号按样例集合重排、抹掉 sample_flag。
     *
     * <p>学生「运行样例」已落到本表（actorRole=student、caseScope=sample），
     * 理论上不存在隐藏点；仍然过一遍裁剪，防止以后放宽 scope 时把隐藏点漏出去。
     */
    private SelftestRunVo trimForViewer(SelftestRunVo vo) {
        if (vo == null || !ACTOR_STUDENT.equals(vo.getActorRole())) {
            return vo;
        }
        List<SelftestCaseVo> kept = new ArrayList<>();
        for (SelftestCaseVo one : vo.getCases()) {
            if ("Y".equals(one.getSampleFlag())) {
                one.setSampleFlag(null);
                one.setSortNo(kept.size() + 1);
                kept.add(one);
            }
        }
        vo.setCases(kept);
        return vo;
    }

    private List<ScjSelftestRunCase> loadCases(Long runId) {
        return runCaseMapper.selectList(Wrappers.lambdaQuery(ScjSelftestRunCase.class)
            .eq(ScjSelftestRunCase::getRunId, runId)
            .orderByAsc(ScjSelftestRunCase::getSortNo));
    }

    private SelftestRunVo toVo(ScjSelftestRun run, List<ScjSelftestRunCase> rows) {
        SelftestRunVo vo = new SelftestRunVo();
        vo.setId(run.getId());
        vo.setProblemId(run.getProblemId());
        vo.setActorRole(run.getActorRole());
        vo.setCaseScope(run.getCaseScope());
        vo.setLanguage(run.getLanguage());
        vo.setStatus(run.getStatus());
        vo.setVerdict(run.getVerdict());
        vo.setCompileOutput(run.getCompileOutput());
        vo.setFailReason(run.getFailReason());
        vo.setCaseTotal(run.getCaseTotal());
        vo.setCreateTime(run.getCreateTime());
        vo.setFinishAt(run.getFinishAt());
        List<SelftestCaseVo> cases = new ArrayList<>();
        for (ScjSelftestRunCase row : rows) {
            SelftestCaseVo one = new SelftestCaseVo();
            one.setCaseId(row.getCaseId());
            one.setSortNo(row.getSortNo());
            one.setSampleFlag(row.getSampleFlag());
            one.setVerdict(row.getVerdict());
            one.setTimeMs(row.getTimeMs());
            one.setMemoryKb(row.getMemoryKb());
            one.setOutputExcerpt(row.getOutputExcerpt());
            cases.add(one);
        }
        vo.setCases(cases);
        return vo;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> caseRows(Map<String, Object> body) {
        Object raw = body.get("cases");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                rows.add((Map<String, Object>) map);
            }
        }
        return rows;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer toInt(Object value) {
        Long parsed = toLong(value);
        return parsed == null ? 0 : parsed.intValue();
    }
}
