package org.dromara.scj.stats.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.hutool.core.date.DateUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.service.UserService;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.stats.domain.ActivityOverviewVo;
import org.dromara.scj.stats.domain.PaperAnalysisVo;
import org.dromara.scj.stats.domain.ProblemStatVo;
import org.dromara.scj.stats.domain.RankingRowVo;
import org.dromara.scj.stats.service.StatsService;
import org.dromara.scj.stats.support.CsvWriter;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 成绩汇总分析（概览 / 排名 / 重建）。
 */
    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;
    private final ActivityService activityService;
    private final UserService userService;
    private final ProblemService problemService;

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}/overview")
    public R<ActivityOverviewVo> overview(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(statsService.overview(activity));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}/ranking")
    public R<List<RankingRowVo>> ranking(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(statsService.ranking(activity));
    }

    /**
     * 试卷分析：逐题难度、得分率、区分度、判定与选项分布。
     */
    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}/paper")
    public R<PaperAnalysisVo> paper(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(statsService.paperAnalysis(activity));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}/paper/export")
    public ResponseEntity<byte[]> paperExport(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        PaperAnalysisVo paper = statsService.paperAnalysis(activity);
        CsvWriter csv = new CsvWriter();
        csv.row(List.of("题号", "标题", "题型", "满分", "作答人数", "平均得分", "难度系数P", "得分率%",
            "满分人数", "零分人数", "区分度D", "判定分布", "选项分布", "建议"));
        int index = 1;
        for (PaperAnalysisVo.Item item : paper.getItems()) {
            csv.row(List.of(
                String.valueOf(index++),
                nullToEmpty(item.getTitle()),
                nullToEmpty(item.getType()),
                plain(item.getMaxScore()),
                String.valueOf(item.getAnsweredCount()),
                plain(item.getAvgScore()),
                plain(item.getDifficulty()),
                plain(item.getScoreRate()),
                String.valueOf(item.getFullScoreCount()),
                String.valueOf(item.getZeroScoreCount()),
                plain(item.getDiscrimination()),
                join(item.getVerdicts()),
                join(item.getOptions()),
                nullToEmpty(item.getSuggestion())));
        }
        csv.row(List.of("汇总", paper.getTitle(), "", plain(paper.getTotalScore()),
            String.valueOf(paper.getStudentCount()), plain(paper.getAvgScore()), "", plain(paper.getAvgScoreRate()),
            "", "", "", "", "", "及格率 " + plain(paper.getPassRate()) + "%"));
        return download(csv, "paper-" + activityId + ".csv");
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}/ranking/export")
    public ResponseEntity<byte[]> rankingExport(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        List<RankingRowVo> rows = statsService.ranking(activity);
        for (RankingRowVo row : rows) {
            // CSV 走不了 Jackson 翻译，显式取昵称
            row.setNickName(userService.selectNicknameById(row.getUserId()));
        }
        CsvWriter csv = new CsvWriter();
        List<String> header = new ArrayList<>();
        header.add("排名");
        header.add("考生");
        header.add("用户ID");
        header.add("总分");
        List<RankingRowVo.Item> cols = rows.isEmpty() ? List.of() : rows.get(0).getProblems();
        for (int i = 0; i < cols.size(); i++) {
            header.add("第" + (i + 1) + "题(" + plain(cols.get(i).getMaxScore()) + ")");
        }
        header.add("状态");
        header.add("开始时间");
        header.add("交卷时间");
        csv.row(header);
        for (RankingRowVo row : rows) {
            List<String> cells = new ArrayList<>();
            cells.add(String.valueOf(row.getRank()));
            cells.add(row.getNickName() == null ? String.valueOf(row.getUserId()) : row.getNickName());
            cells.add(String.valueOf(row.getUserId()));
            cells.add(plain(row.getScore()));
            for (RankingRowVo.Item col : cols) {
                RankingRowVo.Item mine = row.getProblems().stream()
                    .filter(p -> p.getProblemId().equals(col.getProblemId())).findFirst().orElse(null);
                cells.add(mine == null ? "0" : plain(mine.getScore()));
            }
            cells.add(row.getStatus() == null ? "未开始" : row.getStatus());
            cells.add(row.getStartedAt() == null ? "" : DateUtil.formatDateTime(row.getStartedAt()));
            cells.add(row.getSubmittedAt() == null ? "" : DateUtil.formatDateTime(row.getSubmittedAt()));
            csv.row(cells);
        }
        return download(csv, "ranking-" + activityId + ".csv");
    }

    private ResponseEntity<byte[]> download(CsvWriter csv, String filename) {
        return ResponseEntity.ok()
            .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .body(csv.toBytes());
    }

    private String join(Map<String, Integer> map) {
        if (map == null || map.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        map.forEach((k, v) -> sb.append(k).append(':').append(v).append(' '));
        return sb.toString().trim();
    }

    private String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * 重建派生数据：按当前提交事实重算全班成绩（幂等，可重复执行）。
     */
    @SaCheckPermission("scj:activity:edit")
    @Log(title = "重建成绩", businessType = BusinessType.UPDATE)
    @PostMapping("/activity/{activityId}/recompute")
    public R<Integer> recompute(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(statsService.recomputeAll(activity));
    }

    /**
     * 题目通过率（题库列表用）：{@code GET /scj/stats/problem?ids=1,2,3}。
     */
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/problem")
    public R<List<ProblemStatVo>> problemStats(@RequestParam List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return R.ok(List.of());
        }
        if (ids.size() > 200) {
            return R.fail("一次最多查询 200 个题目");
        }
        List<Long> visible = problemService.ownedIds(ids);
        if (visible.isEmpty()) {
            return R.ok(List.of());
        }
        return R.ok(new ArrayList<>(statsService.problemStats(visible).values()));
    }
}
