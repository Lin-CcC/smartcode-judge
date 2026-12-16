package org.dromara.test;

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
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.mapper.SelftestRunCaseMapper;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.dromara.scj.selftest.service.SelftestService;
import org.dromara.scj.submission.mapper.ScjSubmissionCaseMapper;
import org.dromara.scj.submission.mapper.ScjSubmissionMapper;
import org.dromara.scj.submission.service.SampleRunService;
import org.dromara.scj.submission.service.SubmissionService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生侧两个入口（提交评测、运行样例）必须经语言权威服务判语言。
 *
 * <p>盯的是三层模型最容易烂掉的地方：入口自己再算一遍 split(",")，
 * 于是"课程要求 C"在活动层生效、在另一个入口不生效。
 */
@Tag("dev")
@DisplayName("语言判据只在权威服务一处：提交与运行样例都不得自算")
public class LanguageGateAtEnforcementPointsTest {

    private final ActivityService activityService = mock(ActivityService.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final ScjActivityProblemMapper activityProblemMapper = mock(ScjActivityProblemMapper.class);
    private final ScjSubmissionMapper submissionMapper = mock(ScjSubmissionMapper.class);
    private final UserRateGuard rateGuard = mock(UserRateGuard.class);
    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final LanguagePolicyService languagePolicy = mock(LanguagePolicyService.class);

    private final SubmissionService submissionService = new SubmissionService(
        submissionMapper, mock(ScjSubmissionCaseMapper.class), activityService, problemService,
        activityProblemMapper, mock(ScjProblemMapper.class), mock(GradeService.class),
        mock(org.dromara.scj.submission.service.JudgeResultWriter.class), rateGuard, redisTemplate, languagePolicy);

    private final SelftestService selftestService = new SelftestService(
        mock(SelftestRunMapper.class), mock(SelftestRunCaseMapper.class), problemService,
        mock(JudgeRunQueue.class), rateGuard, languagePolicy);

    private final SampleRunService sampleRunService = new SampleRunService(
        activityService, problemService, activityProblemMapper, rateGuard, selftestService, languagePolicy);

    @SuppressWarnings("unchecked")
    @org.junit.jupiter.api.BeforeEach
    void stubRedis() {
        // 语言判定之后的步骤会碰 Redis；不补桩的话测试会死在下游，
        // 看起来像"委托没发生"，实际是断言面不干净。
        when(redisTemplate.opsForValue()).thenReturn(mock(org.springframework.data.redis.core.ValueOperations.class));
        when(redisTemplate.opsForList()).thenReturn(mock(org.springframework.data.redis.core.ListOperations.class));
    }

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjActivityProblem.class);
        TableInfoHelper.initTableInfo(assistant, ScjAttempt.class);
    }

    private static final long ATTEMPT_ID = 11L;
    private static final long PROBLEM_ID = 7L;

    private void givenOpenActivityAndProblem() {
        ScjAttempt attempt = new ScjAttempt();
        attempt.setId(ATTEMPT_ID);
        attempt.setUserId(1L);
        attempt.setActivityId(9L);
        attempt.setStatus("in_progress");
        when(activityService.getAttempt(ATTEMPT_ID)).thenReturn(attempt);

        ScjActivity activity = new ScjActivity();
        activity.setId(9L);
        activity.setClassId(4L);
        activity.setCourseId(3L);
        activity.setStatus("published");
        activity.setEndAt(new Date(System.currentTimeMillis() + 3_600_000L));
        when(activityService.getById(9L)).thenReturn(activity);

        ScjActivityProblem item = new ScjActivityProblem();
        item.setActivityId(9L);
        item.setProblemId(PROBLEM_ID);
        item.setScore(new BigDecimal("100"));
        when(activityProblemMapper.selectOne(any())).thenReturn(item);

        ScjProblem problem = new ScjProblem();
        problem.setId(PROBLEM_ID);
        problem.setType("programming");
        problem.setStatus("published");
        problem.setLanguages("python,java");
        problem.setTimeLimitMs(1000);
        problem.setMemoryLimitMb(256);
        when(problemService.getById(PROBLEM_ID)).thenReturn(problem);

        ScjProblemCase sample = new ScjProblemCase();
        sample.setId(21L);
        sample.setProblemId(PROBLEM_ID);
        sample.setSortNo(1);
        sample.setSampleFlag("Y");
        sample.setExpectedOutput("3");
        sample.setScore(new BigDecimal("100"));
        when(problemService.listCases(PROBLEM_ID)).thenReturn(List.of(sample));
    }

    private void asStudent(Runnable body) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            body.run();
        }
    }

    @Test
    @DisplayName("提交路径把语言判定交给权威服务，并带上活动与题目")
    public void submitDelegatesToAuthority() {
        givenOpenActivityAndProblem();
        asStudent(() -> submissionService.create(ATTEMPT_ID, PROBLEM_ID, "java", "print(1+2)"));
        verify(languagePolicy).requireAllowed(any(ScjActivity.class), any(ScjProblem.class), eq("java"));
    }

    @Test
    @DisplayName("权威服务拒绝时不留下任何提交记录")
    public void rejectedSubmissionLeavesNoRow() {
        givenOpenActivityAndProblem();
        doThrow(new ServiceException("本题目集要求 c，当前使用 java"))
            .when(languagePolicy).requireAllowed(any(), any(), any());

        asStudent(() -> {
            ServiceException ex = assertThrows(ServiceException.class,
                () -> submissionService.create(ATTEMPT_ID, PROBLEM_ID, "java", "print(1+2)"));
            assertTrue(ex.getMessage().contains("要求 c"), ex.getMessage());
            verify(submissionMapper, never()).insert(any(org.dromara.scj.submission.domain.ScjSubmission.class));
        });
    }

    @Test
    @DisplayName("运行样例路径同样走权威服务")
    public void sampleRunDelegatesToAuthority() {
        givenOpenActivityAndProblem();
        asStudent(() -> sampleRunService.start(ATTEMPT_ID, PROBLEM_ID, "java", "print(1+2)"));
        verify(languagePolicy).requireAllowed(any(ScjActivity.class), any(ScjProblem.class), eq("java"));
    }
}
