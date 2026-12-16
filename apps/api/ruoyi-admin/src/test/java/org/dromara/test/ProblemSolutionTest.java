package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.course.mapper.ScjCourseMapper;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemSolution;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("参考解：一题一语言一份，空码即删除")
public class ProblemSolutionTest {

    private final ScjProblemMapper problemMapper = mock(ScjProblemMapper.class);
    private final ScjProblemSolutionMapper solutionMapper = mock(ScjProblemSolutionMapper.class);

    private final ProblemService service = new ProblemService(
        problemMapper, mock(ScjProblemCaseMapper.class), mock(CourseService.class),
        mock(ScjCourseMapper.class), mock(ScjActivityProblemMapper.class), solutionMapper);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjProblemSolution.class);
    }

    /** saveSolution 会经 getById 与 checkOwner 两处静态判定，这里以出题教师身份跑。 */
    private void asOwner(Runnable body) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            body.run();
        }
    }

    private ScjProblem problem(String languages) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setOwnerId(1L);
        p.setStatus("published");
        p.setLanguages(languages);
        return p;
    }

    private ScjProblemSolution stored(long id, String language, String code) {
        ScjProblemSolution s = new ScjProblemSolution();
        s.setId(id);
        s.setProblemId(7L);
        s.setLanguage(language);
        s.setSourceCode(code);
        return s;
    }

    @Test
    @DisplayName("重复保存同一语言就地更新，不产生第二行")
    public void saveTwiceUpdatesInPlace() {
        when(problemMapper.selectById(7L)).thenReturn(problem("python,java"));
        when(solutionMapper.selectOne(any())).thenReturn(stored(21L, "java", "旧代码"));

        asOwner(() -> service.saveSolution(7L, "java", "新代码"));

        ArgumentCaptor<ScjProblemSolution> saved = ArgumentCaptor.forClass(ScjProblemSolution.class);
        verify(solutionMapper).updateById(saved.capture());
        assertEquals(21L, saved.getValue().getId());
        assertEquals("新代码", saved.getValue().getSourceCode());
        verify(solutionMapper, never()).insert(any(ScjProblemSolution.class));
    }

    @Test
    @DisplayName("还没有参考解时才插入新行")
    public void insertsWhenNothingStored() {
        when(problemMapper.selectById(7L)).thenReturn(problem("python,java"));
        when(solutionMapper.selectOne(any())).thenReturn(null);

        asOwner(() -> service.saveSolution(7L, "java", "class M{}"));

        verify(solutionMapper).insert(any(ScjProblemSolution.class));
        verify(solutionMapper, never()).updateById(any(ScjProblemSolution.class));
    }

    @Test
    @DisplayName("保存空白代码即删除该语言的参考解")
    public void blankCodeDeletes() {
        when(problemMapper.selectById(7L)).thenReturn(problem("python,java"));
        when(solutionMapper.selectOne(any())).thenReturn(stored(21L, "java", "旧代码"));

        asOwner(() -> service.saveSolution(7L, "java", "   "));

        verify(solutionMapper).deleteById(21L);
        verify(solutionMapper, never()).updateById(any(ScjProblemSolution.class));
    }

    @Test
    @DisplayName("题目不支持的语言被拒")
    public void unsupportedLanguageRejected() {
        when(problemMapper.selectById(7L)).thenReturn(problem("python"));

        asOwner(() -> {
            ServiceException ex = assertThrows(ServiceException.class,
                () -> service.saveSolution(7L, "java", "class M{}"));
            assertEquals("该题目不支持 java", ex.getMessage());
            verify(solutionMapper, never()).insert(any(ScjProblemSolution.class));
        });
    }
}
