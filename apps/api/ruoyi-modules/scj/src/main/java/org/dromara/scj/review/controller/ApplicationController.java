package org.dromara.scj.review.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.dromara.scj.register.domain.ScjUserApplication;
import org.dromara.scj.review.domain.bo.ReviewBo;
import org.dromara.scj.review.service.ApplicationReviewService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 教师注册审核队列（spec §5.3）。只有管理员端 + scj:user:audit 权限可进。
 */
@ScjPortal({Portal.ADMIN})
@Validated
@SaCheckLogin
@SaCheckPermission("scj:user:audit")
@RequiredArgsConstructor
@RestController
@RequestMapping("/scj/application")
public class ApplicationController {

    private final ApplicationReviewService reviewService;

    @GetMapping("/list")
    public TableDataInfo<ScjUserApplication> list(
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long deptId,
        @RequestParam(required = false) String keyword,
        @RequestParam(defaultValue = "1") Integer pageNum,
        @RequestParam(defaultValue = "20") Integer pageSize) {
        return reviewService.list(status, deptId, keyword,
            pageNum == null ? 1 : pageNum, pageSize == null ? 20 : pageSize);
    }

    @GetMapping("/pending-count")
    public R<Long> pendingCount() {
        return R.ok(reviewService.pendingCount());
    }

    @PostMapping("/{id}/approve")
    public R<Long> approve(@PathVariable Long id) {
        return R.ok(reviewService.approve(id));
    }

    @PostMapping("/{id}/reject")
    public R<Void> reject(@PathVariable Long id, @RequestBody Map<String, String> body) {
        reviewService.reject(id, body.get("note"));
        return R.ok();
    }

    @PostMapping("/batch")
    public R<List<Map<String, Object>>> batch(@Valid @RequestBody ReviewBo bo) {
        return R.ok(reviewService.batch(bo));
    }
}
