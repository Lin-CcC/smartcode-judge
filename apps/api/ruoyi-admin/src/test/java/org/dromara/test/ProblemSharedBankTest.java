package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.domain.model.LoginUser;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.mapper.ScjProblemCaseMapper;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.mapper.ScjProblemSolutionMapper;
import org.dromara.scj.problem.service.ProblemService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("跨教师题库：已发布题目共享引用，答案对非出题人脱敏")
public class ProblemSharedBankTest {

    private final ScjProblemMapper problemMapper = mock(ScjProblemMapper.class);
    private final org.dromara.scj.course.mapper.ScjCourseMapper courseMapper =
        mock(org.dromara.scj.course.mapper.ScjCourseMapper.class);
    private final ScjActivityProblemMapper activityProblemMapper = mock(ScjActivityProblemMapper.class);
    private final ProblemService service = new ProblemService(
        problemMapper, mock(ScjProblemCaseMapper.class), mock(CourseService.class), courseMapper,
        activityProblemMapper, mock(ScjProblemSolutionMapper.class));

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjProblem.class);
    }

    private ScjProblem problem(long id, long ownerId, Long courseId, String answer) {
        ScjProblem p = new ScjProblem();
        p.setId(id);
        p.setOwnerId(ownerId);
        p.setCourseId(courseId);
        p.setTitle("题" + id);
        p.setStatus("published");
        p.setAnswerJson(answer);
        return p;
    }

    @Test
    @DisplayName("他人的标准答案在列表里被抹掉，自己与被授课程题的答案保留")
    public void masksForeignAnswers() {
        List<ScjProblem> rows = List.of(
            problem(1, 10, 5L, "{\"blanks\":[\"mine\"]}"),
            problem(2, 11, null, "{\"blanks\":[\"foreign\"]}"),
            problem(3, 12, 9L, "{\"blanks\":[\"my-course\"]}"));
        Page<ScjProblem> page = new Page<>(1, 10);
        page.setRecords(rows);
        page.setTotal(rows.size());
        when(problemMapper.selectPage(any(), any())).thenReturn(page);

        ScjCourse mine = new ScjCourse();
        mine.setId(5L);
        mine.setTeacherId(10L);
        ScjCourse theirs = new ScjCourse();
        theirs.setId(9L);
        theirs.setTeacherId(10L);
        when(courseMapper.selectBatchIds(any())).thenReturn(List.of(mine, theirs));

        LoginUser me = new LoginUser();
        me.setUserId(10L);
        me.setRolePermission(Set.of("scj_teacher"));
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(10L);
            login.when(LoginHelper::getLoginUser).thenReturn(me);
            service.list(new ScjProblem(), mock(PageQuery.class));
        }

        assertEquals("{\"blanks\":[\"mine\"]}", rows.get(0).getAnswerJson());
        assertNull(rows.get(1).getAnswerJson());
        assertEquals("{\"blanks\":[\"my-course\"]}", rows.get(2).getAnswerJson());
    }

    @Test
    @DisplayName("学生账号不参与共享池，列表仍只按出题人过滤（这里验证不脱敏路径不会误清己方数据）")
    public void studentOwnRowsStayIntact() {
        List<ScjProblem> rows = List.of(problem(4, 20, null, "{\"blanks\":[\"own\"]}"));
        Page<ScjProblem> page = new Page<>(1, 10);
        page.setRecords(rows);
        when(problemMapper.selectPage(any(), any())).thenReturn(page);

        LoginUser student = new LoginUser();
        student.setUserId(20L);
        student.setRolePermission(Set.of("scj_student"));
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(20L);
            login.when(LoginHelper::getLoginUser).thenReturn(student);
            service.list(new ScjProblem(), mock(PageQuery.class));
        }

        assertEquals("{\"blanks\":[\"own\"]}", rows.get(0).getAnswerJson());
    }

    @Test
    @DisplayName("学生不能凭 id 读未分配给自己活动的已发布题")
    public void studentCannotReadPublishedProblemOutsideOwnActivity() {
        ScjProblem foreign = problem(5, 11, null, null);
        when(problemMapper.selectById(5L)).thenReturn(foreign);
        when(activityProblemMapper.countStudentVisible(5L, 20L)).thenReturn(0L);

        LoginUser student = loginUser(20L, "scj_student");
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            stubLogin(login, student);
            ServiceException ex = assertThrows(ServiceException.class, () -> service.getById(5L));
            assertEquals("无权查看该题目", ex.getMessage());
        }
    }

    @Test
    @DisplayName("学生能读自己活动引用的已发布题")
    public void studentReadsPublishedProblemOfOwnActivity() {
        ScjProblem assigned = problem(6, 11, null, "{\"blanks\":[\"x\"]}");
        when(problemMapper.selectById(6L)).thenReturn(assigned);
        when(activityProblemMapper.countStudentVisible(6L, 20L)).thenReturn(1L);

        LoginUser student = loginUser(20L, "scj_student");
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            stubLogin(login, student);
            assertSame(assigned, service.getById(6L));
        }
    }

    @Test
    @DisplayName("教师读他人已发布题仍走共享题库，不按学生活动口径裁剪")
    public void teacherReadsForeignPublishedProblemWithoutMembership() {
        ScjProblem foreign = problem(7, 11, null, "{\"blanks\":[\"x\"]}");
        when(problemMapper.selectById(7L)).thenReturn(foreign);

        LoginUser teacher = loginUser(10L, "scj_teacher");
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            stubLogin(login, teacher);
            assertSame(foreign, service.getById(7L));
        }
        verify(activityProblemMapper, never()).countStudentVisible(anyLong(), anyLong());
    }

    @Test
    @DisplayName("学生读草稿题仍被拒，且不触发活动口径查询")
    public void studentCannotReadDraftProblem() {
        ScjProblem draft = problem(8, 11, null, null);
        draft.setStatus("draft");
        when(problemMapper.selectById(8L)).thenReturn(draft);

        LoginUser student = loginUser(20L, "scj_student");
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            stubLogin(login, student);
            assertThrows(ServiceException.class, () -> service.getById(8L));
        }
        verify(activityProblemMapper, never()).countStudentVisible(anyLong(), anyLong());
    }

    private LoginUser loginUser(long userId, String role) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setRolePermission(Set.of(role));
        return user;
    }

    private void stubLogin(MockedStatic<LoginHelper> login, LoginUser user) {
        login.when(LoginHelper::isSuperAdmin).thenReturn(false);
        login.when(LoginHelper::getUserId).thenReturn(user.getUserId());
        login.when(LoginHelper::getLoginUser).thenReturn(user);
    }
}
