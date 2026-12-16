package org.dromara.test;

import org.dromara.scj.llm.service.SecretMask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("L-01/L-06 脱敏：异常信息落库与日志前必须过滤 KEY")
public class SecretMaskTest {

    @Test
    @DisplayName("sk- 开头的长串被替换")
    public void openAiKeyMasked() {
        String out = SecretMask.mask("401 Unauthorized: sk-AbCdEf1234567890 rejected");
        assertFalse(out.contains("AbCdEf1234567890"), out);
        assertTrue(out.contains("sk-***"), out);
    }

    @Test
    @DisplayName("sk- 后不足 8 位不当成 KEY，避免把普通单词打码")
    public void shortSkPrefixLeftAlone() {
        assertEquals("sk-1 is a label", SecretMask.mask("sk-1 is a label"));
    }

    @Test
    @DisplayName("Authorization: Bearer 后面的 token 被替换")
    public void bearerTokenMasked() {
        String out = SecretMask.mask("header Authorization: Bearer abc.def-ghi_123 sent");
        assertFalse(out.contains("abc.def-ghi_123"), out);
        assertTrue(out.contains("Bearer ***"), out);
    }

    @Test
    @DisplayName("已知明文片段（解密后的 KEY）单独传入也要抹掉")
    public void explicitSecretMasked() {
        String key = "plain-key-9f8e7d6c5b4a";
        String out = SecretMask.mask("upstream said: key " + key + " is invalid", key);
        assertFalse(out.contains(key), out);
        assertTrue(out.contains("***"), out);
    }

    @Test
    @DisplayName("没有秘密的文本原样返回")
    public void plainTextUnchanged() {
        assertEquals("connection refused", SecretMask.mask("connection refused"));
        assertEquals("connection refused", SecretMask.mask("connection refused", null));
    }

    @Test
    @DisplayName("null 与空串安全")
    public void nullSafe() {
        assertNull(SecretMask.mask(null));
        assertNull(SecretMask.mask(null, "sk-whatever-12345678"));
        assertEquals("", SecretMask.mask("", ""));
    }

    @Test
    @DisplayName("超长错误信息按上限截断，防止把上游整段 HTML 写进台账")
    public void longTextTruncated() {
        String out = SecretMask.mask("x".repeat(5000));
        assertTrue(out.length() <= SecretMask.MAX_LENGTH, "len=" + out.length());
    }
}
