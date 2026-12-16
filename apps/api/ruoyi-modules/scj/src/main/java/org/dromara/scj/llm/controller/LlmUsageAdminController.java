package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.llm.service.UsageLedger;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 全局用量报表（spec §7.2）：只给持有 scj:llm:manage 的管理员。
 */
@ScjPortal({Portal.ADMIN})
@RestController
@RequestMapping("/scj/llm/usage")
@RequiredArgsConstructor
public class LlmUsageAdminController {

    private final UsageLedger usageLedger;

    @SaCheckPermission("scj:llm:manage")
    @GetMapping("/summary")
    public R<List<Map<String, Object>>> summary() {
        return R.ok(usageLedger.summary());
    }
}
