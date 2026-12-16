package org.dromara.scj.proctor.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaIgnore;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.proctor.service.ProctorService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 监考：心跳、看板、异常事件与实时预警。
 */
    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/proctor")
@RequiredArgsConstructor
public class ProctorController {

    private final ProctorService proctorService;
    private final ActivityService activityService;
    private final CourseService courseService;

    /** 学生心跳：约 20~30 秒一次；按用户限流见 ProctorService */
    @ScjPortal({Portal.STUDENT})
    @PostMapping("/heartbeat")
    public R<Void> heartbeat(@RequestBody Map<String, Object> body) {
        Long activityId = Long.valueOf(String.valueOf(body.get("activityId")));
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireSelfAttempt(activity, LoginHelper.getUserId());
        proctorService.heartbeat(activityId, LoginHelper.getUserId());
        return R.ok();
    }

    /** 学生端上报异常行为（切屏、失焦、大段粘贴、多标签页） */
    @ScjPortal({Portal.STUDENT})
    @PostMapping("/report")
    public R<Void> report(@RequestBody Map<String, Object> body) {
        Long activityId = Long.valueOf(String.valueOf(body.get("activityId")));
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireSelfAttempt(activity, LoginHelper.getUserId());
        proctorService.report(activityId, LoginHelper.getUserId(),
            String.valueOf(body.get("type")),
            body.get("detail") == null ? null : String.valueOf(body.get("detail")));
        return R.ok();
    }

    /** 学生端：我的考试状态（剩余时间、在线状态） */
    @ScjPortal({Portal.STUDENT})
    @GetMapping("/my")
    public R<Map<String, Object>> my(@RequestParam Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireVisible(activity);
        Long userId = LoginHelper.getUserId();
        ScjAttempt attempt = activityService.myAttempt(activityId);
        long remaining = -1;
        if (attempt != null && attempt.getDeadlineAt() != null) {
            remaining = Math.max(0, (attempt.getDeadlineAt().getTime() - System.currentTimeMillis()) / 1000);
        }
        return R.ok(Map.of(
            "activityId", activityId,
            "started", attempt != null,
            "status", attempt == null ? "not_started" : attempt.getStatus(),
            "deadlineAt", attempt == null || attempt.getDeadlineAt() == null ? "" : attempt.getDeadlineAt(),
            "remainingSeconds", remaining,
            "online", proctorService.online(activityId, userId)));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/board")
    public R<List<ProctorService.BoardRow>> board(@RequestParam Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(proctorService.board(activity));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/incidents")
    public R<List<ScjExamIncident>> incidents(@RequestParam Long activityId,
                                              @RequestParam(required = false) String status) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(proctorService.incidents(activityId, status));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/incident/{id}/handle")
    public R<Void> handle(@PathVariable Long id) {
        ScjExamIncident incident = proctorService.incidentById(id);
        ScjActivity activity = activityService.getById(incident.getActivityId());
        activityService.requireTeacher(activity);
        proctorService.handleIncident(id, LoginHelper.getUserId());
        return R.ok();
    }
}
