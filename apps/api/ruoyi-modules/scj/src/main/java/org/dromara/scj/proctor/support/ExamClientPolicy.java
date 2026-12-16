package org.dromara.scj.proctor.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 考试客户端入场的纯规则：事件白名单、级别、去重键与一次性密码格式。
 *
 * <p>这里刻意不依赖 Spring/Redis，便于单测锁住隐私与风控口径。
 */
public final class ExamClientPolicy {

    public static final String CONSENT_VERSION = "2026-10-29-v1";
    public static final int MAX_REPORT_EVENTS = 20;

    private static final Set<String> EVENT_TYPES = Set.of(
        "client_app", "client_remote", "client_vm", "client_tamper",
        "client_focus", "client_multi_display", "client_offline");

    private static final Map<String, String> EVENT_LEVELS = Map.of(
        "client_app", "warn",
        "client_remote", "critical",
        "client_vm", "critical",
        "client_tamper", "critical",
        "client_focus", "info",
        "client_multi_display", "info",
        "client_offline", "warn");

    private static final Map<String, Integer> RISK_RANK = Map.of(
        "none", 0, "info", 1, "warn", 2, "critical", 3);

    private static final Set<String> RULE_CATEGORIES =
        Set.of("browser", "chat", "remote", "devtool", "vm", "system");

    private static final Map<String, String> CATEGORY_LEVELS = Map.of(
        "remote", "critical",
        "vm", "critical",
        "chat", "warn",
        "browser", "warn",
        "devtool", "warn",
        "system", "info");

    private static final char[] CODE_ALPHABET =
        "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int ENTRY_CODE_LENGTH = 8;

    private ExamClientPolicy() {
    }

    public static boolean isEventTypeAllowed(String type) {
        return type != null && EVENT_TYPES.contains(type);
    }

    public static String levelOf(String type) {
        return EVENT_LEVELS.getOrDefault(type, "info");
    }

    public static String dedupeKey(Long activityId, Long userId, String type, String ruleId) {
        String rule = ruleId == null || ruleId.isBlank() ? "no_rule" : ruleId.trim();
        return activityId + ":" + userId + ":" + type + ":" + rule;
    }

    public static String truncateDetail(String detail) {
        if (detail == null) {
            return "";
        }
        return detail.length() <= 500 ? detail : detail.substring(0, 500);
    }

    public static String normalizeEntryCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    public static String generateEntryCode() {
        char[] chars = new char[ENTRY_CODE_LENGTH];
        for (int i = 0; i < chars.length; i++) {
            chars[i] = CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)];
        }
        return new String(chars);
    }

    public static boolean isEntryCodeFormat(String code) {
        return code != null && code.matches("[A-HJ-NP-Z2-9]{8}");
    }

    public static String riskMax(String left, String right) {
        String a = left == null ? "none" : left;
        String b = right == null ? "none" : right;
        return RISK_RANK.getOrDefault(a, 0) >= RISK_RANK.getOrDefault(b, 0) ? a : b;
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public static boolean isDeviceIdFormat(String deviceId) {
        return deviceId != null && deviceId.matches("[0-9a-fA-F]{64}");
    }

    public static boolean isRuleIdFormat(String ruleId) {
        return ruleId != null && ruleId.matches("[a-z0-9._-]{1,64}");
    }

    public static boolean isCategoryAllowed(String category) {
        return category != null && RULE_CATEGORIES.contains(category);
    }

    public static String levelOfCategory(String category) {
        return CATEGORY_LEVELS.getOrDefault(category, "info");
    }

    public static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }
}
