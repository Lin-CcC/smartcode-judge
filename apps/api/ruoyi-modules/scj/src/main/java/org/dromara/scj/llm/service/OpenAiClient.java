package org.dromara.scj.llm.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.scj.llm.config.LlmProperties;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * OpenAI 兼容端点调用（spec §6.1）：拼 {@code /chat/completions}、带 Bearer、超时、
 * 只对 429/5xx/网络异常重试一次，错误信息落库/返回前一律过 {@link SecretMask}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OpenAiClient {

    private final LlmProperties properties;

    public record Result(boolean ok, int status, String body, long latencyMs, String errorCode, String errorMessage) {
    }

    public Result post(String baseUrl, String apiKey, String jsonBody) {
        String url = trimSlash(baseUrl) + "/chat/completions";
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
            .build();
        long begin = System.currentTimeMillis();
        Response lastResponse = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
                if (apiKey != null && !apiKey.isBlank()) {
                    builder.header("Authorization", "Bearer " + apiKey);
                }
                HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                long ms = System.currentTimeMillis() - begin;
                if (response.statusCode() / 100 == 2) {
                    return new Result(true, response.statusCode(), response.body(), ms, null, null);
                }
                lastResponse = new Response(response.statusCode(), response.body(), ms);
                if (retryable(response.statusCode()) && attempt == 0) {
                    sleepQuietly();
                    continue;
                }
                return new Result(false, response.statusCode(), response.body(), ms,
                    "upstream_error", SecretMask.mask(response.body(), apiKey));
            } catch (HttpTimeoutException e) {
                long ms = System.currentTimeMillis() - begin;
                if (attempt == 0) {
                    sleepQuietly();
                    continue;
                }
                return new Result(false, 0, null, ms, "timeout", "请求超时（" + properties.getTimeoutMs() + "ms）");
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - begin;
                if (attempt == 0) {
                    sleepQuietly();
                    continue;
                }
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                String reason = SecretMask.mask(String.valueOf(e.getMessage()), apiKey);
                return new Result(false, 0, null, ms, "upstream_error", reason);
            }
        }
        long ms = lastResponse == null ? System.currentTimeMillis() - begin : lastResponse.latencyMs();
        int status = lastResponse == null ? 0 : lastResponse.status();
        String body = lastResponse == null ? null : lastResponse.body();
        return new Result(false, status, body, ms, "upstream_error", SecretMask.mask(body, apiKey));
    }

    /** 供探活/测试使用的最小请求体：只要 1 个 token，成本可忽略 */
    public String pingBody(String modelName) {
        return "{\"model\":" + quote(modelName) + ",\"messages\":[{\"role\":\"user\",\"content\":\"ping\"}],"
            + "\"max_tokens\":1,\"temperature\":0}";
    }

    public static boolean authRequired(int status) {
        return status == 401 || status == 403;
    }

    private static boolean retryable(int status) {
        return status == 429 || status / 100 == 5;
    }

    private static void sleepQuietly() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String trimSlash(String url) {
        String out = url == null ? "" : url.trim();
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private static String quote(String value) {
        return "\"" + (value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"")) + "\"";
    }

    private record Response(int status, String body, long latencyMs) {
    }
}
