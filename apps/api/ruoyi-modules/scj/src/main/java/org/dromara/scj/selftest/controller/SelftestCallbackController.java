package org.dromara.scj.selftest.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.scj.selftest.service.SelftestService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 自测结果的内部回调，独立于正式评测回调与样例回调。
 *
 * <p>三条通道各自一个地址，是为了让"路由错了"表现为显式失败而不是静默串数据：
 * 若自测结果被投进提交回调，那段逻辑会按 activity_id 去取分值折算，写进不相干的提交上。
 */
@SaIgnore
@RestController
@RequestMapping("/scj/judge")
@RequiredArgsConstructor
public class SelftestCallbackController {

    private final SelftestService selftestService;

    @PostMapping("/selftest-callback")
    public R<Void> selftestCallback(@RequestHeader(value = "X-SCJ-Judge-Token", required = false) String token,
                                     @RequestBody Map<String, Object> body) {
        selftestService.writeResult(token, body);
        return R.ok();
    }
}
