package org.dromara.scj.stats.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.dromara.scj.stats.domain.ActivityOverviewVo;
import org.dromara.scj.stats.domain.AdminActivitySummaryVo;
import org.dromara.scj.stats.domain.PaperAnalysisVo;
import org.dromara.scj.stats.domain.RankingRowVo;
import org.dromara.scj.stats.service.AdminStatsService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端只读统计（spec §8）。教师端的 {@code /scj/stats} 只对任课教师开放，
 * 院系管理员从这里看聚合列；题目正文、学生源码与提交详情仍走教师守卫。
 */
@ScjPortal({Portal.ADMIN})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/admin/stats")
@RequiredArgsConstructor
public class AdminStatsController {

    private final AdminStatsService adminStatsService;

    @GetMapping("/activities")
    public TableDataInfo<AdminActivitySummaryVo> activities(
        @RequestParam(defaultValue = "1") Integer pageNum,
        @RequestParam(defaultValue = "20") Integer pageSize) {
        return adminStatsService.activities(pageNum == null ? 1 : pageNum, pageSize == null ? 20 : pageSize);
    }

    @GetMapping("/activities/export")
    public ResponseEntity<byte[]> exportActivities() {
        byte[] body = adminStatsService.exportActivities();
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=admin-stats.csv")
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .body(body);
    }

    @GetMapping("/activity/{activityId}/overview")
    public R<ActivityOverviewVo> overview(@PathVariable Long activityId) {
        return R.ok(adminStatsService.overview(activityId));
    }

    @GetMapping("/activity/{activityId}/ranking")
    public R<List<RankingRowVo>> ranking(@PathVariable Long activityId) {
        return R.ok(adminStatsService.ranking(activityId));
    }

    @GetMapping("/activity/{activityId}/paper")
    public R<PaperAnalysisVo> paper(@PathVariable Long activityId) {
        return R.ok(adminStatsService.paper(activityId));
    }
}
