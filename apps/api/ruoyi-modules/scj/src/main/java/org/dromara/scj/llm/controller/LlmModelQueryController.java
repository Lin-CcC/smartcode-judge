package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.common.LoginRole;
import org.dromara.scj.llm.domain.vo.LlmModelVo;
import org.dromara.scj.llm.service.ModelCatalogService;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 可选模型列表：教师与管理员见全部已启用模型，学生只见 allow_student='Y' 的。
 * 响应永远不含 KEY（spec §7.1）。
 */
@ScjPortal({Portal.STUDENT, Portal.TEACHER, Portal.ADMIN})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/llm/model")
@RequiredArgsConstructor
public class LlmModelQueryController {

    private final ModelCatalogService catalogService;

    @GetMapping("/list")
    public R<List<LlmModelVo>> list() {
        return R.ok(catalogService.listForUser(LoginRole.isStudentOnly()));
    }
}
