package org.dromara.test;

import org.dromara.scj.llm.service.EndpointPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("端点策略 L-03：互联网强制 https，校内 http 须白名单主机")
public class EndpointPolicyTest {

    private static final List<String> INSECURE = List.of("127.0.0.1", "localhost");

    @Test
    @DisplayName("互联网 zone 允许 https")
    public void internetHttpsAllowed() {
        assertEquals("https://api.example.com/v1",
            EndpointPolicy.validate("https://api.example.com/v1", EndpointPolicy.Zone.INTERNET, INSECURE));
    }

    @Test
    @DisplayName("互联网 zone 拒绝 http")
    public void internetHttpRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://api.example.com/v1", EndpointPolicy.Zone.INTERNET, INSECURE));
    }

    @Test
    @DisplayName("校内 zone 允许白名单主机的 http")
    public void campusHttpAllowlistedAllowed() {
        assertEquals("http://127.0.0.1:18123/v1",
            EndpointPolicy.validate("http://127.0.0.1:18123/v1", EndpointPolicy.Zone.CAMPUS, INSECURE));
    }

    @Test
    @DisplayName("校内 zone 的 http 主机不在白名单时拒绝")
    public void campusHttpUnknownHostRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://evil.example.com/v1", EndpointPolicy.Zone.CAMPUS, INSECURE));
    }

    @Test
    @DisplayName("校内 zone 的 https 不受白名单限制")
    public void campusHttpsAnyHostAllowed() {
        assertEquals("https://llm.campus.edu/v1",
            EndpointPolicy.validate("https://llm.campus.edu/v1", EndpointPolicy.Zone.CAMPUS, INSECURE));
    }

    @Test
    @DisplayName("白名单主机名大小写不敏感")
    public void allowlistCaseInsensitive() {
        assertEquals("http://localhost:11434/v1",
            EndpointPolicy.validate("http://LOCALHOST:11434/v1", EndpointPolicy.Zone.CAMPUS, INSECURE));
    }

    @Test
    @DisplayName("云元数据地址 169.254.* 一律拒绝，即使被写进白名单")
    public void metadataAddressAlwaysRejected() {
        List<String> evil = List.of("169.254.169.254");
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://169.254.169.254/latest", EndpointPolicy.Zone.CAMPUS, evil));
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("https://169.254.169.254/latest", EndpointPolicy.Zone.INTERNET, evil));
    }

    @Test
    @DisplayName("0.0.0.0 两种 zone 都拒绝")
    public void wildcardAddressRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://0.0.0.0:8000/v1", EndpointPolicy.Zone.CAMPUS, List.of("0.0.0.0")));
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("https://0.0.0.0/v1", EndpointPolicy.Zone.INTERNET, INSECURE));
    }

    @Test
    @DisplayName("IPv6 链路本地地址拒绝")
    public void ipv6LinkLocalRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://[fe80::1]/v1", EndpointPolicy.Zone.CAMPUS, List.of("fe80::1")));
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("https://[fe80::1]/v1", EndpointPolicy.Zone.INTERNET, INSECURE));
    }

    @Test
    @DisplayName("空地址与非 http(s) 协议拒绝")
    public void blankAndForeignSchemeRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("  ", EndpointPolicy.Zone.CAMPUS, INSECURE));
        assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("ftp://127.0.0.1/v1", EndpointPolicy.Zone.CAMPUS, INSECURE));
    }

    @Test
    @DisplayName("返回值去掉尾部斜杠，避免拼出 //chat/completions")
    public void trailingSlashTrimmed() {
        assertEquals("http://127.0.0.1:18123/v1",
            EndpointPolicy.validate("http://127.0.0.1:18123/v1/", EndpointPolicy.Zone.CAMPUS, INSECURE));
        assertEquals("https://api.example.com/v1",
            EndpointPolicy.validate("https://api.example.com/v1///", EndpointPolicy.Zone.INTERNET, INSECURE));
    }

    @Test
    @DisplayName("拒绝信息里要说明原因，管理员才知道怎么改")
    public void rejectionMessageExplains() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> EndpointPolicy.validate("http://api.example.com/v1", EndpointPolicy.Zone.INTERNET, INSECURE));
        assertTrue(e.getMessage().contains("https"), e.getMessage());
    }
}
