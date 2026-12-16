package org.dromara.scj.portal;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.domain.model.LoginUser;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.portal.vo.PortalInfoVo;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Set;

@ScjPortal({Portal.STUDENT, Portal.TEACHER, Portal.ADMIN})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/portal")
@RequiredArgsConstructor
public class PortalController {

    /**
     * 当前用户可进入哪些端。前端据此决定落地页与侧栏分组，
     * 服务端仍由 ScjPortalInterceptor 兜底，不依赖前端诚实。
     */
    @GetMapping("/my")
    public R<PortalInfoVo> my() {
        LoginUser loginUser = LoginHelper.getLoginUser();
        Set<String> roles = loginUser == null || loginUser.getRolePermission() == null
            ? Set.of() : loginUser.getRolePermission();
        Set<Portal> allowed = PortalResolver.allowed(roles);
        Portal first = PortalResolver.first(allowed);
        PortalInfoVo vo = new PortalInfoVo();
        vo.setPortals(PortalResolver.keys(allowed));
        vo.setDefaultPortal(first == null ? null : first.name().toLowerCase(Locale.ROOT));
        vo.setNickname(loginUser == null ? "" : loginUser.getNickname());
        return R.ok(vo);
    }
}
