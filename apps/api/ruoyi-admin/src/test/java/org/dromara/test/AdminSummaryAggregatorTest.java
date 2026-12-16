package org.dromara.test;

import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.stats.domain.AdminActivitySummaryVo;
import org.dromara.scj.stats.support.AdminSummaryAggregator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("dev")
@DisplayName("管理端活动汇总：批量聚合口径与逐条 overview 一致")
public class AdminSummaryAggregatorTest {

    private static final Date START = Date.from(Instant.parse("2026-10-01T01:00:00Z"));
    private static final Date END = Date.from(Instant.parse("2026-10-01T03:00:00Z"));

    private static ScjActivity activity(long id, Long classId) {
        ScjActivity activity = new ScjActivity();
        activity.setId(id);
        activity.setClassId(classId);
        activity.setTitle("活动-" + id);
        activity.setKind("practice");
        activity.setStatus("published");
        activity.setStartAt(START);
        activity.setEndAt(END);
        return activity;
    }

    private static List<AdminActivitySummaryVo> one(
        ScjActivity activity,
        Map<Long, String> classNames,
        Map<Long, Integer> memberCounts,
        Map<Long, BigDecimal> totalScores,
        Map<Long, Integer> startedCounts,
        Map<Long, Integer> submittedCounts,
        Map<Long, List<BigDecimal>> grades) {
        return AdminSummaryAggregator.build(List.of(activity), classNames, memberCounts,
            totalScores, startedCounts, submittedCounts, grades);
    }

    @Test
    @DisplayName("一条活动映射全部汇总列")
    public void mapsEveryColumn() {
        AdminActivitySummaryVo vo = one(activity(11L, 21L),
            Map.of(21L, "软件一班"), Map.of(21L, 30),
            Map.of(11L, new BigDecimal("100.00")), Map.of(11L, 5), Map.of(11L, 3),
            Map.of(11L, List.of(new BigDecimal("80"), new BigDecimal("40")))).get(0);

        assertEquals(Long.valueOf(11L), vo.getActivityId());
        assertEquals("活动-11", vo.getTitle());
        assertEquals("practice", vo.getKind());
        assertEquals("published", vo.getStatus());
        assertEquals(Long.valueOf(21L), vo.getClassId());
        assertEquals("软件一班", vo.getClassName());
        assertEquals(START, vo.getStartAt());
        assertEquals(END, vo.getEndAt());
        assertEquals(Integer.valueOf(30), vo.getMemberCount());
        assertEquals(Integer.valueOf(5), vo.getStartedCount());
        assertEquals(Integer.valueOf(3), vo.getSubmittedCount());
        assertEquals(new BigDecimal("100.00"), vo.getTotalScore());
        assertEquals(new BigDecimal("60.00"), vo.getAvgScore());
        assertEquals(new BigDecimal("50.00"), vo.getPassRate());
    }

    @Test
    @DisplayName("及格线含 60%：60 分通过、59.99 分不通过")
    public void passLineIsInclusiveAtSixtyPercent() {
        AdminActivitySummaryVo vo = one(activity(12L, 22L),
            Map.of(), Map.of(),
            Map.of(12L, new BigDecimal("100")), Map.of(), Map.of(),
            Map.of(12L, List.of(new BigDecimal("60"), new BigDecimal("59.99")))).get(0);

        assertEquals(new BigDecimal("50.00"), vo.getPassRate());
        assertEquals(new BigDecimal("60.00"), vo.getAvgScore());
    }

    @Test
    @DisplayName("空分数按 0 参与均分，且不计及格")
    public void nullScoreCountsAsZero() {
        AdminActivitySummaryVo vo = one(activity(13L, 23L),
            Map.of(), Map.of(),
            Map.of(13L, new BigDecimal("100")), Map.of(), Map.of(),
            Map.of(13L, java.util.Arrays.asList(null, new BigDecimal("80")))).get(0);

        assertEquals(new BigDecimal("40.00"), vo.getAvgScore());
        assertEquals(new BigDecimal("50.00"), vo.getPassRate());
    }

    @Test
    @DisplayName("无成绩时不写均分/及格率，保持 VO 默认值")
    public void noGradesKeepsVoSefaults() {
        AdminActivitySummaryVo vo = one(activity(14L, 24L),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()).get(0);

        assertEquals(BigDecimal.ZERO, vo.getAvgScore());
        assertEquals(BigDecimal.ZERO, vo.getPassRate());
        assertEquals(new BigDecimal("0.00"), vo.getTotalScore());
    }

    @Test
    @DisplayName("总分按两位小数四舍五入")
    public void totalScoreRoundsHalfUp() {
        AdminActivitySummaryVo vo = one(activity(15L, 25L),
            Map.of(), Map.of(),
            Map.of(15L, new BigDecimal("99.995")), Map.of(), Map.of(), Map.of()).get(0);

        assertEquals(new BigDecimal("100.00"), vo.getTotalScore());
    }

    @Test
    @DisplayName("班级/人数缺行时退化为 null 与 0，班级号仍保留")
    public void missingLookupsFallBack() {
        AdminActivitySummaryVo vo = one(activity(16L, 26L),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()).get(0);

        assertNull(vo.getClassName());
        assertEquals(Long.valueOf(26L), vo.getClassId());
        assertEquals(Integer.valueOf(0), vo.getMemberCount());
        assertEquals(Integer.valueOf(0), vo.getStartedCount());
        assertEquals(Integer.valueOf(0), vo.getSubmittedCount());
    }

    @Test
    @DisplayName("输出顺序与入参活动顺序一致")
    public void preservesInputOrder() {
        List<AdminActivitySummaryVo> rows = AdminSummaryAggregator.build(
            List.of(activity(33L, 1L), activity(11L, 1L), activity(22L, 1L)),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

        assertEquals(List.of(33L, 11L, 22L),
            rows.stream().map(AdminActivitySummaryVo::getActivityId).toList());
    }

    @Test
    @DisplayName("空活动列表返回空列表")
    public void emptyInput() {
        assertEquals(List.of(), AdminSummaryAggregator.build(
            List.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()));
    }
}
