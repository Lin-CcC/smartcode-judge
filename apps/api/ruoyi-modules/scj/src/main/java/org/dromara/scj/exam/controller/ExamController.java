package org.dromara.scj.exam.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.exam.domain.ScjExamInvigilator;
import org.dromara.scj.exam.domain.ScjExamRoom;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.service.ExamService;
import org.dromara.scj.proctor.domain.ExamClientDtos;
import org.dromara.scj.proctor.service.ExamEntryCodeService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 考试安排：考场、场次、分座、监考员、冲突校验、签到。
 */
    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/exam")
@RequiredArgsConstructor
public class ExamController {

    private final ExamService examService;
    private final ActivityService activityService;
    private final ExamEntryCodeService entryCodeService;

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/rooms")
    public R<List<ScjExamRoom>> rooms() {
        return R.ok(examService.listRooms());
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/room")
    public R<ScjExamRoom> addRoom(@RequestBody ScjExamRoom room) {
        return R.ok(examService.createRoom(room));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/sessions")
    public R<List<ScjExamSession>> sessions(@RequestParam(required = false) Long activityId) {
        if (activityId != null) {
            requireTeacher(activityId);
        }
        return R.ok(examService.listSessions(activityId));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session")
    public R<ScjExamSession> addSession(@RequestBody Map<String, Object> body) {
        ScjActivity activity = requireTeacher(Long.valueOf(String.valueOf(body.get("activityId"))));
        Long classId = null;
        if (body.get("classId") != null && StringUtils.isNotBlank(String.valueOf(body.get("classId")))) {
            classId = Long.valueOf(String.valueOf(body.get("classId")));
            if (!activityService.classIdsOf(activity.getId()).contains(classId)) {
                throw new ServiceException("该教学班不属于本活动");
            }
        }
        return R.ok(examService.createSession(activity, classId,
            Long.valueOf(String.valueOf(body.get("roomId"))),
            parse(body.get("startAt")), parse(body.get("endAt")),
            body.get("durationMin") == null ? null : Integer.valueOf(String.valueOf(body.get("durationMin")))));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/assign-seats")
    public R<Integer> assignSeats(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.assignSeats(session));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/session/{id}/conflicts")
    public R<List<String>> conflicts(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.conflicts(session));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/publish")
    public R<ScjExamSession> publish(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.publish(id));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/close")
    public R<ScjExamSession> closeSession(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.close(id));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/entry-codes")
    public R<Map<String, Object>> generateEntryCodes(@PathVariable Long id,
                                                     @RequestBody(required = false) ExamClientDtos.EntryCodeGenerateBo bo) {
        return R.ok(entryCodeService.generate(id, bo != null && Boolean.TRUE.equals(bo.reissue())));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/session/{id}/entry-codes")
    public R<List<Map<String, Object>>> entryCodes(@PathVariable Long id) {
        return R.ok(entryCodeService.list(id));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/client-required")
    public R<ScjExamSession> clientRequired(@PathVariable Long id,
                                            @RequestBody ExamClientDtos.ClientRequiredBo bo) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.setClientRequired(id, bo != null && Boolean.TRUE.equals(bo.required())));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/session/{id}/seats")
    public R<List<ScjExamSeat>> seats(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.listSeats(id));
    }

    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/session/{id}/invigilator")
    public R<ScjExamInvigilator> addInvigilator(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.addInvigilator(id, Long.valueOf(String.valueOf(body.get("userId"))),
            body.get("role") == null ? "chief" : String.valueOf(body.get("role"))));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/session/{id}/invigilators")
    public R<List<ScjExamInvigilator>> invigilators(@PathVariable Long id) {
        ScjExamSession session = examService.getSession(id);
        requireTeacher(session.getActivityId());
        return R.ok(examService.listInvigilators(id));
    }

    /**
     * 签到：学生凭准考证号自助签到，教师/监考可代签。
     */
    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @PostMapping("/checkin")
    public R<ScjExamSeat> checkIn(@RequestBody Map<String, Object> body) {
        Long sessionId = Long.valueOf(String.valueOf(body.get("sessionId")));
        ScjExamSession session = examService.getSession(sessionId);
        Long userId = LoginHelper.getUserId();
        boolean staff = LoginHelper.isSuperAdmin() || activityService.isTeacher(session(session));
        String ticket = body.get("ticketNo") == null ? null : String.valueOf(body.get("ticketNo"));
        if (ticket != null && !ticket.isBlank()) {
            ScjExamSeat seat = examService.seatByTicket(ticket.trim());
            if (seat == null) {
                throw new ServiceException("准考证号不存在");
            }
            if (!staff && !seat.getUserId().equals(userId)) {
                throw new ServiceException("该准考证不属于当前账号");
            }
            if (!seat.getSessionId().equals(sessionId)) {
                throw new ServiceException("准考证与场次不匹配");
            }
            userId = seat.getUserId();
        } else if (body.get("userId") != null) {
            if (!staff) {
                throw new ServiceException("只有监考教师可以代签到");
            }
            userId = Long.valueOf(String.valueOf(body.get("userId")));
        }
        return R.ok(examService.checkIn(sessionId, userId, staff));
    }

    private ScjActivity session(ScjExamSession examSession) {
        return activityService.getById(examSession.getActivityId());
    }

    /**
     * 学生端：我的考试安排（场次、座位、准考证）。
     */
    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/my")
    public R<List<Map<String, Object>>> my() {
        Long userId = LoginHelper.getUserId();
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (ScjExamSession examSession : examService.sessionsOfUser(userId)) {
            ScjExamSeat seat = examService.mySeat(examSession.getId(), userId);
            ScjExamRoom room = examService.listRooms().stream()
                .filter(r -> r.getId().equals(examSession.getRoomId())).findFirst().orElse(null);
            result.add(Map.of(
                "sessionId", examSession.getId(),
                "activityId", examSession.getActivityId(),
                "roomId", examSession.getRoomId(),
                "room", room == null ? "" : room.getBuilding() + " " + room.getRoomNo(),
                "startAt", examSession.getStartAt(),
                "endAt", examSession.getEndAt(),
                "status", examSession.getStatus(),
                "seatNo", seat == null ? "" : seat.getSeatNo(),
                "ticketNo", seat == null ? "" : seat.getTicketNo(),
                "checkinStatus", seat == null ? "assigned" : seat.getStatus()));
        }
        return R.ok(result);
    }

    /**
     * 手动触发超时自动交卷（监考台应急按钮，也可由定时任务自动执行）。
     */
    @SaCheckPermission("scj:activity:edit")
    @PostMapping("/auto-submit/trigger")
    public R<Integer> triggerAutoSubmit() {
        return R.ok(activityService.autoSubmitOverdue());
    }

    private ScjActivity requireTeacher(Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return activity;
    }

    private Date parse(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(String.valueOf(value));
        } catch (java.text.ParseException e) {
            throw new ServiceException("时间格式应为 yyyy-MM-dd HH:mm:ss");
        }
    }
}
