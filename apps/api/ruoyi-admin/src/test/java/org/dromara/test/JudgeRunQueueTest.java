package org.dromara.test;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.scj.common.JudgeRunQueue;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 非计分自测的入队载荷：学生「运行样例」与教师「全量自测」共用这一个构造器。
 *
 * <p>键名必须逐字一致——Worker 只认 {@code id/input/expected}，
 * 任何一边写歪都会在运行期静默跑 0 个用例。队列键、kind、runId 字段名由调用方传入。
 */
@Tag("dev")
@DisplayName("自测入队：载荷键名逐字一致，队列与 runId 字段名由调用方传入")
public class JudgeRunQueueTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ListOperations<String, String> listOps = mock(ListOperations.class);
    private final JudgeRunQueue queue = new JudgeRunQueue(redisTemplate);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(redisTemplate.opsForList()).thenReturn(listOps);
    }

    @Test
    @DisplayName("用例键名只认 id/input/expected，空输入落空串，不带分值")
    void casePayloadShape() {
        queue.push(new JudgeRunQueue.Run(
            "scj:judge:selftest:queue", "selftest", "selftestRunId", "42",
            "python", "print(1)", 1000, 256,
            List.of(problemCase(1L, "1 2\n", "3\n"), problemCase(2L, null, "18\n"))));

        JSONObject body = pushed("scj:judge:selftest:queue");
        assertEquals("selftest", body.getStr("kind"));
        assertEquals("42", body.getStr("selftestRunId"));
        assertEquals("python", body.getStr("language"));
        assertEquals("print(1)", body.getStr("sourceCode"));
        assertEquals(1000, body.getInt("timeLimitMs"));
        assertEquals(256, body.getInt("memoryLimitMb"));

        JSONArray cases = body.getJSONArray("cases");
        assertEquals(2, cases.size());
        JSONObject first = cases.getJSONObject(0);
        assertEquals(1L, first.getLong("id"));
        assertEquals("1 2\n", first.getStr("input"));
        assertEquals("3\n", first.getStr("expected"));
        // Worker 只认 id/input/expected；分值不参与自测，下发它只会让两边的载荷漂移
        assertFalse(first.containsKey("score"));
        // 空输入必须落成空串：null 会让 Worker 的 item.get("input") or "" 之外的路径写出 "None"
        assertEquals("", cases.getJSONObject(1).getStr("input"));
    }

    @Test
    @DisplayName("队列键、kind 与 runId 字段名原样透传，不夹带另一套 runId 键")
    void customIdentityPassthrough() {
        queue.push(new JudgeRunQueue.Run(
            "custom:probe:queue", "probe", "probeRunId", "abc-123",
            "java", "class Main{}", 2000, 512,
            List.of(problemCase(7L, "5 6\n", "11\n"))));

        JSONObject body = pushed("custom:probe:queue");
        assertEquals("probe", body.getStr("kind"));
        assertEquals("abc-123", body.getStr("probeRunId"));
        assertEquals("java", body.getStr("language"));
        assertEquals(1, body.getJSONArray("cases").size());
        // 另一套 runId 键不得同时出现，否则回调侧分不清两次运行
        assertFalse(body.containsKey("selftestRunId"));
        assertFalse(body.containsKey("sampleRunId"));
    }

    @SuppressWarnings("unchecked")
    private JSONObject pushed(String queueKey) {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(listOps).leftPush(eq(queueKey), payload.capture());
        return JSONUtil.parseObj(payload.getValue());
    }

    private ScjProblemCase problemCase(Long id, String input, String expected) {
        ScjProblemCase item = new ScjProblemCase();
        item.setId(id);
        item.setInputData(input);
        item.setExpectedOutput(expected);
        return item;
    }
}
