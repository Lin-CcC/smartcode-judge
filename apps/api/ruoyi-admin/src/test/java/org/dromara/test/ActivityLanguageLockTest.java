package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ActivitySaveBo;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.mapper.ScjActivityMapper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.course.service.LanguagePolicyService;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.proctor.service.ExamClientGate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 开考后语言限定不可改（spec L-5）。
 *
 * <p>这条**不需要新代码**：`update()` 早就有更强的规则——非 draft 的活动整体不可修改。
 * 本测试是表征测试（characterization test），钉住"L-5 已被现存逻辑覆盖"这个事实，
 * 一旦有人把那条规则放宽成"只锁时间不锁语言"，这里就会变红。
 * 前端 locked 用 status==='published' 也是与这条规则对齐，不是凑数据。
 */
@Tag("dev")
@DisplayName("已发布题目集不可改语言（由更强的既有整单锁定规则保证）")
public class ActivityLanguageLockTest {

    private final ScjActivityMapper activityMapper = mock(ScjActivityMapper.class);
    private final ActivityService service = new ActivityService(
        activityMapper, mock(org.dromara.scj.activity.mapper.ScjActivityClassMapper.class),
        mock(ScjActivityProblemMapper.class), mock(ScjAttemptMapper.class), mock(CourseService.class),
        mock(ProblemService.class), mock(GradeService.class), mock(ScjExamSessionMapper.class),
        mock(ScjExamSeatMapper.class), mock(ScjExamIncidentMapper.class), mock(ExamClientGate.class),
        mock(LanguagePolicyService.class));

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjActivity.class);
        TableInfoHelper.initTableInfo(assistant, ScjActivityProblem.class);
    }

    private void stored(String status, String languages) {
        ScjActivity db = new ScjActivity();
        db.setId(9L);
        db.setClassId(4L);
        db.setStatus(status);
        db.setLanguages(languages);
        when(activityMapper.selectById(9L)).thenReturn(db);
    }

    @Test
    @DisplayName("已发布活动改语言被整单拒绝，不写库")
    public void publishedActivityRejectsAnyEdit() {
        stored("published", "c");
        ActivitySaveBo bo = new ActivitySaveBo();
        bo.setId(9L);
        bo.setLanguages("java");
        bo.setProblems(List.of());

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(true);
            login.when(LoginHelper::getUserId).thenReturn(1L);

            ServiceException ex = assertThrows(ServiceException.class, () -> service.update(bo));
            assertTrue(ex.getMessage().contains("已发布"), ex.getMessage());
            verify(activityMapper, never()).updateById(any(ScjActivity.class));
        }
    }

    @Test
    @DisplayName("已关闭活动同样不可改")
    public void closedActivityRejectsEdit() {
        stored("closed", "c");
        ActivitySaveBo bo = new ActivitySaveBo();
        bo.setId(9L);
        bo.setLanguages("");
        bo.setProblems(List.of());

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(true);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            assertThrows(ServiceException.class, () -> service.update(bo));
        }
    }
}
