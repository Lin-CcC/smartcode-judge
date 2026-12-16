package org.dromara.test;

import org.dromara.scj.register.support.RegisterRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("注册与审核的状态机边界")
public class RegisterRulesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 31, 9, 0);

    @Test
    @DisplayName("驳回理由 trim 后不足 4 字一律拒绝")
    void rejectNoteNeedsFourCharacters() {
        assertFalse(RegisterRules.rejectNoteValid(null));
        assertFalse(RegisterRules.rejectNoteValid(""));
        assertFalse(RegisterRules.rejectNoteValid("   "));
        assertFalse(RegisterRules.rejectNoteValid("资料不"));
        assertTrue(RegisterRules.rejectNoteValid("资料不全"));
        assertTrue(RegisterRules.rejectNoteValid("  资料不全  "));
    }

    @Test
    @DisplayName("只有 pending 能走向 approved/rejected")
    void onlyPendingCanTransit() {
        assertTrue(RegisterRules.canReview("pending"));
        assertFalse(RegisterRules.canReview("approved"));
        assertFalse(RegisterRules.canReview("rejected"));
        assertFalse(RegisterRules.canReview("expired"));
        assertFalse(RegisterRules.canReview("activated"));
        assertFalse(RegisterRules.canReview(null));
    }

    @Test
    @DisplayName("有效期最后时刻仍算有效，越过一天即过期")
    void expiryBoundary() {
        LocalDateTime created = NOW.minusDays(30);
        assertFalse(RegisterRules.expired(created, NOW, 30));
        assertTrue(RegisterRules.expired(created, NOW.plusSeconds(1), 30));
        assertFalse(RegisterRules.expired(created, NOW.minusSeconds(1), 30));
    }

    @Test
    @DisplayName("学生登录名按学号规则逐条校验")
    void studentUserNameFollowsRule() {
        String rule = "^\\d{6,20}$";
        assertTrue(RegisterRules.studentUserNameValid("20230001", rule));
        assertTrue(RegisterRules.studentUserNameValid("123456", rule));
        assertFalse(RegisterRules.studentUserNameValid("12345", rule));
        assertFalse(RegisterRules.studentUserNameValid("2023000a", rule));
        assertFalse(RegisterRules.studentUserNameValid("123456789012345678901", rule));
        assertFalse(RegisterRules.studentUserNameValid("", rule));
        assertFalse(RegisterRules.studentUserNameValid(null, rule));
    }

    @Test
    @DisplayName("规则写错时拒绝而不是放行")
    void brokenRuleFailsClosed() {
        assertFalse(RegisterRules.studentUserNameValid("20230001", "("));
        assertFalse(RegisterRules.studentUserNameValid("20230001", null));
    }

    @Test
    @DisplayName("邀请码：状态、有效期、次数三道闸全过才可用")
    void inviteUsableNeedsAllGates() {
        assertTrue(RegisterRules.inviteUsable("active", NOW.plusDays(1), 0, 1, NOW));
        assertTrue(RegisterRules.inviteUsable("active", null, 0, 0, NOW));
        assertFalse(RegisterRules.inviteUsable("revoked", NOW.plusDays(1), 0, 1, NOW));
        assertFalse(RegisterRules.inviteUsable("exhausted", NOW.plusDays(1), 0, 1, NOW));
        assertFalse(RegisterRules.inviteUsable("active", NOW.minusSeconds(1), 0, 1, NOW));
        assertFalse(RegisterRules.inviteUsable("active", NOW.plusDays(1), 1, 1, NOW));
        assertFalse(RegisterRules.inviteUsable("active", NOW.plusDays(1), 2, 1, NOW));
    }

    @Test
    @DisplayName("建号院系：申请单填了就用申请单，没填落审核人院系")
    void approveDeptFallback() {
        assertEquals(104L, RegisterRules.resolveDept(104L, 103L));
        assertEquals(103L, RegisterRules.resolveDept(null, 103L));
        assertNull(RegisterRules.resolveDept(null, null));
    }

    @Test
    @DisplayName("单号形如 RAyyyymmdd-nnnn")
    void applyNoFormat() {
        assertTrue(RegisterRules.applyNoValid("RA20261031-0001"));
        assertFalse(RegisterRules.applyNoValid("RA20261031-1"));
        assertFalse(RegisterRules.applyNoValid("RA2026103-0001"));
        assertFalse(RegisterRules.applyNoValid("ra20261031-0001"));
        assertFalse(RegisterRules.applyNoValid(null));
    }
}
