package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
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
import org.dromara.scj.selftest.domain.vo.SelftestRunVo;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("教师出题自测：入队快照、状态机、学生侧裁剪")
public class SelftestFlowTest {

    private final SelftestRunMapper runMapper = mock(SelftestRunMapper.class);
    private final SelftestRunCaseMapper caseMapper = mock(SelftestRunCaseMapper.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final JudgeRunQueue queue = mock(JudgeRunQueue.class);
    private final UserRateGuard rateGuard = mock(UserRateGuard.class);
    private final LanguagePolicyService languagePolicy = mock(LanguagePolicyService.class);

    private final SelftestService service = new SelftestService(
        runMapper, caseMapper, problemService, queue, rateGuard, languagePolicy);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjSelftestRun.class);
        TableInfoHelper.initTableInfo(assistant, ScjSelftestRunCase.class);
    }

    /** 两个 @Value 字段在单测里没有 Spring 注入，手工补齐，免得把配置缺失误读成逻辑失败。 */
    @org.junit.jupiter.api.BeforeEach
    void injectConfig() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "callbackToken", "tok");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "selftestQueueKey", "scj:judge:selftest:queue");
    }

    private ScjProblem programming(String languages, String status) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setOwnerId(1L);
        p.setType("programming");
        p.setStatus(status);
        p.setLanguages(languages);
        p.setTimeLimitMs(1000);
        p.setMemoryLimitMb(256);
        return p;
    }

    private ScjProblemCase testCase(long id, int sortNo, String sampleFlag) {
        ScjProblemCase c = new ScjProblemCase();
        c.setId(id);
        c.setProblemId(7L);
        c.setSortNo(sortNo);
        c.setSampleFlag(sampleFlag);
        c.setInputData("1 2");
        c.setExpectedOutput("3");
        c.setScore(new BigDecimal("50"));
        return c;
    }

    /** 教师身份 + 题目与两个用例（一样一隐）。 */
    private void givenProblemWithSampleAndHidden() {
        when(problemService.getById(7L)).thenReturn(programming("python,java", "published"));
        when(problemService.listCases(7L)).thenReturn(List.of(testCase(21L, 1, "Y"), testCase(22L, 2, "N")));
        when(problemService.findSolutionCode(7L, "python")).thenReturn("print(1+2)");
        when(runMapper.insert(any(ScjSelftestRun.class))).thenAnswer(inv -> {
            inv.getArgument(0, ScjSelftestRun.class).setId(500L);
            return 1;
        });
    }

    private void asTeacher(Runnable body) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            body.run();
        }
    }

    private Map<String, Object> callbackBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", "selftest");
        body.put("selftestRunId", "500");
        body.put("verdict", "WA");
        body.put("compileOutput", "");
        body.put("cases", List.of(
            Map.of("caseId", 21L, "verdict", "AC", "timeMs", 12, "memoryKb", 0, "output", "3\n"),
            Map.of("caseId", 22L, "verdict", "WA", "timeMs", 15, "memoryKb", 0, "output", "4\n")));
        return body;
    }

    @Test
    @DisplayName("教师自测跑全部用例，按 selftest 队列与 kind 入队")
    public void teacherRunsAllCasesThroughSelftestQueue() {
        givenProblemWithSampleAndHidden();
        asTeacher(() -> service.startByTeacher(7L, "python", null));

        ArgumentCaptor<JudgeRunQueue.Run> sent = ArgumentCaptor.forClass(JudgeRunQueue.Run.class);
        verify(queue).push(sent.capture());
        JudgeRunQueue.Run run = sent.getValue();
        assertEquals("selftest", run.kind());
        assertEquals("selftestRunId", run.runIdField());
        assertEquals("500", run.runId());
        assertEquals(2, run.cases().size(), "教师侧必须包含隐藏用例");
        assertTrue(run.queueKey().contains("selftest"), run.queueKey());

        // actorRole/caseScope 写错不会让自测本身失败，只会让徽章查询静默查不到这次运行
        ArgumentCaptor<ScjSelftestRun> stored = ArgumentCaptor.forClass(ScjSelftestRun.class);
        verify(runMapper).insert(stored.capture());
        assertEquals("teacher", stored.getValue().getActorRole());
        assertEquals("all", stored.getValue().getCaseScope());
        assertEquals(2, stored.getValue().getCaseTotal());
    }

    @Test
    @DisplayName("限流走独立额度，不占提交与样例的次数")
    public void usesOwnRateScope() {
        givenProblemWithSampleAndHidden();
        asTeacher(() -> service.startByTeacher(7L, "python", null));
        verify(rateGuard).require("selftest-teacher", 10, 60);
        verify(rateGuard, never()).require(org.mockito.ArgumentMatchers.eq("submit"),
            org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("快照在用例落地：入队时就把 sort_no 与 sample_flag 写进结果行")
    public void snapshotsCaseFieldsAtEnqueue() {
        givenProblemWithSampleAndHidden();
        asTeacher(() -> service.startByTeacher(7L, "python", null));

        ArgumentCaptor<ScjSelftestRunCase> rows = ArgumentCaptor.forClass(ScjSelftestRunCase.class);
        verify(caseMapper, times(2)).insert(rows.capture());
        assertEquals(List.of(1, 2), rows.getAllValues().stream().map(ScjSelftestRunCase::getSortNo).toList());
        assertEquals(List.of("Y", "N"), rows.getAllValues().stream().map(ScjSelftestRunCase::getSampleFlag).toList());
        assertEquals(List.of(21L, 22L), rows.getAllValues().stream().map(ScjSelftestRunCase::getCaseId).toList());
    }

    @Test
    @DisplayName("没传源码时取该语言参考解；没有参考解就用指定文案拒绝")
    public void fallsBackToStoredSolution() {
        givenProblemWithSampleAndHidden();
        when(problemService.findSolutionCode(7L, "java")).thenReturn(null);

        asTeacher(() -> {
            service.startByTeacher(7L, "python", null);
            ArgumentCaptor<JudgeRunQueue.Run> sent = ArgumentCaptor.forClass(JudgeRunQueue.Run.class);
            verify(queue).push(sent.capture());
            assertEquals("print(1+2)", sent.getValue().sourceCode());

            // 同线程只能注册一次静态 mock，两种语言在一个块里连续验
            ServiceException ex = assertThrows(ServiceException.class, () -> service.startByTeacher(7L, "java", null));
            assertEquals("请先保存该语言的参考解", ex.getMessage());
        });
    }

    @Test
    @DisplayName("题目没有用例时拒绝，且不入库不入队")
    public void rejectsWhenNoCases() {
        when(problemService.getById(7L)).thenReturn(programming("python", "published"));
        when(problemService.listCases(7L)).thenReturn(List.of());

        asTeacher(() -> {
            ServiceException ex = assertThrows(ServiceException.class, () -> service.startByTeacher(7L, "python", "x"));
            assertEquals("题目没有测试用例，暂不能自测", ex.getMessage());
            verify(runMapper, never()).insert(any(ScjSelftestRun.class));
            verify(queue, never()).push(any());
        });
    }

    @Test
    @DisplayName("语言不受题目支持时按上限拒绝")
    public void unsupportedLanguageRejected() {
        when(problemService.getById(7L)).thenReturn(programming("python", "published"));
        org.mockito.Mockito.doThrow(new ServiceException("该题不支持 c 语言"))
            .when(languagePolicy).requireSupported(any(), org.mockito.ArgumentMatchers.eq("c"));

        asTeacher(() -> assertThrows(ServiceException.class, () -> service.startByTeacher(7L, "c", "x")));
        verify(queue, never()).push(any());
    }

    @Test
    @DisplayName("回调按 queued→running→finished 走，重复回调不产生第二批")
    public void callbackClaimsOnceAndWritesRows() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "callbackToken", "tok");
        when(runMapper.update(any(), any())).thenReturn(1, 1, 0, 0);
        when(caseMapper.update(any(), any())).thenReturn(1);

        service.writeResult("tok", callbackBody());
        int afterFirst = caseUpdateCount();
        service.writeResult("tok", callbackBody());

        assertEquals(2, afterFirst, "一次回调应写两个用例结果");
        assertEquals(2, caseUpdateCount(), "第二次回调认领失败，不得再写任何用例行");
        // 认领(queued→running) + 收尾(running→finished) + 第二次认领失败
        verify(runMapper, times(3)).update(any(), any());
    }

    private int caseUpdateCount() {
        ArgumentCaptor<ScjSelftestRunCase> captor = ArgumentCaptor.forClass(ScjSelftestRunCase.class);
        verify(caseMapper, org.mockito.Mockito.atLeastOnce()).update(captor.capture(), any());
        return captor.getAllValues().size();
    }

    @Test
    @DisplayName("令牌不对直接拒，不落任何结果")
    public void badTokenRejected() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "callbackToken", "tok");
        when(runMapper.update(any(), any())).thenReturn(1);
        assertThrows(ServiceException.class, () -> service.writeResult("wrong", callbackBody()));
        verify(caseMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("学生读自己的自测：隐藏点被裁掉、序号重排、不暴露 sample_flag")
    public void studentViewIsTrimmed() {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setId(500L);
        run.setUserId(2L);
        run.setActorRole("student");
        run.setCaseScope("sample");
        run.setStatus("finished");
        run.setVerdict("AC");
        when(runMapper.selectById(500L)).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(
            resultRow(1, "Y", "AC"), resultRow(2, "Y", "WA")));

        SelftestRunVo vo;
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(2L);
            vo = service.detailForViewer(500L);
        }

        assertEquals(2, vo.getCases().size());
        assertEquals(List.of(1, 2), vo.getCases().stream().map(c -> c.getSortNo()).toList());
        assertTrue(vo.getCases().stream().allMatch(c -> c.getSampleFlag() == null),
            "学生侧不应看到 sample_flag 标记");
    }

    @Test
    @DisplayName("学生读别人的自测记录被拒")
    public void otherUsersRunIsRejected() {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setId(500L);
        run.setUserId(3L);
        run.setActorRole("student");
        run.setStatus("finished");
        when(runMapper.selectById(500L)).thenReturn(run);

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(2L);
            ServiceException ex = assertThrows(ServiceException.class, () -> service.detailForViewer(500L));
            assertTrue(ex.getMessage().contains("无权"), ex.getMessage());
        }
    }

    @Test
    @DisplayName("教师侧保留隐藏用例与真实序号，绝不走裁剪分支")
    public void teacherViewKeepsHiddenCases() {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setId(500L);
        run.setUserId(1L);
        run.setActorRole("teacher");
        run.setCaseScope("all");
        run.setStatus("finished");
        run.setVerdict("WA");
        when(runMapper.selectById(500L)).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(
            resultRow(1, "Y", "AC"), resultRow(2, "N", "WA")));

        SelftestRunVo vo;
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            vo = service.detailForViewer(500L);
        }

        assertEquals(2, vo.getCases().size(), "教师必须看到隐藏用例");
        assertEquals(List.of("Y", "N"), vo.getCases().stream().map(c -> c.getSampleFlag()).toList(),
            "教师侧的 sample_flag 不能被抹掉，否则分不清哪个点是隐藏的");
        assertEquals(List.of(1, 2), vo.getCases().stream().map(c -> c.getSortNo()).toList());
    }

    private ScjSelftestRunCase resultRow(int sortNo, String sampleFlag, String verdict) {
        ScjSelftestRunCase row = new ScjSelftestRunCase();
        row.setRunId(500L);
        row.setCaseId(21L + sortNo);
        row.setSortNo(sortNo);
        row.setSampleFlag(sampleFlag);
        row.setVerdict(verdict);
        row.setTimeMs(10);
        return row;
    }
}
