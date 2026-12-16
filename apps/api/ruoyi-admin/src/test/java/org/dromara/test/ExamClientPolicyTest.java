package org.dromara.test;

import org.dromara.scj.proctor.support.ExamClientPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("考试客户端：事件白名单、风险级别与入场密码规则")
public class ExamClientPolicyTest {

    @Test
    @DisplayName("客户端事件只接受白名单类型")
    public void eventTypeWhitelist() {
        assertTrue(ExamClientPolicy.isEventTypeAllowed("client_app"));
        assertTrue(ExamClientPolicy.isEventTypeAllowed("client_remote"));
        assertTrue(ExamClientPolicy.isEventTypeAllowed("client_tamper"));
        assertTrue(ExamClientPolicy.isEventTypeAllowed("client_multi_display"));
        assertFalse(ExamClientPolicy.isEventTypeAllowed("blur"), "Web 端事件不应混入客户端上报");
        assertFalse(ExamClientPolicy.isEventTypeAllowed("screen_capture"));
        assertFalse(ExamClientPolicy.isEventTypeAllowed(null));
    }

    @Test
    @DisplayName("事件级别按风险映射")
    public void eventLevels() {
        assertEquals("warn", ExamClientPolicy.levelOf("client_app"));
        assertEquals("critical", ExamClientPolicy.levelOf("client_remote"));
        assertEquals("critical", ExamClientPolicy.levelOf("client_vm"));
        assertEquals("critical", ExamClientPolicy.levelOf("client_tamper"));
        assertEquals("info", ExamClientPolicy.levelOf("client_focus"));
        assertEquals("info", ExamClientPolicy.levelOf("client_multi_display"));
        assertEquals("warn", ExamClientPolicy.levelOf("client_offline"));
        assertEquals("info", ExamClientPolicy.levelOf("unknown"), "未知类型按最低级别兜底");
    }

    @Test
    @DisplayName("去重键包含活动、考生、类型与规则")
    public void dedupeKey() {
        String a = ExamClientPolicy.dedupeKey(1L, 2L, "client_app", "chat.wechat");
        assertEquals("1:2:client_app:chat.wechat", a);
        assertEquals(a, ExamClientPolicy.dedupeKey(1L, 2L, "client_app", "chat.wechat"));
        assertNotEquals(a, ExamClientPolicy.dedupeKey(1L, 2L, "client_app", "browser.chrome"));
        assertNotEquals(a, ExamClientPolicy.dedupeKey(1L, 3L, "client_app", "chat.wechat"));
        assertEquals("1:2:client_app:no_rule", ExamClientPolicy.dedupeKey(1L, 2L, "client_app", " "));
    }

    @Test
    @DisplayName("事件详情截断到 500 字符且不产生 null")
    public void detailTruncation() {
        assertEquals("", ExamClientPolicy.truncateDetail(null));
        assertEquals("abc", ExamClientPolicy.truncateDetail("abc"));
        String longText = "x".repeat(900);
        assertEquals(500, ExamClientPolicy.truncateDetail(longText).length());
    }

    @Test
    @DisplayName("入场密码大小写不敏感并忽略空格/连字符")
    public void entryCodeNormalization() {
        assertEquals("ABCD2345", ExamClientPolicy.normalizeEntryCode(" abcd-2345 "));
        assertEquals("ABCD2345", ExamClientPolicy.normalizeEntryCode("AB CD 2345"));
        assertEquals("", ExamClientPolicy.normalizeEntryCode(null));
    }

    @Test
    @DisplayName("生成 8 位密码且排除易混淆字符")
    public void generatedEntryCodes() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            String code = ExamClientPolicy.generateEntryCode();
            assertEquals(8, code.length());
            assertTrue(code.matches("[A-HJ-NP-Z2-9]{8}"), "不应出现 I/O/0/1：" + code);
            assertTrue(seen.add(code), "生成结果出现重复：" + code);
        }
        assertTrue(ExamClientPolicy.isEntryCodeFormat("ABCD2345"));
        assertFalse(ExamClientPolicy.isEntryCodeFormat("ABC0D234"));
        assertFalse(ExamClientPolicy.isEntryCodeFormat("ABCD234"));
    }

    @Test
    @DisplayName("风险级别只升不降")
    public void riskAggregation() {
        assertEquals("info", ExamClientPolicy.riskMax("none", "info"));
        assertEquals("warn", ExamClientPolicy.riskMax("info", "warn"));
        assertEquals("critical", ExamClientPolicy.riskMax("critical", "warn"));
        assertEquals("none", ExamClientPolicy.riskMax(null, null));
    }

    @Test
    @DisplayName("令牌哈希稳定且不保留明文")
    public void tokenHashing() {
        String token = "0123456789abcdef";
        assertEquals(ExamClientPolicy.sha256Hex(token), ExamClientPolicy.sha256Hex(token));
        assertEquals(64, ExamClientPolicy.sha256Hex(token).length());
        assertNotEquals(token, ExamClientPolicy.sha256Hex(token));
    }

    @Test
    @DisplayName("报告批量上限为 20")
    public void reportBatchLimit() {
        assertEquals(20, ExamClientPolicy.MAX_REPORT_EVENTS);
    }

    @Test
    @DisplayName("同意文案版本固定")
    public void consentVersion() {
        assertEquals("2026-10-29-v1", ExamClientPolicy.CONSENT_VERSION);
    }

    @Test
    @DisplayName("设备标识必须是 64 位十六进制")
    public void deviceIdFormat() {
        assertTrue(ExamClientPolicy.isDeviceIdFormat("a".repeat(64)));
        assertTrue(ExamClientPolicy.isDeviceIdFormat("A".repeat(64)));
        assertTrue(ExamClientPolicy.isDeviceIdFormat("0123456789abcdef".repeat(4)));
        assertFalse(ExamClientPolicy.isDeviceIdFormat("a".repeat(63)));
        assertFalse(ExamClientPolicy.isDeviceIdFormat("g".repeat(64)));
        assertFalse(ExamClientPolicy.isDeviceIdFormat(""));
        assertFalse(ExamClientPolicy.isDeviceIdFormat(null));
    }

    @Test
    @DisplayName("规则 ID 与类别只接受白名单格式")
    public void ruleAndCategoryWhitelist() {
        assertTrue(ExamClientPolicy.isRuleIdFormat("chat.wechat"));
        assertTrue(ExamClientPolicy.isRuleIdFormat("browser-chrome_1"));
        assertFalse(ExamClientPolicy.isRuleIdFormat("chat/wechat"));
        assertFalse(ExamClientPolicy.isRuleIdFormat("a".repeat(65)));
        assertFalse(ExamClientPolicy.isRuleIdFormat(""));

        assertTrue(ExamClientPolicy.isCategoryAllowed("browser"));
        assertTrue(ExamClientPolicy.isCategoryAllowed("chat"));
        assertTrue(ExamClientPolicy.isCategoryAllowed("remote"));
        assertTrue(ExamClientPolicy.isCategoryAllowed("devtool"));
        assertTrue(ExamClientPolicy.isCategoryAllowed("vm"));
        assertTrue(ExamClientPolicy.isCategoryAllowed("system"));
        assertFalse(ExamClientPolicy.isCategoryAllowed("exam"), "前台类别不是规则类别");
        assertFalse(ExamClientPolicy.isCategoryAllowed(null));
    }

    @Test
    @DisplayName("规则类别映射到风险级别")
    public void categoryLevels() {
        assertEquals("critical", ExamClientPolicy.levelOfCategory("remote"));
        assertEquals("critical", ExamClientPolicy.levelOfCategory("vm"));
        assertEquals("warn", ExamClientPolicy.levelOfCategory("chat"));
        assertEquals("warn", ExamClientPolicy.levelOfCategory("browser"));
        assertEquals("warn", ExamClientPolicy.levelOfCategory("devtool"));
        assertEquals("info", ExamClientPolicy.levelOfCategory("system"));
        assertEquals("info", ExamClientPolicy.levelOfCategory("unknown"));
    }

    @Test
    @DisplayName("随机令牌为小写十六进制且不重复")
    public void randomHex() {
        String first = ExamClientPolicy.randomHex(16);
        String second = ExamClientPolicy.randomHex(16);
        assertEquals(32, first.length());
        assertTrue(first.matches("[0-9a-f]{32}"));
        assertNotEquals(first, second);
        assertEquals(48, ExamClientPolicy.randomHex(24).length());
    }
}
