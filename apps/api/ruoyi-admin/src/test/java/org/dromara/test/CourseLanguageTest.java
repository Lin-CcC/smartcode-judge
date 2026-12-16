package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.mapper.ScjClassMemberMapper;
import org.dromara.scj.course.mapper.ScjClazzMapper;
import org.dromara.scj.course.mapper.ScjCourseMapper;
import org.dromara.scj.course.service.CourseService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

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
@DisplayName("课程语言要求：存前归一化，未知语言当场拒绝")
public class CourseLanguageTest {

    private final ScjCourseMapper courseMapper = mock(ScjCourseMapper.class);
    private final CourseService service = new CourseService(
        courseMapper, mock(ScjClazzMapper.class), mock(ScjClassMemberMapper.class));

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ScjCourse.class);
    }

    private static ScjCourse course(String languages) {
        ScjCourse c = new ScjCourse();
        c.setCode("CS-101");
        c.setName("测试课程");
        c.setLanguages(languages);
        return c;
    }

    /** create 里有两处 LoginHelper 静态判定，以普通教师身份跑。 */
    private void asTeacher(Runnable body) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            when(courseMapper.selectCount(any())).thenReturn(0L);
            body.run();
        }
    }

    private ScjCourse capturedInsert() {
        ArgumentCaptor<ScjCourse> saved = ArgumentCaptor.forClass(ScjCourse.class);
        verify(courseMapper).insert(saved.capture());
        return saved.getValue();
    }

    @Test
    @DisplayName("勾选顺序原样入库，去空白去重")
    public void createStoresNormalized() {
        asTeacher(() -> service.create(course(" c , java , c ")));
        assertEquals("c,java", capturedInsert().getLanguages());
    }

    @Test
    @DisplayName("留空即不限，存 null 而不是空串")
    public void blankBecomesNull() {
        asTeacher(() -> service.create(course("   ,  ")));
        assertNull(capturedInsert().getLanguages());
    }

    @Test
    @DisplayName("未知语言当场拒绝，且不落库")
    public void unknownRejected() {
        asTeacher(() -> {
            when(courseMapper.insert(any(ScjCourse.class))).thenReturn(1);
            ServiceException ex = assertThrows(ServiceException.class, () -> service.create(course("c,csharp")));
            assertTrue(ex.getMessage().contains("csharp"), ex.getMessage());
            verify(courseMapper, never()).insert(any(ScjCourse.class));
        });
    }

    /**
     * updateById 默认忽略 null 字段（全局未配 update-strategy），所以"显式清空"必须写成
     * 空串而不是 null——否则教师把课程语言限制取消掉，界面看着改了，库里纹丝不动。
     */
    @Test
    @DisplayName("显式清空课程语言要写成空串，不能变成 null 被丢弃")
    public void explicitClearStoresEmptyString() {
        asTeacher(() -> {
            when(courseMapper.selectById(5L)).thenReturn(ownedCourse("c"));
            service.update(courseWithLanguages(""));
            ScjCourse saved = capturedUpdate();
            assertEquals("", saved.getLanguages());
        });
    }

    @Test
    @DisplayName("请求里没带 languages 时不碰它，保留库里原值")
    public void absentFieldLeftAlone() {
        asTeacher(() -> {
            when(courseMapper.selectById(5L)).thenReturn(ownedCourse("c"));
            service.update(courseWithLanguages(null));
            assertNull(capturedUpdate().getLanguages());
        });
    }

    private static ScjCourse ownedCourse(String languages) {
        ScjCourse c = owned();
        c.setLanguages(languages);
        return c;
    }

    private static ScjCourse owned() {
        ScjCourse c = new ScjCourse();
        c.setId(5L);
        c.setTeacherId(1L);   // 与 asTeacher 里 mockStatic 的 getUserId 对齐，checkOwner 才放行
        return c;
    }

    private ScjCourse courseWithLanguages(String languages) {
        ScjCourse c = new ScjCourse();
        c.setId(5L);
        c.setCode("CS-101");
        c.setName("测试课程");
        c.setLanguages(languages);
        return c;
    }

    private ScjCourse capturedUpdate() {
        ArgumentCaptor<ScjCourse> saved = ArgumentCaptor.forClass(ScjCourse.class);
        verify(courseMapper).updateById(saved.capture());
        return saved.getValue();
    }
}
