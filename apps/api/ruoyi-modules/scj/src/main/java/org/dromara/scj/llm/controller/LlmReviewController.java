package org.dromara.scj.llm.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.domain.ScjLlmReview;
import org.dromara.scj.llm.service.LlmReviewService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

/**
 * 主观题评阅台：LLM 建议 + 人工终审。
 */
    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/llm")
@RequiredArgsConstructor
public class LlmReviewController {

    private final LlmReviewService reviewService;
    private final ActivityService activityService;
    private final LlmProperties properties;
    private final UserService userService;

    /** 当前评阅后端配置，供前端如实标注"建议来自本地启发式/本地模型/云端" */
    @GetMapping("/config")
    public R<Map<String, Object>> config() {
        return R.ok(Map.of(
            "enabled", properties.isEnabled(),
            "provider", properties.getProvider(),
            "model", properties.getModel(),
            "allowRemote", properties.isAllowRemote(),
            "confidenceThreshold", properties.getConfidenceThreshold(),
            "sources", List.of("local", "platform", "byok")));
    }

    @SaCheckPermission("scj:grade:publish")
    @Log(title = "LLM 评阅", businessType = BusinessType.INSERT)
    @PostMapping("/review")
    public R<ScjLlmReview> review(@RequestBody Map<String, Object> body) {
        ScjActivity activity = requireTeacher(Long.valueOf(String.valueOf(body.get("activityId"))));
        Long problemId = Long.valueOf(String.valueOf(body.get("problemId")));
        Long userId = Long.valueOf(String.valueOf(body.get("userId")));
        return R.ok(withNickname(reviewService.review(activity, problemId, userId, options(body))));
    }

    @SaCheckPermission("scj:grade:publish")
    @Log(title = "LLM 批量评阅", businessType = BusinessType.INSERT)
    @PostMapping("/review/batch")
    public R<Integer> reviewBatch(@RequestBody Map<String, Object> body) {
        ScjActivity activity = requireTeacher(Long.valueOf(String.valueOf(body.get("activityId"))));
        Long problemId = Long.valueOf(String.valueOf(body.get("problemId")));
        return R.ok(reviewService.reviewBatch(activity, problemId, options(body)));
    }

    @SaCheckPermission("scj:activity:list")
    @GetMapping("/review/list")
    public R<List<ScjLlmReview>> list(@RequestParam Long activityId, @RequestParam(required = false) Long problemId) {
        requireTeacher(activityId);
        List<ScjLlmReview> rows = reviewService.listByProblem(activityId, problemId);
        rows.forEach(this::withNickname);
        return R.ok(rows);
    }

    @SaCheckPermission("scj:grade:publish")
    @Log(title = "评阅终审", businessType = BusinessType.UPDATE)
    @PostMapping("/decide")
    public R<Void> decide(@RequestBody Map<String, Object> body) {
        Long reviewId = Long.valueOf(String.valueOf(body.get("reviewId")));
        String decision = String.valueOf(body.get("decision"));
        BigDecimal score = body.get("finalScore") == null ? null : new BigDecimal(String.valueOf(body.get("finalScore")));
        ScjLlmReview review = reviewService.getById(reviewId);
        requireTeacher(review.getActivityId());
        reviewService.decide(reviewId, decision, score, body.get("comment") == null ? null : String.valueOf(body.get("comment")));
        return R.ok();
    }

    private LlmReviewService.Options options(Map<String, Object> body) {
        return new LlmReviewService.Options(
            body.get("source") == null ? "local" : String.valueOf(body.get("source")),
            body.get("modelId") == null ? null : Long.valueOf(String.valueOf(body.get("modelId"))),
            body.get("credentialId") == null ? null : Long.valueOf(String.valueOf(body.get("credentialId"))));
    }

    private ScjActivity requireTeacher(Long activityId) {
        ScjActivity activity = activityService.getById(activityId);
        activityService.requireTeacher(activity);
        return activity;
    }

    private ScjLlmReview withNickname(ScjLlmReview review) {
        if (review != null) {
            review.setNickName(userService.selectNicknameById(review.getUserId()));
        }
        return review;
    }
}
