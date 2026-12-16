package org.dromara.scj.llm.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collection;

/**
 * 端点策略（spec §8 L-03）：互联网 zone 强制 https；校内 zone 允许 http，但主机必须在
 * {@code scj.llm.allow-insecure-hosts} 白名单内。两种 zone 一律拒绝通配地址、IPv6 链路本地
 * 与云元数据网段——即使管理员把 169.254.* 写进白名单也不行。
 *
 * <p>不读库、不读配置、不做 DNS 解析：只做字符串层面的判定，所以它可以在任何测试里直接跑。
 */
public final class EndpointPolicy {

    public enum Zone {
        INTERNET, CAMPUS
    }

    private EndpointPolicy() {
    }

    /**
     * @return 规范化后的根地址（主机小写、去掉尾部斜杠），可直接拼 {@code /chat/completions}
     * @throws IllegalArgumentException 违反策略时，消息说明原因供管理员修改
     */
    public static String validate(String baseUrl, Zone zone, Collection<String> allowInsecureHosts) {
        String raw = baseUrl == null ? "" : baseUrl.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("端点地址不能为空");
        }
        URI uri;
        try {
            uri = new URI(raw);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("端点地址格式不合法: " + e.getMessage());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        if (host.isEmpty()) {
            throw new IllegalArgumentException("端点地址缺少主机名: " + raw);
        }
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("端点只支持 http/https，收到: " + scheme);
        }
        if (isForbiddenHost(host)) {
            throw new IllegalArgumentException("端点主机被禁止（通配/链路本地/元数据地址）: " + host);
        }
        if (zone == Zone.INTERNET) {
            if (!"https".equals(scheme)) {
                throw new IllegalArgumentException("互联网模型必须使用 https: " + raw);
            }
        } else if ("http".equals(scheme) && !allowlisted(host, allowInsecureHosts)) {
            throw new IllegalArgumentException("校内 http 端点的主机必须在 allow-insecure-hosts 白名单内: " + host);
        }
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        int port = uri.getPort();
        return scheme + "://" + host + (port > 0 ? ":" + port : "") + path;
    }

    private static boolean isForbiddenHost(String host) {
        if ("0.0.0.0".equals(host) || "::".equals(host) || "[::]".equals(host)) {
            return true;
        }
        if (host.startsWith("169.254.")) {
            return true;
        }
        return host.startsWith("[fe80:") || host.startsWith("fe80:");
    }

    private static boolean allowlisted(String host, Collection<String> allowInsecureHosts) {
        if (allowInsecureHosts == null) {
            return false;
        }
        for (String allowed : allowInsecureHosts) {
            if (allowed != null && allowed.trim().toLowerCase().equals(host)) {
                return true;
            }
        }
        return false;
    }
}
