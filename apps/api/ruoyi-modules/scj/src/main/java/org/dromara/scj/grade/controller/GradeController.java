package org.dromara.scj.grade.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.grade.domain.ScjGrade;
import org.dromara.scj.grade.domain.ScjGradeAdjustment;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.stats.service.StatsService;
import org.dromara.scj.stats.support.CsvWriter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

    @ScjPortal({Portal.TEACHER})
@SaCheckLogin
@RestController
@RequestMapping("/scj/grade")
@RequiredArgsConstructor
public class GradeController {

    private final GradeService gradeService;
    private final ActivityService activityService;
    private final StatsService statsService;
    private final UserService userService;
    private final CourseService courseService;

    @ScjPortal({Portal.STUDENT})
    @GetMapping("/my")
    public R<List<ScjGrade>> my() {
        return R.ok(gradeService.myGrades());
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/activity/{activityId}")
    public R<Object> byActivity(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        boolean teacher = LoginHelper.isSuperAdmin()
            || activityService.isTeacher(activity);
        if (teacher) {
            return R.ok(gradeService.listRowsByActivity(activityId));
        }
        ScjGrade grade = gradeService.get(activityId, LoginHelper.getUserId());
        gradeService.requirePublishedOrOwner(grade, false);
        return R.ok(grade);
    }

    @SaCheckPermission("scj:grade:publish")
    @Log(title = "成绩发布", businessType = BusinessType.UPDATE)
    @PostMapping("/activity/{activityId}/publish")
    public R<Void> publish(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        gradeService.publish(activityId);
        return R.ok();
    }

    /**
     * 人工调分（必须写原因，逐次留痕）。
     */
    @SaCheckPermission("scj:grade:publish")
    @Log(title = "成绩调整", businessType = BusinessType.UPDATE)
    @PostMapping("/activity/{activityId}/adjust")
    public R<ScjGrade> adjust(@PathVariable Long activityId, @RequestBody Map<String, Object> body) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        Long userId = Long.valueOf(String.valueOf(body.get("userId")));
        if (!activityService.isActivityMember(activity, userId)) {
            throw new ServiceException("该用户不在本活动的教学班中，不能调分");
        }
        BigDecimal delta = new BigDecimal(String.valueOf(body.get("delta")));
        Long problemId = body.get("problemId") == null ? null : Long.valueOf(String.valueOf(body.get("problemId")));
        return R.ok(gradeService.adjust(activityId, userId, delta,
            body.get("reason") == null ? null : String.valueOf(body.get("reason")), problemId));
    }

    @SaCheckPermission("scj:grade:publish")
    @GetMapping("/activity/{activityId}/adjustments")
    public R<List<ScjGradeAdjustment>> adjustments(@PathVariable Long activityId,
                                                   @RequestParam(required = false) Long userId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(gradeService.adjustments(activityId, userId));
    }

    /**
     * 成绩表导出（CSV，含逐题得分列）。
     */
    @SaCheckPermission("scj:grade:publish")
    @GetMapping("/activity/{activityId}/export")
    public ResponseEntity<byte[]> export(@PathVariable Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        List<ScjActivityProblem> items = statsService.activityProblems(activityId);
        Map<Long, String> titles = statsService.problemTitles(items);
        List<Map<String, Object>> rows = statsService.gradeExportRows(activity);
        CsvWriter csv = new CsvWriter();
        List<String> header = new ArrayList<>();
        header.add("考生");
        header.add("用户ID");
        header.add("总分");
        header.add("发布状态");
        for (ScjActivityProblem item : items) {
            header.add(titles.getOrDefault(item.getProblemId(), "题目" + item.getProblemId())
                + "(" + item.getScore().stripTrailingZeros().toPlainString() + ")");
        }
        csv.row(header);
        for (Map<String, Object> row : rows) {
            List<String> cells = new ArrayList<>();
            Long userId = Long.valueOf(String.valueOf(row.get("userId")));
            cells.add(userService.selectNicknameById(userId));
            cells.add(String.valueOf(userId));
            cells.add(row.get("score") == null ? "" : String.valueOf(row.get("score")));
            cells.add("Y".equals(row.get("published")) ? "已发布" : "未发布");
            @SuppressWarnings("unchecked")
            Map<String, Object> perProblem = (Map<String, Object>) row.get("problems");
            for (ScjActivityProblem item : items) {
                Object score = perProblem.get(String.valueOf(item.getProblemId()));
                cells.add(score == null ? "0" : String.valueOf(score));
            }
            csv.row(cells);
        }
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=grades-" + activityId + ".csv")
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .body(csv.toBytes());
    }
}
