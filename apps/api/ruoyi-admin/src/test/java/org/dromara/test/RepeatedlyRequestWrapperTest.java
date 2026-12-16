package org.dromara.test;

import org.dromara.common.web.filter.RepeatedlyRequestWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("请求体重放包装器：缓存体按 UTF-8 读回")
public class RepeatedlyRequestWrapperTest {

    @Test
    @DisplayName("中文紧邻转义引号时 getReader 仍与原始 JSON 逐字相同")
    public void readerKeepsOriginalUtf8Json() throws Exception {
        // 真实触发场景：answerJson/rubricJson 以字符串形式内嵌 JSON，中文与 \" 相邻
        String json = "{\"title\":\"LLM 主观\",\"rubricJson\":\"[{\\\"name\\\":\\\"正确性\\\",\\\"max\\\":10}]\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/scj/problem");
        request.setContentType("application/json");
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        RepeatedlyRequestWrapper wrapper = new RepeatedlyRequestWrapper(request, response);
        String readBack;
        try (BufferedReader reader = wrapper.getReader()) {
            readBack = reader.lines().collect(Collectors.joining("\n"));
        }

        assertEquals(json, readBack);
    }
}
