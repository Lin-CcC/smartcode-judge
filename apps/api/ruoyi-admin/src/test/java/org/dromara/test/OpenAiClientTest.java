package org.dromara.test;

import com.sun.net.httpserver.HttpServer;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.service.OpenAiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("OpenAI 兼容客户端：重试一次、超时归一、错误信息脱敏")
public class OpenAiClientTest {

    private static final String SECRET = "sk-live-abcdef1234567890";

    private HttpServer server;
    private String baseUrl;
    private LlmProperties properties;

    @BeforeEach
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        properties = new LlmProperties();
        properties.setTimeoutMs(400);
    }

    @AfterEach
    public void tearDown() {
        server.stop(0);
    }

    private void respond(int status, String body) {
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @Test
    @DisplayName("2xx 直接成功并回传响应体")
    public void success() {
        respond(200, "{\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":5}}");
        OpenAiClient.Result result = new OpenAiClient(properties).post(baseUrl, SECRET, "{}");
        assertTrue(result.ok());
        assertEquals(200, result.status());
        assertTrue(result.body().contains("prompt_tokens"));
        assertTrue(result.latencyMs() >= 0);
    }

    @Test
    @DisplayName("401 不重试，错误信息里不得出现 KEY")
    public void unauthorizedAndMasked() {
        respond(401, "Unauthorized: Invalid API key " + SECRET);
        OpenAiClient client = new OpenAiClient(properties);
        OpenAiClient.Result result = client.post(baseUrl, SECRET, "{}");
        assertFalse(result.ok());
        assertEquals(401, result.status());
        assertEquals("upstream_error", result.errorCode());
        assertFalse(result.errorMessage().contains(SECRET), result.errorMessage());
        assertTrue(result.errorMessage().contains("***"), result.errorMessage());
    }

    @Test
    @DisplayName("429 重试一次后成功")
    public void retryOn429ThenSuccess() {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            int n = calls.incrementAndGet();
            byte[] bytes = (n == 1 ? "{\"error\":\"rate limited\"}" : "{\"ok\":true}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(n == 1 ? 429 : 200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        OpenAiClient.Result result = new OpenAiClient(properties).post(baseUrl, SECRET, "{}");
        assertTrue(result.ok());
        assertEquals(2, calls.get());
    }

    @Test
    @DisplayName("500 重试一次仍失败即返回 error")
    public void retryOnceThenFail() {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            byte[] bytes = "{\"error\":\"boom\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        OpenAiClient.Result result = new OpenAiClient(properties).post(baseUrl, SECRET, "{}");
        assertFalse(result.ok());
        assertEquals(2, calls.get());
        assertEquals("upstream_error", result.errorCode());
    }

    @Test
    @DisplayName("超时归一成 timeout，不把异常堆栈写进台账")
    public void timeoutNormalized() {
        server.createContext("/v1/chat/completions", exchange -> {
            try {
                Thread.sleep(1200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        OpenAiClient.Result result = new OpenAiClient(properties).post(baseUrl, SECRET, "{}");
        assertFalse(result.ok());
        assertEquals("timeout", result.errorCode());
    }

    @Test
    @DisplayName("401/403 视为端点可达但要求鉴权（探活据此判 passed）")
    public void authRequiredDetection() {
        assertTrue(OpenAiClient.authRequired(401));
        assertTrue(OpenAiClient.authRequired(403));
        assertFalse(OpenAiClient.authRequired(200));
        assertFalse(OpenAiClient.authRequired(404));
    }

    @Test
    @DisplayName("探活请求体带目录里配置的 model 名")
    public void pingBodyCarriesModel() {
        String body = new OpenAiClient(properties).pingBody("mock-gpt");
        assertTrue(body.contains("\"model\":\"mock-gpt\""), body);
        assertTrue(body.contains("\"max_tokens\":1"), body);
    }
}
