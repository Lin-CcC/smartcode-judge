package org.dromara.scj.stats.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.service.DeptService;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityMapper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.mapper.ScjClassMemberMapper;
import org.dromara.scj.course.mapper.ScjClazzMapper;
import org.dromara.scj.grade.domain.ScjGrade;
import org.dromara.scj.grade.mapper.ScjGradeMapper;
import org.dromara.scj.stats.domain.ActivityOverviewVo;
import org.dromara.scj.stats.domain.AdminActivitySummaryVo;
import org.dromara.scj.stats.domain.PaperAnalysisVo;
import org.dromara.scj.stats.domain.RankingRowVo;
import org.dromara.scj.stats.support.AdminSummaryAggregator;
import org.dromara.scj.stats.support.CsvWriter;
import org.dromara.scj.stats.support.DeptScope;
import org.dromara.scj.stats.support.RankingPrivacy;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 管理端只读统计（spec §8）：复用教师端的统计口径，不新增第二套算法。
 *
 * <p>与教师接口的差别在可见范围：院系管理员看本部门及下级部门创建的活动，
 * 平台超管看全量；排名行剥掉提交句柄，详情类接口仍然只对教师开放。
 */
@Service
@RequiredArgsConstructor
public class AdminStatsService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;
    private static final int EXPORT_MAX = 5000;

    private final ScjActivityMapper activityMapper;
    private final ActivityService activityService;
    private final StatsService statsService;
    private final DeptService deptService;
    private final ScjClazzMapper clazzMapper;
    private final ScjClassMemberMapper classMemberMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjAttemptMapper attemptMapper;
    private final ScjGradeMapper gradeMapper;

    public TableDataInfo<AdminActivitySummaryVo> activities(int pageNum, int pageSize) {
        int size = pageSize <= 0 ? DEFAULT_LIMIT : Math.min(pageSize, MAX_LIMIT);
        int current = pageNum <= 0 ? 1 : pageNum;
        Page<ScjActivity> page = activityMapper.selectPage(new Page<>(current, size), scope());
        Page<AdminActivitySummaryVo> voPage = new Page<>(current, size);
        voPage.setTotal(page.getTotal());
        voPage.setRecords(summaries(page.getRecords()));
        return TableDataInfo.build(voPage);
    }

    /** 导出当前账号可见范围内的全部活动行（上限 5000，避免一次导出拖垮实例）。 */
    public byte[] exportActivities() {
        List<ScjActivity> rows = activityMapper.selectList(scope().last("limit " + EXPORT_MAX));
        CsvWriter csv = new CsvWriter();
        csv.row(List.of("题目集", "教学班", "类型", "状态", "应交", "参加", "已交", "总分", "均分", "及格率%",
            "开始时间", "结束时间"));
        for (AdminActivitySummaryVo row : summaries(rows)) {
            csv.row(List.of(
                nullToEmpty(row.getTitle()),
                nullToEmpty(row.getClassName()),
                nullToEmpty(row.getKind()),
                nullToEmpty(row.getStatus()),
                num(row.getMemberCount()),
                num(row.getStartedCount()),
                num(row.getSubmittedCount()),                plain(row.getTotalScore()),
                plain(row.getAvgScore()),
                plain(row.getPassRate()),
                row.getStartAt() == null ? "" : cn.hutool.core.date.DateUtil.formatDateTime(row.getStartAt()),
                row.getEndAt() == null ? "" : cn.hutool.core.date.DateUtil.formatDateTime(row.getEndAt())));
        }
        return csv.toBytes();
    }

    public ActivityOverviewVo overview(Long activityId) {
        return statsService.overview(activityService.getById(activityId));
    }

    public List<RankingRowVo> ranking(Long activityId) {
        return RankingPrivacy.withoutSubmissionIds(statsService.ranking(activityService.getById(activityId)));
    }

    public PaperAnalysisVo paper(Long activityId) {
        return statsService.paperAnalysis(activityService.getById(activityId));
    }

    /**
     * 院系范围：超管不设限；其余账号限本部门子树。子树为空时用不可能命中的条件返回空集，
     * 而不是退化成全量——「查不到可见部门」是拒绝的理由，不是放行的理由。
     */
    private LambdaQueryWrapper<ScjActivity> scope() {
        LambdaQueryWrapper<ScjActivity> lqw = Wrappers.lambdaQuery(ScjActivity.class)
            .orderByDesc(ScjActivity::getId);
        if (!LoginHelper.isSuperAdmin()) {
            Set<Long> visible = DeptScope.visibleDeptIds(LoginHelper.getDeptId(), deptService.selectDeptsByList());
            if (visible.isEmpty()) {
                lqw.eq(ScjActivity::getId, -1L);
            } else {
                lqw.in(ScjActivity::getCreateDept, visible);
            }
        }
        return lqw;
    }

    /**
     * 批量取数后一次性聚合：班级名、应考人数、总分、参加/已交人数各一次分组查询，
     * 成绩明细一次拉回按活动分组。逐条 {@code overview} 是 8×N 次往返，导出 5000 行时会把实例拖住。
     */
    private List<AdminActivitySummaryVo> summaries(List<ScjActivity> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> activityIds = rows.stream().map(ScjActivity::getId).toList();
        List<Long> classIds = rows.stream().map(ScjActivity::getClassId)
            .filter(Objects::nonNull).distinct().toList();

        Map<Long, String> classNames = new HashMap<>();
        if (!classIds.isEmpty()) {
            for (ScjClazz clazz : clazzMapper.selectBatchIds(classIds)) {
                classNames.put(clazz.getId(), clazz.getName());
            }
        }

        Map<Long, Integer> memberCounts = new HashMap<>();
        if (!classIds.isEmpty()) {
            for (Map<String, Object> row : classMemberMapper.selectMaps(Wrappers.<ScjClassMember>query()
                .select("class_id AS classId", "COUNT(*) AS cnt")
                .eq("member_role", "student")
                .in("class_id", classIds)
                .groupBy("class_id"))) {
                Long classId = longOf(row.get("classId"));
                if (classId != null) {
                    memberCounts.put(classId, intOf(row.get("cnt")));
                }
            }
        }

        Map<Long, BigDecimal> totalScores = new HashMap<>();
        for (Map<String, Object> row : activityProblemMapper.selectMaps(Wrappers.<ScjActivityProblem>query()
            .select("activity_id AS activityId", "SUM(score) AS total")
            .in("activity_id", activityIds)
            .groupBy("activity_id"))) {
            Long activityId = longOf(row.get("activityId"));
            if (activityId != null && row.get("total") != null) {
                totalScores.put(activityId, new BigDecimal(String.valueOf(row.get("total"))));
            }
        }

        Map<Long, Integer> startedCounts = new HashMap<>();
        Map<Long, Integer> submittedCounts = new HashMap<>();
        for (Map<String, Object> row : attemptMapper.selectMaps(Wrappers.<ScjAttempt>query()
            .select("activity_id AS activityId", "COUNT(*) AS started",
                "SUM(CASE WHEN COALESCE(status, '') <> 'in_progress' THEN 1 ELSE 0 END) AS submitted")
            .in("activity_id", activityIds)
            .groupBy("activity_id"))) {
            Long activityId = longOf(row.get("activityId"));
            if (activityId != null) {
                startedCounts.put(activityId, intOf(row.get("started")));
                submittedCounts.put(activityId, intOf(row.get("submitted")));
            }
        }

        Map<Long, List<BigDecimal>> gradesByActivity = new HashMap<>();
        for (ScjGrade grade : gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .select(ScjGrade::getActivityId, ScjGrade::getScore)
            .in(ScjGrade::getActivityId, activityIds))) {
            gradesByActivity.computeIfAbsent(grade.getActivityId(), k -> new ArrayList<>()).add(grade.getScore());
        }

        return AdminSummaryAggregator.build(rows, classNames, memberCounts, totalScores,
            startedCounts, submittedCounts, gradesByActivity);
    }

    private static Long longOf(Object value) {
        return value == null ? null : Long.valueOf(String.valueOf(value));
    }

    private static int intOf(Object value) {
        return value == null ? 0 : new BigDecimal(String.valueOf(value)).intValue();
    }

    private String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String num(Integer value) {
        return value == null ? "" : String.valueOf(value);
    }
}
