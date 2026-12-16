package org.dromara.scj.invite.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.invite.domain.ScjInviteCode;
import org.dromara.scj.invite.domain.bo.InviteCodeBo;
import org.dromara.scj.invite.service.InviteCodeService;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@ScjPortal({Portal.ADMIN})
@Validated
@SaCheckLogin
@SaCheckPermission("scj:invite:manage")
@RequiredArgsConstructor
@RestController
@RequestMapping("/scj/invite-code")
public class InviteCodeController {

    private final InviteCodeService inviteCodeService;

    @GetMapping("/list")
    public TableDataInfo<ScjInviteCode> list(
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long deptId,
        @RequestParam(defaultValue = "1") Integer pageNum,
        @RequestParam(defaultValue = "20") Integer pageSize) {
        return inviteCodeService.list(status, deptId,
            pageNum == null ? 1 : pageNum, pageSize == null ? 20 : pageSize);
    }

    @PostMapping
    public R<ScjInviteCode> create(@Valid @RequestBody InviteCodeBo bo) {
        return R.ok(inviteCodeService.create(bo));
    }

    @PostMapping("/{id}/revoke")
    public R<Void> revoke(@PathVariable Long id) {
        inviteCodeService.revoke(id);
        return R.ok();
    }
}
