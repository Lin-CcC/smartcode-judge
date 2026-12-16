package org.dromara.test;

import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.config.LlmSecretCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("KEY 落库加密（L-02）：AES/GCM、口令缺失即失败、坏密文不得当明文用")
public class LlmSecretCodecTest {

    private static LlmSecretCodec codec(String secret) {
        LlmProperties properties = new LlmProperties();
        properties.setEncryptKey(secret);
        return new LlmSecretCodec(properties);
    }

    @Test
    @DisplayName("加解密往返一致")
    public void roundTrip() {
        LlmSecretCodec codec = codec("unit-test-secret");
        String plain = "sk-1234567890abcdef";
        assertEquals(plain, codec.decrypt(codec.encrypt(plain)));
    }

    @Test
    @DisplayName("密文不含明文，且同一明文两次加密结果不同（随机 IV）")
    public void randomizedCiphertext() {
        LlmSecretCodec codec = codec("unit-test-secret");
        String plain = "sk-1234567890abcdef";
        String a = codec.encrypt(plain);
        String b = codec.encrypt(plain);
        assertFalse(a.contains(plain));
        assertNotEquals(a, b);
    }

    @Test
    @DisplayName("换口令解不开，且抛异常而不是返回垃圾")
    public void wrongKeyFailsClosed() {
        String cipherText = codec("first-secret").encrypt("sk-abcdef12345678");
        assertThrows(IllegalStateException.class, () -> codec("second-secret").decrypt(cipherText));
    }

    @Test
    @DisplayName("密文被篡改一个字节即解密失败")
    public void tamperedCiphertextFails() {
        LlmSecretCodec codec = codec("unit-test-secret");
        String cipherText = codec.encrypt("sk-abcdef12345678");
        char[] chars = cipherText.toCharArray();
        chars[chars.length - 2] = chars[chars.length - 2] == 'A' ? 'B' : 'A';
        assertThrows(IllegalStateException.class, () -> codec.decrypt(new String(chars)));
    }

    @Test
    @DisplayName("口令为空时构造即失败（fail-closed，宁可起不来也不存明文）")
    public void blankSecretFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> codec(""));
        assertThrows(IllegalStateException.class, () -> codec("   "));
    }

    @Test
    @DisplayName("末 4 位提取：短于 4 位原样，null 变空串")
    public void tail() {
        assertEquals("cdef", LlmSecretCodec.tailOf("sk-1234567890abcdef"));
        assertEquals("abc", LlmSecretCodec.tailOf("abc"));
        assertTrue(LlmSecretCodec.tailOf(null).isEmpty());
    }
}
