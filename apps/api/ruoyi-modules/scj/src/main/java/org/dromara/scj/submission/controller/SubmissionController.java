package org.dromara.scj.submission.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.submission.domain.ScjSubmission;
import org.dromara.scj.submission.domain.ScjSubmissionCase;
import org.dromara.scj.submission.domain.vo.SubmissionDetailVo;
import org.dromara.scj.submission.domain.vo.SubmissionRowVo;
import org.dromara.scj.submission.service.SampleRunService;
import org.dromara.scj.submission.service.SubmissionService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

@ScjPortal({Portal.STUDENT})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/submission")
@RequiredArgsConstructor
public class SubmissionController {

    private final SubmissionService submissionService;
    private final SampleRunService sampleRunService;
    private final ActivityService activityService;

    /** 每个学生每分钟最多 30 次提交（按用户限流，见 UserRateGuard） */
    @PostMapping
    public R<Long> submit(@RequestBody Map<String, Object> body) {
        Long attemptId = Long.valueOf(String.valueOf(body.get("attemptId")));
        Long problemId = Long.valueOf(String.valueOf(body.get("problemId")));
        return R.ok(submissionService.create(attemptId, problemId,
            String.valueOf(body.get("language")), String.valueOf(body.get("sourceCode"))));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}")
    public R<ScjSubmission> get(@PathVariable Long id) {
        requireReadable(submissionService.getById(id));
        return R.ok(submissionService.getById(id));
    }

    /**
     * 学生端：用公开样例自测（不生成提交、不参与评分）。
     * 结果落到自测表（actorRole=student、caseScope=sample），与教师自测共用队列与回调。
     */
    @PostMapping("/sample")
    public R<Map<String, String>> sample(@RequestBody Map<String, Object> body) {
        Long attemptId = sampleId(body.get("attemptId"));
        Long problemId = sampleId(body.get("problemId"));
        String runId = sampleRunService.start(attemptId, problemId,
            sampleText(body.get("language")), sampleText(body.get("sourceCode")));
        // 不能直接 R.ok(runId)：String 会命中 ok(String msg) 重载
        return R.ok(Map.of("runId", runId));
    }

    private static Long sampleId(Object raw) {
        if (raw == null) {
            throw new ServiceException("缺少作答或题目参数");
        }
        try {
            return Long.valueOf(String.valueOf(raw));
        } catch (NumberFormatException e) {
            throw new ServiceException("参数格式不正确");
        }
    }

    private static String sampleText(Object raw) {
        return raw == null ? "" : String.valueOf(raw);
    }

    @GetMapping("/sample/{runId}")
    public R<Map<String, Object>> sampleRun(@PathVariable String runId) {
        return R.ok(sampleRunService.poll(runId));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}/cases")
    public R<List<ScjSubmissionCase>> cases(@PathVariable Long id) {
        requireReadable(submissionService.getById(id));
        return R.ok(submissionService.caseResults(id));
    }

    /**
     * 提交详情（证据页）：本人、该活动教师或管理员可读。
     */
    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}/detail")
    public R<SubmissionDetailVo> detail(@PathVariable Long id) {
        requireReadable(submissionService.getById(id));
        return R.ok(submissionService.detail(id));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/list")
    public R<List<ScjSubmission>> list(@RequestParam Long attemptId) {
        return R.ok(submissionService.listByAttempt(attemptId));
    }

    /**
     * 学生端：我的提交历史。
     */
    @GetMapping("/my")
    public TableDataInfo<SubmissionRowVo> my(@RequestParam(required = false) Long activityId, PageQuery pageQuery) {
        return submissionService.pageMine(LoginHelper.getUserId(), activityId, pageQuery);
    }

    /**
     * 教师端：按活动查全班提交，可按题目/考生过滤。
     */
    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:activity:list")
    @GetMapping("/activity/{activityId}")
    public TableDataInfo<SubmissionRowVo> byActivity(@PathVariable Long activityId,
                                                     @RequestParam(required = false) Long problemId,
                                                     @RequestParam(required = false) Long userId,
                                                     PageQuery pageQuery) {
        requireTeacher(activityId);
        return submissionService.pageByActivity(activityId, problemId, userId, pageQuery);
    }

    /**
     * 教师端：重测某份提交（新建一次评测，不改写历史）。
     */
    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:activity:edit")
    @Log(title = "提交重测", businessType = BusinessType.INSERT)
    @PostMapping("/{id}/rejudge")
    public R<Long> rejudge(@PathVariable Long id) {
        ScjSubmission submission = submissionService.getById(id);
        ScjActivity activity = requireTeacher(submission.getActivityId());
        return R.ok(submissionService.rejudge(id, activity));
    }

    private ScjActivity requireTeacher(Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return activity;
    }

    private void requireReadable(ScjSubmission submission) {
        if (LoginHelper.isSuperAdmin() || LoginHelper.getUserId().equals(submission.getUserId())) {
            return;
        }
        if (activityService.isTeacher(activityService.getById(submission.getActivityId()))) {
            return;
        }
        throw new ServiceException("无权查看该提交");
    }
}
