package org.dromara.scj.stats.support;

import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.stats.domain.AdminActivitySummaryVo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 管理端活动汇总行：只做纯聚合，取数由调用方批量完成。
 *
 * <p>逐条调用 {@code StatsService.overview} 会让列表页产生 8×N 次查询，
 * 导出 5000 行更是四万次往返；这里把「一条活动的汇总口径」固化成纯函数，
 * 调用方用 5 次分组查询喂进来。
 */
public final class AdminSummaryAggregator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private AdminSummaryAggregator() {
    }

    public static List<AdminActivitySummaryVo> build(
        List<ScjActivity> rows,
        Map<Long, String> classNames,
        Map<Long, Integer> memberCounts,
        Map<Long, BigDecimal> totalScores,
        Map<Long, Integer> startedCounts,
        Map<Long, Integer> submittedCounts,
        Map<Long, List<BigDecimal>> gradesByActivity) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<AdminActivitySummaryVo> list = new ArrayList<>(rows.size());
        for (ScjActivity activity : rows) {
            AdminActivitySummaryVo vo = new AdminActivitySummaryVo();
            Long activityId = activity.getId();
            Long classId = activity.getClassId();
            vo.setActivityId(activityId);
            vo.setTitle(activity.getTitle());
            vo.setKind(activity.getKind());
            vo.setStatus(activity.getStatus());
            vo.setClassId(classId);
            vo.setStartAt(activity.getStartAt());
            vo.setEndAt(activity.getEndAt());
            vo.setClassName(classId == null ? null : classNames.get(classId));
            vo.setMemberCount(classId == null ? 0 : memberCounts.getOrDefault(classId, 0));
            vo.setStartedCount(startedCounts.getOrDefault(activityId, 0));
            vo.setSubmittedCount(submittedCounts.getOrDefault(activityId, 0));

            BigDecimal totalScore = totalScores.get(activityId);
            if (totalScore == null) {
                totalScore = BigDecimal.ZERO;
            }
            vo.setTotalScore(totalScore.setScale(2, RoundingMode.HALF_UP));

            List<BigDecimal> grades = gradesByActivity.getOrDefault(activityId, List.of());
            if (!grades.isEmpty()) {
                BigDecimal sum = BigDecimal.ZERO;
                int pass = 0;
                for (BigDecimal score : grades) {
                    BigDecimal safeScore = score == null ? BigDecimal.ZERO : score;
                    sum = sum.add(safeScore);
                    if (ScoreRules.reachesPassLine(safeScore, totalScore)) {
                        pass++;
                    }
                }
                vo.setAvgScore(sum.divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
                vo.setPassRate(new BigDecimal(pass)
                    .multiply(HUNDRED)
                    .divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
            }
            list.add(vo);
        }
        return list;
    }
}
