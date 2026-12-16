package org.dromara.scj.activity.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.activity.domain.ActivitySaveBo;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/activity")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    @GetMapping("/list")
    @SaCheckPermission("scj:activity:list")
    public TableDataInfo<ScjActivity> list(ScjActivity query, PageQuery pageQuery) {
        return activityService.list(query, pageQuery);
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/my")
    public R<List<org.dromara.scj.activity.domain.vo.MyActivityVo>> my() {
        return R.ok(activityService.myActivitiesWithPhase());
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}")
    public R<ScjActivity> get(@PathVariable Long id) {
        ScjActivity activity = activityService.getById(id);
        activityService.requireVisible(activity);
        activityService.fillClassIds(List.of(activity));
        return R.ok(activity);
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}/problems")
    public R<List<ScjActivityProblem>> problems(@PathVariable Long id) {
        activityService.requireVisible(activityService.getById(id));
        return R.ok(activityService.problems(id));
    }

    /**
     * 某题在本活动下的有效语言集。
     *
     * <p>前端要拿它渲染语言下拉框，但绝不自己算交集：判据只在 LanguagePolicy 一处，
     * 复制一份到 TS 迟早和后端不一致——那时学生看到能选、提交却被拒，正是最难查的那类缺陷。
     */
    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}/problems/{problemId}/languages")
    public R<List<String>> allowedLanguages(@PathVariable Long id, @PathVariable Long problemId) {
        ScjActivity activity = activityService.getById(id);
        activityService.requireVisible(activity);
        return R.ok(activityService.allowedLanguages(activity, problemId));
    }

    @SaCheckPermission("scj:activity:edit")
    @Log(title = "活动", businessType = BusinessType.INSERT)
    @PostMapping
    public R<Long> add(@RequestBody ActivitySaveBo bo) {
        return R.ok(activityService.create(bo));
    }

    @SaCheckPermission("scj:activity:edit")
    @Log(title = "活动", businessType = BusinessType.UPDATE)
    @PutMapping
    public R<Void> edit(@RequestBody ActivitySaveBo bo) {
        activityService.update(bo);
        return R.ok();
    }

    @SaCheckPermission("scj:activity:edit")
    @Log(title = "活动", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/publish")
    public R<Void> publish(@PathVariable Long id) {
        activityService.publish(id);
        return R.ok();
    }

    @SaCheckPermission("scj:activity:edit")
    @Log(title = "活动", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/close")
    public R<Void> close(@PathVariable Long id) {
        activityService.close(id);
        return R.ok();
    }

    @SaCheckPermission("scj:activity:edit")
    @Log(title = "活动", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id) {
        activityService.delete(id);
        return R.ok();
    }

    @ScjPortal({Portal.STUDENT})
    @Log(title = "开始作答", businessType = BusinessType.INSERT)
    @PostMapping("/{id}/start")
    public R<ScjAttempt> start(@PathVariable Long id) {
        return R.ok(activityService.start(id));
    }

    @ScjPortal({Portal.STUDENT})
    @GetMapping("/{id}/my-attempt")
    public R<ScjAttempt> myAttempt(@PathVariable Long id) {
        return R.ok(activityService.myAttempt(id));
    }

    @ScjPortal({Portal.STUDENT})
    @Log(title = "交卷", businessType = BusinessType.UPDATE)
    @PostMapping("/attempt/{attemptId}/submit")
    public R<ScjAttempt> submit(@PathVariable Long attemptId) {
        return R.ok(activityService.submit(attemptId));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/attempt/{attemptId}")
    public R<ScjAttempt> attempt(@PathVariable Long attemptId) {
        ScjAttempt attempt = activityService.getAttempt(attemptId);
        if (!LoginHelper.isSuperAdmin() && !LoginHelper.getUserId().equals(attempt.getUserId())) {
            throw new ServiceException("无权查看该作答");
        }
        return R.ok(attempt);
    }
}
