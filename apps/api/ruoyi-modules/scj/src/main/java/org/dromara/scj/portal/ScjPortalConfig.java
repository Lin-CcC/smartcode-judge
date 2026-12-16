package org.dromara.scj.portal;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ScjPortalConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 必须早于框架的 Sa-Token 拦截器（SecurityConfig 未设 order，默认 0）。
        // 否则 @SaCheckPermission 会先拒掉跨端请求，返回框架文案而不是"无权访问该端"，
        // 端边界就退化成权限点的副产品，断言也无法证明是端在拦。
        registry.addInterceptor(new ScjPortalInterceptor())
            .addPathPatterns("/scj/**")
            .order(-100);
    }
}
