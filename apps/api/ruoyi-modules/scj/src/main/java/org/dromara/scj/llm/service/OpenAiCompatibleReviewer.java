package org.dromara.scj.llm.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.problem.domain.ScjProblem;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 旧配置 {@code scj.llm.provider=openai} 的直连评阅器（保留兼容，不再作为主路径）。
 *
 * <p>M1 起评阅台选择 {@code platform/byok} 时统一走 {@link LlmGateway}；此类只在管理员
 * 用配置文件指定了单一端点、且未使用目录与凭证的场景下生效。
 * 安全边界保持不变：{@code scj.llm.allow-remote=false}（默认）时只允许回环或内网地址。
 */
@Slf4j
@Service
public class OpenAiCompatibleReviewer implements LlmReviewer {

    @Override
    public boolean supports(String provider) {
        return "openai".equalsIgnoreCase(provider);
    }

    @Override
    public ReviewSuggestion review(ScjProblem problem, String studentAnswer, LlmProperties properties) {
        ReviewSuggestion suggestion = new ReviewSuggestion();
        suggestion.setProvider("openai");
        suggestion.setModel(properties.getModel());
        if (!properties.isAllowRemote() && !endpointAllowed(properties.getBaseUrl())) {
            suggestion.setStatus("failed");
            suggestion.setErrorCode("remote_blocked");
            suggestion.setConfidence(BigDecimal.ZERO);
            suggestion.setComment("目标地址不是本机/内网，已按数据不出校策略拒绝发送。");
            return suggestion;
        }
        long begin = System.currentTimeMillis();
        try {
            HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMs())).build();
            String body = LlmPayload.chatBody(properties.getModel(), ReviewPrompts.system(),
                ReviewPrompts.user(problem, studentAnswer), properties.getTemperature(), properties.getMaxTokens());
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(trimSlash(properties.getBaseUrl()) + "/chat/completions"))
                .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
            if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
                builder.header("Authorization", "Bearer " + properties.getApiKey());
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int latencyMs = (int) (System.currentTimeMillis() - begin);
            if (response.statusCode() / 100 != 2) {
                suggestion.setStatus("failed");
                suggestion.setErrorCode("http_" + response.statusCode());
                suggestion.setConfidence(BigDecimal.ZERO);
                suggestion.setLatencyMs(latencyMs);
                return suggestion;
            }
            JSONObject root = JSONUtil.parseObj(response.body());
            Integer tokenIn = root.getByPath("usage.prompt_tokens") == null ? null
                : ((Number) root.getByPath("usage.prompt_tokens")).intValue();
            Integer tokenOut = root.getByPath("usage.completion_tokens") == null ? null
                : ((Number) root.getByPath("usage.completion_tokens")).intValue();
            String content = (String) root.getByPath("choices.0.message.content");
            return ReviewParser.parse(problem, content, "openai", properties.getModel(), latencyMs, tokenIn, tokenOut);
        } catch (Exception e) {
            log.warn("LLM 评阅调用失败：{}", e.getMessage());
            suggestion.setStatus("failed");
            suggestion.setErrorCode(e.getClass().getSimpleName());
            suggestion.setConfidence(BigDecimal.ZERO);
            suggestion.setLatencyMs((int) (System.currentTimeMillis() - begin));
            return suggestion;
        }
    }

    /** 数据不出校：仅允许回环与内网地址 */
    boolean endpointAllowed(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            String host = uri.getHost();
            if (host == null) {
                return false;
            }
            String lower = host.toLowerCase();
            if (lower.startsWith("[") && lower.endsWith("]")) {
                lower = lower.substring(1, lower.length() - 1);
            }
            if (lower.equals("localhost") || lower.equals("host.docker.internal")) {
                return true;
            }
            return isPrivateIpv4(lower) || lower.equals("::1") || lower.equals("0:0:0:0:0:0:0:1");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 只认字面量私网 IPv4。不做 DNS 解析——解析后再判断会被 DNS rebinding 绕过，
     * 主机名一律拒绝（本地模型请直接填 IP 或 localhost）。
     */
    private boolean isPrivateIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 3) {
                return false;
            }
            for (int j = 0; j < parts[i].length(); j++) {
                if (!Character.isDigit(parts[i].charAt(j))) {
                    return false;
                }
            }
            octets[i] = Integer.parseInt(parts[i]);
            if (octets[i] > 255) {
                return false;
            }
        }
        int a = octets[0];
        int b = octets[1];
        return a == 127
            || a == 10
            || (a == 192 && b == 168)
            || (a == 172 && b >= 16 && b <= 31);
    }

    private String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
