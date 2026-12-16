package org.dromara.scj.judge.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.judge.domain.JudgeResourcesVo;
import org.dromara.scj.judge.service.AdminJudgeResourceService;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端评测资源（只读）。重测仍归教师提交页：管理端拿不到提交句柄，也不该拿。
 */
@ScjPortal({Portal.ADMIN})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/admin/judge")
@RequiredArgsConstructor
public class AdminJudgeResourceController {

    private final AdminJudgeResourceService resourceService;

    @GetMapping("/resources")
    public R<JudgeResourcesVo> resources() {
        return R.ok(resourceService.resources());
    }
}
