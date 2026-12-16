package org.dromara.scj.answer.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.service.AnswerService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 作答保存与查询（客观题即时判分、主观题/程序题草稿）。
 */
    @ScjPortal({Portal.STUDENT})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/answer")
@RequiredArgsConstructor
public class AnswerController {

    private final AnswerService answerService;
    private final ActivityService activityService;

    @PostMapping
    public R<ScjAnswer> save(@RequestBody Map<String, Object> body) {
        Long attemptId = Long.valueOf(String.valueOf(body.get("attemptId")));
        Long problemId = Long.valueOf(String.valueOf(body.get("problemId")));
        String payload = body.get("payload") == null ? null : String.valueOf(body.get("payload"));
        return R.ok(answerService.save(attemptId, problemId, payload));
    }

    @GetMapping("/my")
    public R<List<ScjAnswer>> my(@RequestParam Long attemptId) {
        return R.ok(answerService.listByAttempt(attemptId));
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:activity:list")
    @GetMapping("/review")
    public R<List<ScjAnswer>> review(@RequestParam Long activityId, @RequestParam(required = false) Long problemId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return R.ok(answerService.listForReview(activityId, problemId));
    }
}
