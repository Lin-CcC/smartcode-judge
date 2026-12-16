package org.dromara.test;

import cn.hutool.crypto.SecureUtil;
import cn.hutool.crypto.asymmetric.KeyType;
import org.dromara.common.encrypt.filter.DecryptRequestBodyWrapper;
import org.dromara.common.encrypt.utils.EncryptUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("解密请求包装器：解密体按 UTF-8 读回")
public class DecryptRequestBodyWrapperTest {

    private static final String PRIVATE_KEY =
        "MIIBVAIBADANBgkqhkiG9w0BAQEFAASCAT4wggE6AgEAAkEAmc3CuPiGL/LcIIm7zryCEIbl1SPzBkr75E2VMtxegyZ1lYRD+7TZGAPkvIsBcaMs6Nsy0L78n2qh+lIZMpLH8wIDAQABAkEAk82Mhz0tlv6IVCyIcw/s3f0E+WLmtPFyR9/WtV3Y5aaejUkU60JpX4m5xNR2VaqOLTZAYjW8Wy0aXr3zYIhhQQIhAMfqR9oFdYw1J9SsNc+CrhugAvKTi0+BF6VoL6psWhvbAiEAxPPNTmrkmrXwdm/pQQu3UOQmc2vCZ5tiKpW10CgJi8kCIFGkL6utxw93Ncj4exE/gPLvKcT+1Emnoox+O9kRXss5AiAMtYLJDaLEzPrAWcZeeSgSIzbL+ecokmFKSDDcRske6QIgSMkHedwND1olF8vlKsJUGK3BcdtM8w4Xq7BpSBwsloE=";
    private static final String PUBLIC_KEY =
        "MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBAJnNwrj4hi/y3CCJu868ghCG5dUj8wZK++RNlTLcXoMmdZWEQ/u02RgD5LyLAXGjLOjbMtC+/J9qofpSGTKSx/MCAwEAAQ==";
    private static final String AES_PASSWORD = "0123456789abcdef";

    @Test
    @DisplayName("解密后的中文与转义引号原样读回")
    public void readerKeepsDecryptedUtf8Json() throws Exception {
        String json = "{\"title\":\"LLM 主观\",\"rubricJson\":\"[{\\\"name\\\":\\\"正确性\\\",\\\"max\\\":10}]\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/scj/problem");
        request.setContentType("application/json");
        // 协议：header = RSA(base64(AES 密码))，解密后先 Base64 解出密码再解 body
        request.addHeader("encrypt-key", SecureUtil.rsa(PRIVATE_KEY, PUBLIC_KEY)
            .encryptBase64(EncryptUtils.encryptByBase64(AES_PASSWORD), KeyType.PublicKey));
        request.setContent(EncryptUtils.encryptByAes(json, AES_PASSWORD).getBytes(StandardCharsets.UTF_8));

        DecryptRequestBodyWrapper wrapper = new DecryptRequestBodyWrapper(request, PRIVATE_KEY, "encrypt-key");
        String readBack;
        try (BufferedReader reader = wrapper.getReader()) {
            readBack = reader.lines().collect(Collectors.joining("\n"));
        }

        assertEquals(json, readBack);
    }
}
