package org.dromara.scj.register.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.register.domain.bo.ApplyBo;
import org.dromara.scj.register.domain.vo.ApplyStatusVo;
import org.dromara.scj.register.service.RegisterService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 教师注册（公开）。此控制器刻意不加端守卫：未登录用户必须能进来，
 * 已登录用户（任何端）也允许补交申请，不会因为端不匹配被 403 挡住。
 */
@SaIgnore
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/scj/register")
public class RegisterController {

    private final RegisterService registerService;

    @GetMapping("/config")
    public R<Map<String, Object>> config() {
        return R.ok(Map.of("enabled", registerService.enabled()));
    }

    @GetMapping("/captcha")
    public R<Map<String, String>> captcha() {
        return R.ok(registerService.captcha());
    }

    @PostMapping("/teacher")
    public R<Map<String, String>> apply(@Valid @RequestBody ApplyBo bo, HttpServletRequest request) {
        return R.ok(registerService.submit(bo, request));
    }

    @GetMapping("/status")
    public R<ApplyStatusVo> status(@RequestParam String applyNo, @RequestParam String staffNoTail) {
        return R.ok(registerService.status(applyNo, staffNoTail));
    }
}
