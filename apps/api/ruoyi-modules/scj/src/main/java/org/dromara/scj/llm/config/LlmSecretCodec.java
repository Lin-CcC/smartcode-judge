package org.dromara.scj.llm.config;

import org.dromara.common.core.utils.StringUtils;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * LLM KEY 的落库加密（spec §8 L-02）：AES/GCM，随机 12 字节 IV 前置，Base64 存储。
 *
 * <p>没有走框架的 {@code @EncryptField}：它的 password 是注解字面量，解析不了 {@code ${ENV}}，
 * 而且依赖全局 {@code mybatis-encryptor.enable}，一处开启会把整个库的实体都带上。
 * 这里用独立组件，口令缺失直接启动失败（fail-closed），语义与 spec 一致。
 */
@Component
public class LlmSecretCodec {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    public LlmSecretCodec(LlmProperties properties) {
        String secret = properties.getEncryptKey();
        if (StringUtils.isBlank(secret)) {
            throw new IllegalStateException("scj.llm.encrypt-key 未配置：拒绝以明文保存 LLM KEY（spec L-02）");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(digest, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("LLM KEY 加密器初始化失败", e);
        }
    }

    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(cipherText, 0, out, iv.length, cipherText.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("LLM KEY 加密失败", e);
        }
    }

    /** 解密失败一律抛异常，绝不退化为"当明文用"——那会把坏密文当成 KEY 发出去 */
    public String decrypt(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        try {
            byte[] all = Base64.getDecoder().decode(encoded);
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(all, 0, iv, 0, IV_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("LLM KEY 解密失败（密文损坏或加密口令已变更）", e);
        }
    }

    public static String tailOf(String plainKey) {
        if (plainKey == null) {
            return "";
        }
        String trimmed = plainKey.trim();
        return trimmed.length() <= 4 ? trimmed : trimmed.substring(trimmed.length() - 4);
    }
}
