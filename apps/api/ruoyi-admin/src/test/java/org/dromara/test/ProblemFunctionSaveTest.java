package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.problem.domain.ProblemSaveBo;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.mapper.ScjProblemCaseMapper;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.mapper.ScjProblemSolutionMapper;
import org.dromara.scj.problem.service.ProblemService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("函数题保存：模板校验与单语言归一")
public class ProblemFunctionSaveTest {

    private final ScjProblemMapper problemMapper = mock(ScjProblemMapper.class);
    private final ProblemService service = new ProblemService(
        problemMapper, mock(ScjProblemCaseMapper.class), mock(CourseService.class),
        mock(org.dromara.scj.course.mapper.ScjCourseMapper.class),
        mock(org.dromara.scj.activity.mapper.ScjActivityProblemMapper.class),
        mock(ScjProblemSolutionMapper.class));

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjProblem.class);
    }

    private ProblemSaveBo functionBo() {
        ProblemSaveBo bo = new ProblemSaveBo();
        bo.setTitle("求和");
        bo.setStatementMd("实现 sum");
        bo.setType("programming");
        bo.setLanguages("python,java,c,cpp");
        bo.setFunctionTemplate("import sys\n{{code}}\nif __name__ == '__main__':\n    main()");
        bo.setFunctionLanguage("python");
        return bo;
    }

    @Test
    @DisplayName("保存函数题时 languages 收敛为唯一语言")
    void normalisesToSingleLanguage() {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            service.create(functionBo());
        }
        ArgumentCaptor<ScjProblem> captor = ArgumentCaptor.forClass(ScjProblem.class);
        verify(problemMapper).insert(captor.capture());
        assertEquals("python", captor.getValue().getLanguages());
        assertEquals("python", captor.getValue().getFunctionLanguage());
    }

    @Test
    @DisplayName("模板缺占位拒绝保存")
    void rejectsTemplateWithoutPlaceholder() {
        ProblemSaveBo bo = functionBo();
        bo.setFunctionTemplate("print('hi')");
        ServiceException ex = assertThrows(ServiceException.class, () -> service.create(bo));
        assertEquals("函数题模板缺少 {{code}} 占位", ex.getMessage());
    }

    @Test
    @DisplayName("有模板没语言拒绝保存")
    void rejectsTemplateWithoutLanguage() {
        ProblemSaveBo bo = functionBo();
        bo.setFunctionLanguage(null);
        ServiceException ex = assertThrows(ServiceException.class, () -> service.create(bo));
        assertEquals("函数题必须指定语言", ex.getMessage());
    }

    @Test
    @DisplayName("非编程题带模板拒绝保存")
    void rejectsTemplateOnNonProgramming() {
        ProblemSaveBo bo = functionBo();
        bo.setType("single");
        ServiceException ex = assertThrows(ServiceException.class, () -> service.create(bo));
        assertEquals("函数题模板仅适用于编程题", ex.getMessage());
    }

    @Test
    @DisplayName("更新时清空模板要落库，而不是被 null 忽略策略吞掉")
    void clearsTemplateOnUpdate() {
        ScjProblem db = new ScjProblem();
        db.setId(7L);
        db.setOwnerId(1L);
        db.setTitle("旧题");
        db.setType("programming");
        db.setFunctionTemplate("{{code}}");
        db.setFunctionLanguage("python");
        when(problemMapper.selectById(7L)).thenReturn(db);

        ProblemSaveBo bo = new ProblemSaveBo();
        bo.setId(7L);
        bo.setTitle("旧题");
        bo.setType("programming");
        bo.setLanguages("python,java");
        bo.setStatementMd("题面");

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            service.update(bo);
        }

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<ScjProblem>> captor =
            ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(problemMapper).update(isNull(), captor.capture());
        String set = ((LambdaUpdateWrapper<ScjProblem>) captor.getValue()).getSqlSet();
        assertTrue(set.contains("function_template"), set);
        assertTrue(set.contains("function_language"), set);
    }
}
