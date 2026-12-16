package org.dromara.scj.submission.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.submission.service.SubmissionService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 正式评测的内部回调，使用共享令牌而非用户会话。
 *
 * <p>非计分自测（学生样例 / 教师全量）走自己的 {@code SelftestCallbackController}，
 * 两条通道的降级与重试语义不同，不挤在同一个入口。
 */
@SaIgnore
@RestController
@RequestMapping("/scj/judge")
@RequiredArgsConstructor
public class JudgeCallbackController {

    private final SubmissionService submissionService;

    @PostMapping("/callback")
    public R<Void> callback(@RequestHeader(value = "X-SCJ-Judge-Token", required = false) String token,
                            @RequestBody Map<String, Object> body) {
        submissionService.handleCallback(token, body);
        return R.ok();
    }
}
