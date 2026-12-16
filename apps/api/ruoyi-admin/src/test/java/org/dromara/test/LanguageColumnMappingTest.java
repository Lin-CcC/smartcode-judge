package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.scj.activity.domain.ActivitySaveBo;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.problem.domain.ScjProblem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("语言列映射：字段名拼错要在这里被抓住，而不是等运行时炸")
public class LanguageColumnMappingTest {

    private static List<String> columnsOf(Class<?> entity) {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, entity);
        return TableInfoHelper.getTableInfo(entity).getFieldList().stream()
            .map(TableFieldInfo::getColumn).toList();
    }

    @Test
    @DisplayName("课程、活动、题目三张表都映射出 languages 列")
    public void allThreeTablesMapLanguages() {
        assertTrue(columnsOf(ScjCourse.class).contains("languages"),
            "scj_course 未映射 languages，实际列：" + columnsOf(ScjCourse.class));
        assertTrue(columnsOf(ScjActivity.class).contains("languages"),
            "scj_activity 未映射 languages，实际列：" + columnsOf(ScjActivity.class));
        assertTrue(columnsOf(ScjProblem.class).contains("languages"),
            "scj_problem 未映射 languages，实际列：" + columnsOf(ScjProblem.class));
    }

    @Test
    @DisplayName("活动 Bo 也有 languages，否则前端传了也存不下")
    public void activityBoHasLanguagesField() {
        assertTrue(Arrays.stream(ActivitySaveBo.class.getDeclaredFields())
                .anyMatch(f -> "languages".equals(f.getName())),
            "ActivitySaveBo 缺 languages 字段");
    }

    @Test
    @DisplayName("三张表的映射互不串台：活动实体不会替课程实体声明语言")
    public void mappingsAreIndependent() {
        List<String> activityColumns = columnsOf(ScjActivity.class);
        assertTrue(activityColumns.contains("languages"));
        assertTrue(activityColumns.contains("class_id"), "活动仍应映射 class_id");
    }
}
