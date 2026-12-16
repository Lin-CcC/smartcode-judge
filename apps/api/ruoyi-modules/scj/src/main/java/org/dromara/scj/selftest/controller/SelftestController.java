package org.dromara.scj.selftest.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;
import org.dromara.scj.selftest.domain.SelftestBo;
import org.dromara.scj.selftest.domain.vo.SelftestRunVo;
import org.dromara.scj.selftest.service.SelftestService;
import org.dromara.scj.selftest.service.SelftestStore;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 非计分自测的发起与回看。
 *
 * <p>教师在这里发起全量自测；学生仍从答题页「运行样例」进入（{@code /scj/submission/sample}），
 * 两者结果落同一张 {@code scj_selftest_run} 表，只是学生发起的记录只能由本人查看。
 */
@Validated
@SaCheckLogin
@RestController
@RequiredArgsConstructor
public class SelftestController {

    private final SelftestService selftestService;
    private final SelftestStore selftestStore;

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @PostMapping("/scj/problem/{id}/selftest")
    public R<Long> runByTeacher(@PathVariable Long id, @RequestBody SelftestBo bo) {
        return R.ok(selftestService.startByTeacher(id, bo.getLanguage(), bo.getSourceCode()));
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/scj/problem/{id}/selftest/latest")
    public R<Map<String, Object>> latest(@PathVariable Long id) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("run", selftestService.latestTeacherRun(id));
        body.put("passed", selftestStore.hasPassedSinceChange(id));
        return R.ok(body);
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/scj/selftest/{runId}")
    public R<SelftestRunVo> detail(@PathVariable Long runId) {
        return R.ok(selftestService.detailForViewer(runId));
    }
}
