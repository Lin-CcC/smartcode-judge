package org.dromara.scj.student.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.dromara.scj.student.domain.bo.StudentImportBo;
import org.dromara.scj.student.service.StudentImportService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@SaCheckPermission("scj:user:student")
@RequiredArgsConstructor
@RestController
@RequestMapping("/scj/student")
public class StudentImportController {

    private final StudentImportService studentImportService;

    @PostMapping("/batch-import")
    public R<List<Map<String, Object>>> batchImport(@Valid @RequestBody StudentImportBo bo) {
        return R.ok(studentImportService.importStudents(bo));
    }
}
