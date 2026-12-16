package org.dromara.scj.proctor.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.proctor.domain.ExamClientDtos;
import org.dromara.scj.proctor.service.ExamClientEntryService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 监考端扫码：预览考生信息、确认授权或拒绝。
 */
@Validated
@SaCheckLogin
@SaCheckPermission("scj:activity:list")
@RestController
@RequestMapping("/scj/proctor/entry")
@RequiredArgsConstructor
    @ScjPortal({Portal.TEACHER})
public class ExamEntryController {

    private final ExamClientEntryService entryService;

    @GetMapping("/preview")
    public R<Map<String, Object>> preview(@RequestParam String token) {
        return R.ok(entryService.preview(token));
    }

    @PostMapping("/authorize")
    public R<Map<String, Object>> authorize(@RequestBody ExamClientDtos.EntryAuthorizeBo bo) {
        if (bo == null) {
            return R.fail("请提供二维码内容与授权动作");
        }
        return R.ok(entryService.authorize(bo.token(), bo.action(), bo.note()));
    }
}
