package org.dromara.test;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.JudgeRunQueue;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.domain.ScjSelftestRunCase;
import org.dromara.scj.selftest.mapper.SelftestRunCaseMapper;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.dromara.scj.selftest.service.SelftestService;
import org.dromara.scj.submission.service.SampleRunService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("学生运行样例：只跑公开样例、落自测表、不产生提交")
public class SampleRunServiceTest {

    private static final long RUN_DB_ID = 77L;
    private static final String QUEUE = "scj:judge:selftest:queue";

    private final ActivityService activityService = mock(ActivityService.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final ScjActivityProblemMapper activityProblemMapper = mock(ScjActivityProblemMapper.class);
    private final UserRateGuard rateGuard = mock(UserRateGuard.class);
    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ListOperations<String, String> listOps = mock(ListOperations.class);
    private final SelftestRunMapper runMapper = mock(SelftestRunMapper.class);
    private final SelftestRunCaseMapper runCaseMapper = mock(SelftestRunCaseMapper.class);
    private final LanguagePolicyService languagePolicy = mock(LanguagePolicyService.class);

    private final SelftestService selftestService = new SelftestService(
        runMapper, runCaseMapper, problemService, new JudgeRunQueue(redisTemplate), rateGuard, languagePolicy);

    private final SampleRunService service = new SampleRunService(
        activityService, problemService, activityProblemMapper, rateGuard, selftestService, languagePolicy);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjSelftestRun.class);
        TableInfoHelper.initTableInfo(assistant, ScjSelftestRunCase.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(selftestService, "selftestQueueKey", QUEUE);
        when(redisTemplate.opsForList()).thenReturn(listOps);
        when(runMapper.insert(any(ScjSelftestRun.class))).thenAnswer(inv -> {
            inv.getArgument(0, ScjSelftestRun.class).setId(RUN_DB_ID);
            return 1;
        });
    }

    @Test
    @DisplayName("空代码直接拒绝")
    void blankSourceRejected() {
        assertThrows(ServiceException.class, () -> service.start(1L, 2L, "python", "  "));
        verify(runMapper, never()).insert(any(ScjSelftestRun.class));
        verify(listOps, never()).leftPush(anyString(), anyString());
    }

    @Test
    @DisplayName("源码超过 64KB 直接拒绝")
    void oversizeSourceRejected() {
        String big = "a".repeat(64 * 1024 + 1);
        assertThrows(ServiceException.class, () -> service.start(1L, 2L, "python", big));
        verify(runMapper, never()).insert(any(ScjSelftestRun.class));
        verify(listOps, never()).leftPush(anyString(), anyString());
    }

    @Test
    @DisplayName("只下发 sampleFlag=Y 的用例，结果落自测表且不写 Redis 缓存")
    void onlySampleCasesPersistedAndEnqueued() {
        givenAttemptProblemWithCases(List.of(
            problemCase(1L, 1, "Y", "1 2\n", "3\n"),
            problemCase(2L, 2, "N", "5 6\n", "11\n"),
            problemCase(3L, 3, "Y", "9 9\n", "18\n")));

        String runId = asStudent(() -> service.start(10L, 2L, "python", "print(1)"));

        assertEquals(String.valueOf(RUN_DB_ID), runId);

        ArgumentCaptor<ScjSelftestRun> stored = ArgumentCaptor.forClass(ScjSelftestRun.class);
        verify(runMapper).insert(stored.capture());
        assertEquals("student", stored.getValue().getActorRole());
        assertEquals("sample", stored.getValue().getCaseScope());
        assertEquals(2, stored.getValue().getCaseTotal());
        assertEquals(9001L, stored.getValue().getUserId());
        assertEquals("print(1)", stored.getValue().getSourceCode());
        assertEquals("python", stored.getValue().getLanguage());

        ArgumentCaptor<ScjSelftestRunCase> rows = ArgumentCaptor.forClass(ScjSelftestRunCase.class);
        verify(runCaseMapper, times(2)).insert(rows.capture());
        assertEquals(List.of(1L, 3L), rows.getAllValues().stream().map(ScjSelftestRunCase::getCaseId).toList());
        assertEquals(List.of("Y", "Y"), rows.getAllValues().stream().map(ScjSelftestRunCase::getSampleFlag).toList());
        assertEquals(List.of(1, 3), rows.getAllValues().stream().map(ScjSelftestRunCase::getSortNo).toList());

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(listOps).leftPush(eq(QUEUE), payload.capture());
        var body = JSONUtil.parseObj(payload.getValue());
        assertEquals("selftest", body.getStr("kind"));
        assertEquals(String.valueOf(RUN_DB_ID), body.getStr("selftestRunId"));
        assertFalse(body.containsKey("sampleRunId"));
        var cases = body.getJSONArray("cases");
        assertEquals(2, cases.size());
        assertEquals(1L, cases.getJSONObject(0).getLong("id"));
        assertEquals(3L, cases.getJSONObject(1).getLong("id"));
        // 持续化之后不再有一次性缓存，任何 Redis 写值都说明旧 sink 没拆干净
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("没有公开样例时拒绝，不入库不入队")
    void noSampleCasesRejected() {
        givenAttemptProblemWithCases(List.of(problemCase(2L, 2, "N", "5 6\n", "11\n")));

        ServiceException ex;
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(9001L);
            ex = assertThrows(ServiceException.class, () -> service.start(10L, 2L, "python", "print(1)"));
        }
        assertEquals("该题暂无可运行的样例", ex.getMessage());
        verify(runMapper, never()).insert(any(ScjSelftestRun.class));
        verify(listOps, never()).leftPush(anyString(), anyString());
    }

    @Test
    @DisplayName("非法 runId 直接按过期处理，不查库")
    void malformedRunIdRejected() {
        assertThrows(ServiceException.class, () -> service.poll("../../etc/passwd"));
        verify(runMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("数字 runId 查不到记录时按过期处理")
    void missingRunRejected() {
        when(runMapper.selectById(123L)).thenReturn(null);
        ServiceException ex = assertThrows(ServiceException.class, () -> service.poll("123"));
        assertEquals("自测结果已过期，请重新运行", ex.getMessage());
    }

    @Test
    @DisplayName("不能查看他人的自测结果")
    void otherOwnerRejected() {
        when(runMapper.selectById(RUN_DB_ID)).thenReturn(run("student", "sample", 9001L, "queued", null));

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(9002L);
            ServiceException ex = assertThrows(ServiceException.class, () -> service.poll(String.valueOf(RUN_DB_ID)));
            assertEquals("无权查看该自测结果", ex.getMessage());
        }
        verify(runCaseMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("教师自测记录不能通过学生样例接口读取")
    void teacherRunNotReadableAsSample() {
        when(runMapper.selectById(RUN_DB_ID)).thenReturn(run("teacher", "all", 9001L, "finished", "AC"));

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(9001L);
            assertThrows(ServiceException.class, () -> service.poll(String.valueOf(RUN_DB_ID)));
        }
    }

    @Test
    @DisplayName("完成后按旧版字段名回读：output 取 outputExcerpt，memoryKb 保留")
    void finishedRunMappedToLegacyShape() {
        when(runMapper.selectById(RUN_DB_ID)).thenReturn(run("student", "sample", 9001L, "finished", "WA"));
        when(runCaseMapper.selectList(any())).thenReturn(List.of(
            storedCase(1L, 1, "Y", "WA", 12, 9236, "2\n"),
            storedCase(3L, 3, "Y", "AC", 9, 8100, "18\n")));

        Map<String, Object> out = asStudent(() -> service.poll(String.valueOf(RUN_DB_ID)));

        assertEquals("finished", out.get("status"));
        assertEquals("WA", out.get("verdict"));
        assertEquals("", out.get("compileOutput"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cases = (List<Map<String, Object>>) out.get("cases");
        assertEquals(2, cases.size());
        assertEquals(1L, cases.get(0).get("caseId"));
        assertEquals("WA", cases.get(0).get("verdict"));
        assertEquals(12, cases.get(0).get("timeMs"));
        assertEquals(9236, cases.get(0).get("memoryKb"));
        assertEquals("2\n", cases.get(0).get("output"));
        assertEquals("AC", cases.get(1).get("verdict"));
        assertEquals("18\n", cases.get(1).get("output"));
    }

    @Test
    @DisplayName("排队中的自测回读为 queued，用例判定仍是占位")
    void queuedRunMapped() {
        when(runMapper.selectById(RUN_DB_ID)).thenReturn(run("student", "sample", 9001L, "queued", null));
        when(runCaseMapper.selectList(any())).thenReturn(List.of(storedCase(1L, 1, "Y", "PENDING", null, null, null)));

        Map<String, Object> out = asStudent(() -> service.poll(String.valueOf(RUN_DB_ID)));

        assertEquals("queued", out.get("status"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cases = (List<Map<String, Object>>) out.get("cases");
        assertEquals("PENDING", cases.get(0).get("verdict"));
        assertEquals("", cases.get(0).get("output"));
    }

    @Test
    @DisplayName("函数题的样例自测下发拼好模板的完整源码，落库仍是学生原文")
    void functionProblemComposesSource() {
        ScjProblem function = problem();
        function.setFunctionTemplate("import sys\n\n{{code}}\n\nmain()");
        function.setFunctionLanguage("python");
        givenAttemptProblemWithCases(List.of(problemCase(1L, 1, "Y", "1 2\n", "3\n")), function);

        asStudent(() -> service.start(10L, 2L, "python", "def solve(x):\n    return x"));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(listOps).leftPush(eq(QUEUE), payload.capture());
        assertEquals("import sys\n\ndef solve(x):\n    return x\n\nmain()",
            JSONUtil.parseObj(payload.getValue()).getStr("sourceCode"));

        ArgumentCaptor<ScjSelftestRun> stored = ArgumentCaptor.forClass(ScjSelftestRun.class);
        verify(runMapper).insert(stored.capture());
        assertEquals("def solve(x):\n    return x", stored.getValue().getSourceCode());
    }

    @Test
    @DisplayName("函数题的语言与题目不符时拒绝入队，也不留孤儿记录")
    void functionProblemLanguageMismatchRejected() {
        ScjProblem function = problem();
        function.setFunctionTemplate("{{code}}");
        function.setFunctionLanguage("python");
        givenAttemptProblemWithCases(List.of(problemCase(1L, 1, "Y", "", "")), function);

        ServiceException ex;
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(9001L);
            ex = assertThrows(ServiceException.class, () -> service.start(10L, 2L, "java", "class A {}"));
        }
        assertEquals("本题为函数题，只支持 python", ex.getMessage());
        verify(runMapper, never()).insert(any(ScjSelftestRun.class));
        verify(listOps, never()).leftPush(anyString(), anyString());
    }

    private <T> T asStudent(Supplier<T> body) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(9001L);
            return body.get();
        }
    }

    private void givenAttemptProblemWithCases(List<ScjProblemCase> cases) {
        givenAttemptProblemWithCases(cases, problem());
    }

    private void givenAttemptProblemWithCases(List<ScjProblemCase> cases, ScjProblem problem) {
        when(activityService.getAttempt(10L)).thenReturn(attempt(10L, 9001L));
        when(activityService.getById(123L)).thenReturn(activity());
        when(activityProblemMapper.selectOne(any())).thenReturn(new ScjActivityProblem());
        when(problemService.getById(2L)).thenReturn(problem);
        when(problemService.listCases(2L)).thenReturn(cases);
    }

    private ScjAttempt attempt(Long id, Long userId) {
        ScjAttempt attempt = new ScjAttempt();
        attempt.setId(id);
        attempt.setUserId(userId);
        attempt.setActivityId(123L);
        attempt.setStatus("in_progress");
        attempt.setDeadlineAt(new Date(System.currentTimeMillis() + 3_600_000L));
        return attempt;
    }

    private ScjActivity activity() {
        ScjActivity activity = new ScjActivity();
        activity.setId(123L);
        activity.setStatus("published");
        activity.setEndAt(new Date(System.currentTimeMillis() + 3_600_000L));
        return activity;
    }

    private ScjProblem problem() {
        ScjProblem problem = new ScjProblem();
        problem.setId(2L);
        problem.setLanguages("python,cpp");
        problem.setTimeLimitMs(1000);
        problem.setMemoryLimitMb(256);
        return problem;
    }

    private ScjProblemCase problemCase(Long id, int sortNo, String sampleFlag, String input, String expected) {
        ScjProblemCase item = new ScjProblemCase();
        item.setId(id);
        item.setSortNo(sortNo);
        item.setSampleFlag(sampleFlag);
        item.setInputData(input);
        item.setExpectedOutput(expected);
        return item;
    }

    private ScjSelftestRun run(String actorRole, String caseScope, Long userId, String status, String verdict) {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setId(RUN_DB_ID);
        run.setProblemId(2L);
        run.setUserId(userId);
        run.setActorRole(actorRole);
        run.setCaseScope(caseScope);
        run.setLanguage("python");
        run.setStatus(status);
        run.setVerdict(verdict);
        return run;
    }

    private ScjSelftestRunCase storedCase(Long caseId, int sortNo, String sampleFlag, String verdict,
                                          Integer timeMs, Integer memoryKb, String output) {
        ScjSelftestRunCase row = new ScjSelftestRunCase();
        row.setRunId(RUN_DB_ID);
        row.setCaseId(caseId);
        row.setSortNo(sortNo);
        row.setSampleFlag(sampleFlag);
        row.setVerdict(verdict);
        row.setTimeMs(timeMs);
        row.setMemoryKb(memoryKb);
        row.setOutputExcerpt(output);
        return row;
    }
}
