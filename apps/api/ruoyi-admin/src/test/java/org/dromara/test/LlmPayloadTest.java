package org.dromara.test;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.scj.llm.service.LlmPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("请求体拼装：结构正确且用户文本原样保留")
public class LlmPayloadTest {

    @Test
    @DisplayName("模型、温度、输出上限与两条消息都写进请求体")
    public void bodyCarriesModelAndMessages() {
        String body = LlmPayload.chatBody("mock-gpt", "系统提示", "用户内容", 0.1, 256);
        JSONObject root = JSONUtil.parseObj(body);
        assertEquals("mock-gpt", root.getStr("model"));
        assertEquals(0.1, root.getDouble("temperature"), 1e-9);
        assertEquals(256, root.getInt("max_tokens"));
        JSONArray messages = root.getJSONArray("messages");
        assertEquals(2, messages.size());
        assertEquals("system", messages.getJSONObject(0).getStr("role"));
        assertEquals("系统提示", messages.getJSONObject(0).getStr("content"));
        assertEquals("user", messages.getJSONObject(1).getStr("role"));
        assertEquals("用户内容", messages.getJSONObject(1).getStr("content"));
    }

    @Test
    @DisplayName("引号、反斜杠、换行原样保留，不能拼坏 JSON")
    public void specialCharactersSurvive() {
        String tricky = "he said \"hi\"\\n\nline2\t\u0001";
        String body = LlmPayload.chatBody("m", "", tricky, 0.0, 1);
        JSONArray messages = JSONUtil.parseObj(body).getJSONArray("messages");
        assertEquals(1, messages.size());
        assertEquals(tricky, messages.getJSONObject(0).getStr("content"));
    }

    @Test
    @DisplayName("空系统提示不生成 system 消息")
    public void blankSystemOmitted() {
        String body = LlmPayload.chatBody("m", "  ", "只有用户", 0.0, 64);
        JSONArray messages = JSONUtil.parseObj(body).getJSONArray("messages");
        assertEquals(1, messages.size());
        assertEquals("user", messages.getJSONObject(0).getStr("role"));
    }

    @Test
    @DisplayName("输出上限为 0 时夹到 1，避免端点拒收")
    public void maxTokensFlooredToOne() {
        String body = LlmPayload.chatBody("m", "s", "u", 0.0, 0);
        assertEquals(1, JSONUtil.parseObj(body).getInt("max_tokens"));
    }
}
