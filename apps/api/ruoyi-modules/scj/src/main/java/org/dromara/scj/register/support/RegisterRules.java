package org.dromara.scj.register.support;

import java.time.LocalDateTime;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 注册与审核的纯判定：状态机、有效期、邀请码三闸、登录名格式。
 *
 * <p>判定一律失败关闭——规则串写坏、入参为空都返回「不可用」，不把异常当成放行。
 */
public final class RegisterRules {

    private static final Pattern APPLY_NO = Pattern.compile("^RA\\d{8}-\\d{4}$");

    private RegisterRules() {
    }

    /** 驳回理由 trim 后至少 4 字，避免「不通过」这类无信息量的理由。 */
    public static boolean rejectNoteValid(String note) {
        return note != null && note.trim().length() >= 4;
    }

    /** 只有 pending 能被审核；重复审核返回 false，由调用方给出「已处理」。 */
    public static boolean canReview(String status) {
        return "pending".equals(status);
    }

    public static boolean expired(LocalDateTime createdAt, LocalDateTime now, int validDays) {
        return createdAt != null && now != null && now.isAfter(createdAt.plusDays(validDays));
    }

    public static boolean studentUserNameValid(String userName, String rule) {
        if (userName == null || userName.isEmpty() || rule == null || rule.isBlank()) {
            return false;
        }
        try {
            return Pattern.compile(rule).matcher(userName).matches();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    /**
     * 邀请码可用需要同时满足：状态 active、未过期、未用满。
     * maxUses 为 0 或空时视为不限次数。
     */
    public static boolean inviteUsable(String status, LocalDateTime validUntil,
                                       Integer usedCount, Integer maxUses, LocalDateTime now) {
        if (!"active".equals(status)) {
            return false;
        }
        if (maxUses != null && maxUses > 0 && (usedCount == null ? 0 : usedCount) >= maxUses) {
            return false;
        }
        return validUntil == null || now == null || !validUntil.isBefore(now);
    }

    public static boolean applyNoValid(String applyNo) {
        return applyNo != null && APPLY_NO.matcher(applyNo).matches();
    }

    /**
     * 建号院系：申请单填了以申请单为准；没填时落审核人所在院系，
     * 否则通过后的账号无部门归属，院系管理员的统计与审核范围都会把它漏掉。
     */
    public static Long resolveDept(Long applicationDeptId, Long reviewerDeptId) {
        return applicationDeptId != null ? applicationDeptId : reviewerDeptId;
    }
}
