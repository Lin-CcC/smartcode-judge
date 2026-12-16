package org.dromara.scj.judge.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.scj.judge.domain.JudgeResourcesVo;
import org.dromara.scj.judge.support.JudgeResourceRules;
import org.dromara.scj.judge.support.QueueDepth;
import org.dromara.scj.judge.support.WorkerHeartbeat;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.List;

/**
 * 管理端评测资源只读取数：心跳来自 Redis，积压来自队列长度，卡住任务来自自测表。
 *
 * <p>三项都必须是"读不到就说读不到"：心跳键缺失返回 missing，不拿 0 秒冒充在线。
 */
@Service
@RequiredArgsConstructor
public class AdminJudgeResourceService {

    private final StringRedisTemplate redisTemplate;
    private final SelftestRunMapper runMapper;

    @Value("${scj.judge.heartbeat-key:scj:judge:worker:heartbeat}")
    private String heartbeatKey;

    @Value("${scj.judge.queue-key:scj:judge:queue}")
    private String judgeQueueKey;

    @Value("${scj.judge.selftest-queue-key:scj:judge:selftest:queue}")
    private String selftestQueueKey;

    public JudgeResourcesVo resources() {
        List<QueueDepth> queues = List.of(
            new QueueDepth(judgeQueueKey, "正式评测", depth(judgeQueueKey)),
            new QueueDepth(selftestQueueKey, "非计分自测", depth(selftestQueueKey)));
        return JudgeResourceRules.evaluate(readHeartbeat(), System.currentTimeMillis(), queues, countStale());
    }

    private int depth(String key) {
        Long size = redisTemplate.opsForList().size(key);
        return size == null ? 0 : size.intValue();
    }

    private WorkerHeartbeat readHeartbeat() {
        String raw = redisTemplate.opsForValue().get(heartbeatKey);
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        try {
            JSONObject body = JSONUtil.parseObj(raw);
            Long at = body.getLong("ts");
            if (at == null) {
                return null;
            }
            return new WorkerHeartbeat(at, body.getLong("pid"), body.getStr("host"), body.getStr("startedAt"));
        } catch (Exception e) {
            // 坏心跳等同于没有心跳：宁可报 missing，也不让一条坏 JSON 把整个卡片打成 500
            return null;
        }
    }

    private int countStale() {
        Date cutoff = new Date(System.currentTimeMillis() - JudgeResourceRules.STALE_SECONDS * 1000L);
        Long count = runMapper.selectCount(Wrappers.lambdaQuery(ScjSelftestRun.class)
            .in(ScjSelftestRun::getStatus, "queued", "running")
            .lt(ScjSelftestRun::getCreateTime, cutoff));
        return count == null ? 0 : count.intValue();
    }
}
