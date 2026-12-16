package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.llm.domain.bo.LlmModelBo;
import org.dromara.scj.llm.domain.vo.LlmModelVo;
import org.dromara.scj.llm.service.ModelCatalogService;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 模型目录管理（spec §7.1）：仅 superadmin 与院系管理员可读写；教师角色不持有 scj:llm:manage。
 */
@ScjPortal({Portal.ADMIN})
@Validated
@RestController
@RequestMapping("/scj/llm/model")
@RequiredArgsConstructor
public class LlmModelAdminController {

    private final ModelCatalogService catalogService;

    @SaCheckPermission("scj:llm:manage")
    @GetMapping("/admin/list")
    public R<List<LlmModelVo>> list() {
        return R.ok(catalogService.listForAdmin());
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 模型目录", businessType = BusinessType.INSERT)
    @PostMapping
    public R<Long> create(@RequestBody LlmModelBo bo) {
        return R.ok(catalogService.create(bo).getId());
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 模型目录", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id, @RequestBody LlmModelBo bo) {
        catalogService.update(id, bo);
        return R.ok();
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 模型目录", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        catalogService.delete(id);
        return R.ok();
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 连通测试", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/probe")
    public R<Map<String, Object>> probe(@PathVariable Long id) {
        return R.ok(catalogService.probe(id));
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 启用模型", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/enable")
    public R<Void> enable(@PathVariable Long id) {
        catalogService.enable(id);
        return R.ok();
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 停用模型", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/disable")
    public R<Void> disable(@PathVariable Long id) {
        catalogService.disable(id);
        return R.ok();
    }

    @SaCheckPermission("scj:llm:manage")
    @Log(title = "LLM 平台 KEY", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/key")
    public R<Void> setPlatformKey(@PathVariable Long id, @RequestBody Map<String, String> body) {
        catalogService.setPlatformKey(id, body.get("apiKey"));
        return R.ok();
    }

    @SaCheckPermission("scj:llm:manage")
    @GetMapping("/{id}")
    public R<LlmModelVo> detail(@PathVariable Long id) {
        return R.ok(catalogService.detail(id));
    }
}
