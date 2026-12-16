package org.dromara.scj.portal;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.json.JSONUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.domain.model.LoginUser;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.HashSet;
import java.util.Set;

/**
 * 端边界：判断"这个端你能不能进"。登录态与客户端校验仍归框架 Sa-Token 拦截器负责。
 *
 * <p>响应刻意保持 HTTP 200 + body code 403，与框架 NotPermissionException 的全局处理一致，
 * 免得前端为这一种错误单独改判定分支。
 */
public class ScjPortalInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws Exception {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        ScjPortal ann = hm.getMethodAnnotation(ScjPortal.class);
        if (ann == null) {
            ann = hm.getBeanType().getAnnotation(ScjPortal.class);
        }
        if (ann == null || !StpUtil.isLogin()) {
            return true;
        }
        LoginUser loginUser = LoginHelper.getLoginUser();
        Set<String> roles = loginUser == null || loginUser.getRolePermission() == null
            ? Set.of() : new HashSet<>(loginUser.getRolePermission());
        Set<Portal> allowed = PortalResolver.allowed(roles);
        for (Portal portal : ann.value()) {
            if (allowed.contains(portal)) {
                return true;
            }
        }
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(R.fail(403, "无权访问该端")));
        return false;
    }
}
