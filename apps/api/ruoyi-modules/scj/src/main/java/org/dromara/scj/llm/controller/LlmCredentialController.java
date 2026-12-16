package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.llm.domain.bo.LlmCredentialBo;
import org.dromara.scj.llm.domain.vo.LlmCredentialVo;
import org.dromara.scj.llm.service.ConsentGate;
import org.dromara.scj.llm.service.CredentialService;
import org.dromara.scj.llm.service.QuotaService;
import org.dromara.scj.llm.service.UsageLedger;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 「我的 AI 用量与 KEY」：教师、学生、院系管理员共用（spec §7.1 / §7.2）。
 * 所有读写都按当前登录人过滤，不提供任何按 id 查他人凭证的入口。
 */
@ScjPortal({Portal.STUDENT, Portal.TEACHER, Portal.ADMIN})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/llm")
@RequiredArgsConstructor
public class LlmCredentialController {

    private final CredentialService credentialService;
    private final ConsentGate consentGate;
    private final QuotaService quotaService;
    private final UsageLedger usageLedger;

    @GetMapping("/credential")
    public R<List<LlmCredentialVo>> list() {
        return R.ok(credentialService.listMine());
    }

    @Log(title = "LLM 我的 KEY", businessType = BusinessType.INSERT)
    @PostMapping("/credential")
    public R<LlmCredentialVo> create(@RequestBody LlmCredentialBo bo) {
        return R.ok(credentialService.create(bo));
    }

    @Log(title = "LLM 我的 KEY", businessType = BusinessType.DELETE)
    @DeleteMapping("/credential/{id}")
    public R<Void> delete(@PathVariable Long id) {
        credentialService.delete(id);
        return R.ok();
    }

    @Log(title = "LLM 我的 KEY 重测", businessType = BusinessType.UPDATE)
    @PostMapping("/credential/{id}/test")
    public R<LlmCredentialVo> test(@PathVariable Long id) {
        return R.ok(credentialService.test(id));
    }

    @GetMapping("/policy")
    public R<Map<String, Object>> policy() {
        return R.ok(consentGate.policy(LoginHelper.getUserId()));
    }

    @PostMapping("/consent")
    public R<Void> consent(@RequestBody Map<String, String> body, HttpServletRequest request) {
        consentGate.agree(LoginHelper.getUserId(), body.get("scene"), clientIp(request), userAgent(request));
        return R.ok();
    }

    @GetMapping("/quota/mine")
    public R<Map<String, Object>> quotaMine() {
        Long userId = LoginHelper.getUserId();
        return R.ok(usageLedger.mine(userId, quotaService.effectiveLimit(userId)));
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.isNotBlank(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private static String userAgent(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return ua == null || ua.length() <= 255 ? ua : ua.substring(0, 255);
    }
}
