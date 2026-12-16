package org.dromara.scj.stats.support;

import java.math.BigDecimal;

/**
 * 及格线判定：得分率 ≥ 60%。
 *
 * <p>教师端概览/试卷分析与管理端批量汇总共用同一条规则；两处各写一份，
 * 调整及格线时只改到一半就会静默分叉。
 */
public final class ScoreRules {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal PASS_PERCENT = new BigDecimal("60");

    private ScoreRules() {
    }

    public static boolean reachesPassLine(BigDecimal score, BigDecimal totalScore) {
        if (totalScore == null || totalScore.signum() == 0) {
            return false;
        }
        BigDecimal safeScore = score == null ? BigDecimal.ZERO : score;
        return safeScore.multiply(HUNDRED).compareTo(totalScore.multiply(PASS_PERCENT)) >= 0;
    }
}
