package org.dromara.scj.common;

import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 非计分自测的入队器：学生「运行样例」与教师「全量自测」共用一份载荷构造。
 *
 * <p>两边只差三处：队列键、kind、runId 的字段名。其余键名必须逐字一致——
 * Worker 只认 {@code id/input/expected}，任何一边写歪都会静默跑 0 个用例。
 *
 * <p>自测走独立队列：学生的样例试跑与教师的全量验证互不阻塞，也不拖慢正式判题。
 */
@Component
@RequiredArgsConstructor
public class JudgeRunQueue {

    private final StringRedisTemplate redisTemplate;

    /**
     * @param runIdField 回调回显的字段名：{@code sampleRunId}（32 位 hex）或 {@code selftestRunId}（落表自增 id）。
     *                   刻意不共用一个字段名，避免回调侧把两套 runId 语义混在同一个键上。
     */
    public record Run(String queueKey, String kind, String runIdField, String runId,
                      String language, String sourceCode,
                      Integer timeLimitMs, Integer memoryLimitMb,
                      List<ScjProblemCase> cases) {
    }

    public void push(Run run) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", run.kind());
        payload.put(run.runIdField(), run.runId());
        payload.put("language", run.language());
        payload.put("sourceCode", run.sourceCode());
        payload.put("timeLimitMs", run.timeLimitMs());
        payload.put("memoryLimitMb", run.memoryLimitMb());
        List<Map<String, Object>> casePayload = new ArrayList<>();
        for (ScjProblemCase item : run.cases()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getId());
            row.put("input", item.getInputData() == null ? "" : item.getInputData());
            row.put("expected", item.getExpectedOutput());
            casePayload.add(row);
        }
        payload.put("cases", casePayload);
        redisTemplate.opsForList().leftPush(run.queueKey(), JSONUtil.toJsonStr(payload));
    }
}
