package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.mapper.ScjActivityMapper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.proctor.service.ExamClientGate;
import org.dromara.scj.course.service.CourseService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("发布题目集：语言无交集当场拒绝，并发布即固化")
public class ActivityPublishLanguageTest {

    private final ScjActivityMapper activityMapper = mock(ScjActivityMapper.class);
    private final ScjActivityProblemMapper activityProblemMapper = mock(ScjActivityProblemMapper.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final LanguagePolicyService languagePolicy = mock(LanguagePolicyService.class);

    private final ActivityService service = new ActivityService(
        activityMapper, mock(org.dromara.scj.activity.mapper.ScjActivityClassMapper.class),
        activityProblemMapper, mock(ScjAttemptMapper.class), mock(CourseService.class),
        problemService, mock(GradeService.class), mock(ScjExamSessionMapper.class), mock(ScjExamSeatMapper.class),
        mock(ScjExamIncidentMapper.class), mock(ExamClientGate.class), languagePolicy);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjActivity.class);
        TableInfoHelper.initTableInfo(assistant, ScjActivityProblem.class);
    }

    @BeforeEach
    void stubActivity() {
        ScjActivity activity = new ScjActivity();
        activity.setId(9L);
        activity.setClassId(4L);
        activity.setCourseId(3L);
        activity.setStatus("draft");
        activity.setLanguages(null);
        when(activityMapper.selectById(9L)).thenReturn(activity);
    }

    private ScjActivityProblem item(long problemId) {
        ScjActivityProblem item = new ScjActivityProblem();
        item.setActivityId(9L);
        item.setProblemId(problemId);
        item.setScore(BigDecimal.TEN);
        item.setSortNo(1);
        return item;
    }

    private ScjProblem problem(String type, String status, String title, String languages) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setType(type);
        p.setStatus(status);
        p.setTitle(title);
        p.setLanguages(languages);
        return p;
    }

    /** requireTeacher 与 problemService.getById 都走登录态，这里以超管身份跑，只验语言逻辑。 */
    private void publish() {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(true);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            service.publish(9L);
        }
    }

    @Test
    @DisplayName("编程题有效集为空时拒绝发布，消息点名题目且不落库")
    public void rejectsWhenNoIntersection() {
        when(activityProblemMapper.selectList(any())).thenReturn(List.of(item(7L)));
        when(problemService.getById(7L)).thenReturn(problem("programming", "published", "只支持 Java 的题", "java"));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of());

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(true);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            ServiceException ex = assertThrows(ServiceException.class, () -> service.publish(9L));
            assertTrue(ex.getMessage().contains("只支持 Java 的题"), ex.getMessage());
            verify(activityMapper, never()).updateById(any(ScjActivity.class));
        }
    }

    @Test
    @DisplayName("发布成功后把解析出的语言要求固化写进活动列")
    public void freezesLanguageOnPublish() {
        when(activityProblemMapper.selectList(any())).thenReturn(List.of(item(7L)));
        when(problemService.getById(7L)).thenReturn(problem("programming", "published", "题", "c,java"));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of("c"));

        publish();

        ArgumentCaptor<ScjActivity> saved = ArgumentCaptor.forClass(ScjActivity.class);
        verify(activityMapper).updateById(saved.capture());
        assertEquals("c", saved.getValue().getLanguages());
        assertEquals("published", saved.getValue().getStatus());
    }

    @Test
    @DisplayName("全是客观题时不做语言交集检查，也不写语言列")
    public void objectiveOnlyDoesNotFreezeAnything() {
        when(activityProblemMapper.selectList(any())).thenReturn(List.of(item(7L)));
        when(problemService.getById(7L)).thenReturn(problem("single", "published", "选择题", null));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of("python"));

        publish();

        ArgumentCaptor<ScjActivity> saved = ArgumentCaptor.forClass(ScjActivity.class);
        verify(activityMapper).updateById(saved.capture());
        assertNull(saved.getValue().getLanguages());
        verify(languagePolicy, never()).allowedFor(any(), any());
    }

    @Test
    @DisplayName("多题时取第一道编程题的有效集，并逐题检查交集")
    public void checksEveryProgrammingProblem() {
        when(activityProblemMapper.selectList(any())).thenReturn(List.of(item(7L), item(8L)));
        when(problemService.getById(7L)).thenReturn(problem("programming", "published", "第一题", "c,java"));
        when(problemService.getById(8L)).thenReturn(problem("programming", "published", "第二题", "java"));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of("java"));

        publish();

        ArgumentCaptor<ScjActivity> saved = ArgumentCaptor.forClass(ScjActivity.class);
        verify(activityMapper).updateById(saved.capture());
        assertEquals("java", saved.getValue().getLanguages());
        verify(languagePolicy, org.mockito.Mockito.times(2)).allowedFor(any(), any());
    }
}
