package org.dromara.scj.llm.service;

import java.util.regex.Pattern;

/**
 * 脱敏（spec §8 L-01/L-06）：异常信息在落库与打日志之前必须过这一层。
 *
 * <p>三种命中形态：OpenAI 风格的 {@code sk-} 前缀、{@code Authorization: Bearer} 后的 token、
 * 以及调用方已知的明文 KEY（解密后用于请求的那把，上游报错时常原样回显）。
 */
public final class SecretMask {

    /** 台账 error 列的可见上限；上游 502 时可能回整页 HTML */
    public static final int MAX_LENGTH = 512;

    private static final Pattern SK_TOKEN = Pattern.compile("sk-[A-Za-z0-9_-]{8,}");
    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/-]{6,}=*");

    private SecretMask() {
    }

    public static String mask(String text) {
        return mask(text, null);
    }

    public static String mask(String text, String explicitSecret) {
        if (text == null) {
            return null;
        }
        String out = text;
        if (explicitSecret != null && !explicitSecret.isEmpty()) {
            out = out.replace(explicitSecret, "***");
        }
        out = SK_TOKEN.matcher(out).replaceAll("sk-***");
        out = BEARER.matcher(out).replaceAll("$1***");
        if (out.length() > MAX_LENGTH) {
            out = out.substring(0, MAX_LENGTH);
        }
        return out;
    }
}
