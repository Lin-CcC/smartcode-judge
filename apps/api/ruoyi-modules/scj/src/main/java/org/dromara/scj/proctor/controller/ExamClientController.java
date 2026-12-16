package org.dromara.scj.proctor.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.proctor.domain.ExamClientDtos;
import org.dromara.scj.proctor.service.ExamClientEntryService;
import org.dromara.scj.proctor.service.ExamClientService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 学生考试客户端：入场、二维码、心跳、事件上报与结束。
 */
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/proctor/client")
@RequiredArgsConstructor
    @ScjPortal({Portal.STUDENT})
public class ExamClientController {

    private final ExamClientEntryService entryService;
    private final ExamClientService clientService;

    @PostMapping("/entry/start")
    public R<Map<String, Object>> start(@RequestBody ExamClientDtos.EntryStartBo bo) {
        return R.ok(entryService.start(bo));
    }

    @PostMapping("/entry/refresh-qr")
    public R<Map<String, Object>> refreshQr(@RequestBody ExamClientDtos.EntryRefreshQrBo bo) {
        return R.ok(entryService.refreshQr(bo == null ? null : bo.entryTicket()));
    }

    @GetMapping("/entry/status")
    public R<Map<String, Object>> entryStatus(@RequestParam String entryTicket) {
        return R.ok(entryService.status(entryTicket));
    }

    @PostMapping("/entry/password")
    public R<Map<String, Object>> password(@RequestBody ExamClientDtos.EntryPasswordBo bo) {
        if (bo == null) {
            return R.fail("请提供入场票据与考试密码");
        }
        return R.ok(entryService.password(bo.entryTicket(), bo.password()));
    }

    @PostMapping("/heartbeat")
    public R<Map<String, Object>> heartbeat(
        @RequestHeader(value = "X-SCJ-Client-Token", required = false) String token,
        @RequestBody(required = false) ExamClientDtos.HeartbeatBo bo) {
        return R.ok(clientService.heartbeat(token, bo));
    }

    @PostMapping("/report")
    public R<Map<String, Object>> report(
        @RequestHeader(value = "X-SCJ-Client-Token", required = false) String token,
        @RequestBody(required = false) ExamClientDtos.ReportBo bo) {
        return R.ok(clientService.report(token, bo));
    }

    @PostMapping("/end")
    public R<Map<String, Object>> end(
        @RequestHeader(value = "X-SCJ-Client-Token", required = false) String token,
        @RequestBody(required = false) ExamClientDtos.EndBo bo) {
        return R.ok(clientService.end(token, bo == null ? null : bo.reason()));
    }

    @GetMapping("/rules")
    public R<Map<String, Object>> rules() {
        return R.ok(clientService.rules());
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/status")
    @ScjPortal({Portal.TEACHER})
    public R<List<Map<String, Object>>> teacherStatus(@RequestParam Long activityId) {
        return R.ok(clientService.teacherStatus(activityId));
    }
}
