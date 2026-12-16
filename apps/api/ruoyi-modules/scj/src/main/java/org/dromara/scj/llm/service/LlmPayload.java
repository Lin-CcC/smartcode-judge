package org.dromara.scj.llm.service;

import cn.hutool.json.JSONUtil;
import org.dromara.common.core.utils.StringUtils;

/**
 * OpenAI 兼容请求体拼装。用 JSON 库序列化而不是字符串拼接——
 * 学生作答里出现引号、反斜杠或换行时必须原样进入 content，不能把 JSON 拼坏。
 */
public final class LlmPayload {

    private LlmPayload() {
    }

    public static String chatBody(String model, String system, String user, double temperature, int maxTokens) {
        var messages = JSONUtil.createArray();
        if (StringUtils.isNotBlank(system)) {
            messages.put(JSONUtil.createObj().set("role", "system").set("content", system));
        }
        messages.put(JSONUtil.createObj().set("role", "user").set("content", user == null ? "" : user));
        return JSONUtil.createObj()
            .set("model", model == null ? "" : model)
            .set("temperature", temperature)
            .set("max_tokens", Math.max(1, maxTokens))
            .set("messages", messages)
            .toString();
    }
}
