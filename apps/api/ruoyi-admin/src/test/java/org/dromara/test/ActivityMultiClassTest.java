package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ActivitySaveBo;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityClass;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.mapper.ScjActivityClassMapper;
import org.dromara.scj.activity.mapper.ScjActivityMapper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.proctor.service.ExamClientGate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("多班发布：归属以 scj_activity_class 为准，主班仅作兼容列")
public class ActivityMultiClassTest {

    private static final long ACTIVITY_ID = 70L;
    private static final long PRIMARY_CLASS = 4L;
    private static final long SECOND_CLASS = 5L;
    private static final long COURSE_ID = 3L;

    private final ScjActivityMapper activityMapper = mock(ScjActivityMapper.class);
    private final ScjActivityClassMapper activityClassMapper = mock(ScjActivityClassMapper.class);
    private final CourseService courseService = mock(CourseService.class);
    private final ActivityService service = new ActivityService(
        activityMapper, activityClassMapper, mock(ScjActivityProblemMapper.class), mock(ScjAttemptMapper.class),
        courseService, mock(ProblemService.class), mock(GradeService.class), mock(ScjExamSessionMapper.class),
        mock(ScjExamSeatMapper.class), mock(ScjExamIncidentMapper.class), mock(ExamClientGate.class),
        mock(LanguagePolicyService.class));

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjActivity.class);
        TableInfoHelper.initTableInfo(assistant, ScjActivityClass.class);
        TableInfoHelper.initTableInfo(assistant, ScjActivityProblem.class);
    }

    @BeforeEach
    void stubPrimaryClass() {
        ScjActivity stored = new ScjActivity();
        stored.setId(ACTIVITY_ID);
        stored.setClassId(PRIMARY_CLASS);
        stored.setCourseId(COURSE_ID);
        stored.setStatus("published");
        when(activityMapper.selectById(ACTIVITY_ID)).thenReturn(stored);

        when(courseService.getClass(PRIMARY_CLASS)).thenReturn(clazz(PRIMARY_CLASS));
        when(courseService.getClass(SECOND_CLASS)).thenReturn(clazz(SECOND_CLASS));
    }

    private ScjClazz clazz(long id) {
        ScjClazz clazz = new ScjClazz();
        clazz.setId(id);
        clazz.setCourseId(COURSE_ID);
        return clazz;
    }

    private ScjActivityClass link(long activityId, long classId) {
        ScjActivityClass link = new ScjActivityClass();
        link.setActivityId(activityId);
        link.setClassId(classId);
        return link;
    }

    @Test
    @DisplayName("归属班级来自关联表，而不是主班列")
    public void classIdsComeFromJoinTable() {
        when(activityClassMapper.selectList(any())).thenReturn(List.of(
            link(ACTIVITY_ID, PRIMARY_CLASS), link(ACTIVITY_ID, SECOND_CLASS)));

        assertEquals(List.of(PRIMARY_CLASS, SECOND_CLASS), service.classIdsOf(ACTIVITY_ID));
    }

    @Test
    @DisplayName("关联表为空时退回主班，调用方永不拿到空集")
    public void fallsBackToPrimaryClass() {
        when(activityClassMapper.selectList(any())).thenReturn(List.of());

        assertEquals(List.of(PRIMARY_CLASS), service.classIdsOf(ACTIVITY_ID));
    }

    @Test
    @DisplayName("第二个班的学生也算活动成员")
    public void memberOfSecondaryClassIsMember() {
        when(activityClassMapper.selectList(any())).thenReturn(List.of(
            link(ACTIVITY_ID, PRIMARY_CLASS), link(ACTIVITY_ID, SECOND_CLASS)));
        when(courseService.isMember(PRIMARY_CLASS, 22L)).thenReturn(false);
        when(courseService.isMember(SECOND_CLASS, 22L)).thenReturn(true);

        assertEquals(true, service.isActivityMember(service.getById(ACTIVITY_ID), 22L));
    }

    @Test
    @DisplayName("第二个班的任课教师可管理活动")
    public void teacherOfSecondaryClassCanManage() {
        when(activityClassMapper.selectList(any())).thenReturn(List.of(
            link(ACTIVITY_ID, PRIMARY_CLASS), link(ACTIVITY_ID, SECOND_CLASS)));
        when(courseService.isClassTeacher(PRIMARY_CLASS, 33L)).thenReturn(false);
        when(courseService.isClassTeacher(SECOND_CLASS, 33L)).thenReturn(true);

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(33L);
            assertDoesNotThrow(() -> service.requireTeacher(service.getById(ACTIVITY_ID)));
            assertDoesNotThrow(() -> service.requireVisible(service.getById(ACTIVITY_ID)));
        }
    }

    @Test
    @DisplayName("第二个班的学生可查看已发布活动；草稿仍不可见")
    public void studentOfSecondaryClassSeesPublishedOnly() {
        when(activityClassMapper.selectList(any())).thenReturn(List.of(
            link(ACTIVITY_ID, PRIMARY_CLASS), link(ACTIVITY_ID, SECOND_CLASS)));
        when(courseService.isClassTeacher(any(), eq(44L))).thenReturn(false);
        when(courseService.isMember(PRIMARY_CLASS, 44L)).thenReturn(false);
        when(courseService.isMember(SECOND_CLASS, 44L)).thenReturn(true);

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(44L);
            assertDoesNotThrow(() -> service.requireVisible(service.getById(ACTIVITY_ID)));

            ScjActivity draft = new ScjActivity();
            draft.setId(ACTIVITY_ID);
            draft.setClassId(PRIMARY_CLASS);
            draft.setStatus("draft");
            when(activityMapper.selectById(ACTIVITY_ID)).thenReturn(draft);
            assertThrows(ServiceException.class, () -> service.requireVisible(service.getById(ACTIVITY_ID)));
        }
    }

    @Test
    @DisplayName("多班创建：主班取第一个班，关联表逐个落行")
    public void createWritesEveryClassLink() {
        doAnswer(invocation -> {
            ScjActivity inserted = invocation.getArgument(0);
            inserted.setId(88L);
            return 1;
        }).when(activityMapper).insert(any(ScjActivity.class));

        ActivitySaveBo bo = new ActivitySaveBo();
        bo.setClassIds(List.of(SECOND_CLASS, PRIMARY_CLASS));
        bo.setTitle("多班作业");
        bo.setStartAt(new Date(System.currentTimeMillis() - 60_000));
        bo.setEndAt(new Date(System.currentTimeMillis() + 3_600_000));

        Long id = service.create(bo);

        assertEquals(88L, id);
        ArgumentCaptor<ScjActivity> saved = ArgumentCaptor.forClass(ScjActivity.class);
        verify(activityMapper).insert(saved.capture());
        assertEquals(SECOND_CLASS, saved.getValue().getClassId());
        assertEquals(COURSE_ID, saved.getValue().getCourseId());

        ArgumentCaptor<ScjActivityClass> links = ArgumentCaptor.forClass(ScjActivityClass.class);
        verify(activityClassMapper, times(2)).insert(links.capture());
        assertEquals(List.of(SECOND_CLASS, PRIMARY_CLASS),
            links.getAllValues().stream().map(ScjActivityClass::getClassId).toList());
        assertEquals(88L, links.getAllValues().get(0).getActivityId());
    }

    @Test
    @DisplayName("为别人的课程建活动时，逐班校验都会拒绝")
    public void createRejectsForeignClass() {
        org.mockito.Mockito.doThrow(new ServiceException("无权操作该课程"))
            .when(courseService).checkOwner(any());

        ActivitySaveBo bo = new ActivitySaveBo();
        bo.setClassIds(List.of(PRIMARY_CLASS));
        bo.setTitle("越权建单");
        bo.setStartAt(new Date(System.currentTimeMillis() - 60_000));
        bo.setEndAt(new Date(System.currentTimeMillis() + 3_600_000));

        ServiceException ex = assertThrows(ServiceException.class, () -> service.create(bo));
        assertEquals("无权操作该课程", ex.getMessage());
    }

    @Test
    @DisplayName("删除草稿活动时一并清掉班级关联")
    public void deleteCleansClassLinks() {
        ScjActivity draft = new ScjActivity();
        draft.setId(ACTIVITY_ID);
        draft.setClassId(PRIMARY_CLASS);
        draft.setStatus("draft");
        when(activityMapper.selectById(ACTIVITY_ID)).thenReturn(draft);

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(true);
            service.delete(ACTIVITY_ID);
        }

        verify(activityMapper).deleteById(ACTIVITY_ID);
        verify(activityClassMapper).delete(any());
    }
}
