package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.llm.domain.ScjLlmQuota;
import org.dromara.scj.llm.service.QuotaService;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 管理员维护按人额度覆盖（spec §5.4）：本月行优先于 * 行，均未配置时用全局额度。
 */
@ScjPortal({Portal.ADMIN})
@SaCheckPermission("scj:llm:manage")
@RestController
@RequestMapping("/scj/llm/admin/quota")
@RequiredArgsConstructor
public class LlmQuotaAdminController {

    private final QuotaService quotaService;

    @GetMapping("/list")
    public R<List<ScjLlmQuota>> list(@RequestParam(required = false) Long userId,
                                     @RequestParam(required = false) String period) {
        return R.ok(quotaService.list(userId, period));
    }

    @Log(title = "LLM 额度覆盖", businessType = BusinessType.UPDATE)
    @PostMapping
    public R<ScjLlmQuota> save(@RequestBody Map<String, Object> body) {
        Long userId = body.get("userId") == null ? null : Long.valueOf(String.valueOf(body.get("userId")));
        long limitFen = body.get("limitFen") == null ? 0 : Long.parseLong(String.valueOf(body.get("limitFen")));
        return R.ok(quotaService.upsert(userId,
            body.get("period") == null ? "*" : String.valueOf(body.get("period")), limitFen));
    }

    @Log(title = "LLM 额度覆盖", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        quotaService.delete(id);
        return R.ok();
    }
}
