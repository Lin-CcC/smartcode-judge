package org.dromara.test;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("语言权威服务：客观题豁免，教师自测只看题目上限，固化后不再查课程")
public class LanguagePolicyServiceTest {

    private final CourseService courseService = mock(CourseService.class);
    private final LanguagePolicyService service = new LanguagePolicyService(courseService);

    private static ScjActivity activity(String langs) {
        ScjActivity a = new ScjActivity();
        a.setId(9L);
        a.setCourseId(3L);
        a.setLanguages(langs);
        return a;
    }

    private static ScjProblem problem(String type, String langs) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setType(type);
        p.setLanguages(langs);
        return p;
    }

    private static ScjCourse courseRequiring(String langs) {
        ScjCourse c = new ScjCourse();
        c.setId(3L);
        c.setLanguages(langs);
        return c;
    }

    @Test
    @DisplayName("课程要求 c、题目支持 c,java，用 java 提交被拒且文案含两边")
    public void studentRejectedOutsideAllowed() {
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));

        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireAllowed(activity(null), problem("programming", "c,java"), "java"));

        assertTrue(ex.getMessage().contains("c"), ex.getMessage());
        assertTrue(ex.getMessage().contains("java"), ex.getMessage());
    }

    @Test
    @DisplayName("用被要求的语言提交放行")
    public void studentAllowedPasses() {
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));
        service.requireAllowed(activity(null), problem("programming", "c,java"), "c");
    }

    @Test
    @DisplayName("客观题完全不查课程")
    public void nonProgrammingSkips() {
        service.requireAllowed(activity("c"), problem("single", "python"), "python");
        verify(courseService, never()).getById(any());
    }

    @Test
    @DisplayName("活动语言已固化时不再查课程")
    public void frozenActivitySkipsCourseLookup() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireAllowed(activity("c"), problem("programming", "c,java"), "java"));
        assertTrue(ex.getMessage().contains("本题目集要求 c"), ex.getMessage());
        verify(courseService, never()).getById(any());
    }

    @Test
    @DisplayName("有效集为空时给出专门文案，不说成语言不支持")
    public void emptyAllowedSetHasOwnMessage() {
        when(courseService.getById(3L)).thenReturn(courseRequiring("python"));

        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireAllowed(activity(null), problem("programming", "c"), "c"));

        assertTrue(ex.getMessage().contains("无交集"), ex.getMessage());
    }

    @Test
    @DisplayName("教师自测只看题目上限，文案与既有提交路径一致")
    public void teacherOnlyChecksCap() {
        service.requireSupported(problem("programming", "java"), "java");

        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireSupported(problem("programming", "java"), "c"));
        assertEquals("该题不支持 c 语言", ex.getMessage());
    }

    @Test
    @DisplayName("教师自测对客观题同样豁免")
    public void teacherSupportedSkipsObjective() {
        service.requireSupported(problem("judgement", null), "whatever");
    }
}
