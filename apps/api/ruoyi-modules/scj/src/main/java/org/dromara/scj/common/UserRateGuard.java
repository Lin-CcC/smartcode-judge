package org.dromara.scj.common;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.redisson.api.RateType;
import org.springframework.stereotype.Component;

/**
 * 按登录用户维度的固定窗口限流。
 *
 * <p>不用框架的 {@code @RateLimiter(limitType=DEFAULT)}：它的键是
 * {@code rate_limit:<请求URI>:}，即<b>整个接口全局共享一个令牌桶</b>，
 * 用于"每人每分钟 N 次"的场景会把整场考试卡死。这里把用户 ID 编进键，
 * 做到按人限流，同时保留全局兜底（评测队列由 Worker 数量横向扩）。
 */
@Component
public class UserRateGuard {

    public void require(String scope, int limit, int windowSeconds) {
        String key = "scj:rl:" + scope + ":" + LoginHelper.getUserId();
        long remaining = RedisUtils.rateLimiter(key, RateType.OVERALL, limit, windowSeconds);
        if (remaining == -1) {
            throw new ServiceException("rate_limited: 操作过于频繁，请 " + windowSeconds + " 秒后再试");
        }
    }
}
