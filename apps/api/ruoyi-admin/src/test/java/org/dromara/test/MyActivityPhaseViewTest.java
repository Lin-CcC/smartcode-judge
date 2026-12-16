package org.dromara.test;

import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.vo.MyActivityVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("学生端题目集列表：分区换算、排序与题数")
public class MyActivityPhaseViewTest {

    private static final Date NOW = at("2026-06-15T12:00:00");

    private static Date at(String local) {
        return Date.from(LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant());
    }

    private static ScjActivity row(long id, String title, String status, String start, String end) {
        ScjActivity a = new ScjActivity();
        a.setId(id);
        a.setTitle(title);
        a.setKind("homework");
        a.setStatus(status);
        a.setStartAt(start == null ? null : at(start));
        a.setEndAt(end == null ? null : at(end));
        return a;
    }

    private static List<String> phasesOf(List<MyActivityVo> vos) {
        return vos.stream().map(MyActivityVo::getPhase).toList();
    }

    @Test
    @DisplayName("进行中在前、未开始次之、已结束沉底")
    public void ordersActiveThenUpcomingThenClosed() {
        List<MyActivityVo> vos = MyActivityVo.ordered(List.of(
            row(1L, "已结束", "published", "2026-06-01T00:00:00", "2026-06-10T00:00:00"),
            row(2L, "已结束2", "published", "2026-06-02T00:00:00", "2026-06-11T00:00:00"),
            row(3L, "未开始", "published", "2026-07-01T00:00:00", "2026-07-10T00:00:00"),
            row(4L, "进行中", "published", "2026-06-10T00:00:00", "2026-06-20T00:00:00")),
            Map.of(), NOW);

        assertEquals(List.of("active", "upcoming", "closed", "closed"), phasesOf(vos));
        assertEquals(4L, vos.get(0).getId());
    }

    @Test
    @DisplayName("同组内按开始时间新的在前，无开始时间排末")
    public void withinGroupNewestFirstAndNullsLast() {
        List<MyActivityVo> vos = MyActivityVo.ordered(List.of(
            row(1L, "无开始时间", "published", null, null),
            row(2L, "早", "published", "2026-06-01T00:00:00", "2026-06-20T00:00:00"),
            row(3L, "晚", "published", "2026-06-10T00:00:00", "2026-06-20T00:00:00")),
            Map.of(), NOW);

        assertEquals(List.of(3L, 2L, 1L), vos.stream().map(MyActivityVo::getId).toList());
    }

    @Test
    @DisplayName("教师手动关闭的活动落进已结束组，即使还在时间窗内")
    public void manuallyClosedFallsIntoClosed() {
        List<MyActivityVo> vos = MyActivityVo.ordered(
            List.of(row(1L, "被提前关闭", "closed", "2026-06-10T00:00:00", "2026-06-20T00:00:00")),
            Map.of(), NOW);
        assertEquals(List.of("closed"), phasesOf(vos));
    }

    @Test
    @DisplayName("题数按分组查询结果带入，缺项按 0")
    public void appliesCountsAndDefaultsToZero() {
        List<MyActivityVo> vos = MyActivityVo.ordered(
            List.of(row(1L, "有题", "published", "2026-06-10T00:00:00", "2026-06-20T00:00:00"),
                row(2L, "空卷", "published", "2026-06-10T00:00:00", "2026-06-20T00:00:00")),
            Map.of(1L, 12), NOW);

        assertEquals(12, vos.get(0).getProblemCount());
        assertEquals(0, vos.get(1).getProblemCount());
    }

    /**
     * 白名单而不是黑名单：学生端列表曾经直接吐实体，ownerId/createDept/delFlag 都跟着出去了。
     * 加字段必须是有意识地改这里，不能顺手把实体字段带进来。
     */
    @Test
    @DisplayName("VO 只暴露学生该看的字段")
    public void voExposesOnlyStudentFields() {
        assertEquals(List.of("classId", "courseId", "durationMin", "endAt", "id", "kind",
            "phase", "problemCount", "startAt", "status", "title"), sortedNames());
    }

    private static List<String> sortedNames() {
        return java.util.Arrays.stream(MyActivityVo.class.getDeclaredFields())
            .filter(f -> !f.isSynthetic() && !java.lang.reflect.Modifier.isStatic(f.getModifiers()))
            .map(f -> f.getName())
            .sorted().toList();
    }
}
