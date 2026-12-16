package org.dromara.test;

import org.dromara.scj.stats.domain.RankingRowVo;
import org.dromara.scj.stats.support.RankingPrivacy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("管理端统计：排名下发给院系管理员时剥掉提交句柄")
public class AdminStatsPrivacyTest {

    private RankingRowVo row(long userId, long submissionId) {
        RankingRowVo row = new RankingRowVo();
        row.setRank(1);
        row.setUserId(userId);
        row.setScore(new BigDecimal("88.00"));
        RankingRowVo.Item item = new RankingRowVo.Item();
        item.setProblemId(11L);
        item.setTitle("A+B");
        item.setScore(new BigDecimal("40"));
        item.setVerdict("AC");
        item.setSubmissionId(submissionId);
        row.setProblems(new ArrayList<>(List.of(item)));
        return row;
    }

    @Test
    @DisplayName("副本不再携带 submissionId，原对象不被修改")
    public void stripsHandleWithoutMutatingSource() {
        RankingRowVo original = row(7001L, 9001L);

        List<RankingRowVo> safe = RankingPrivacy.withoutSubmissionIds(List.of(original));

        assertEquals(1, safe.size());
        assertNull(safe.get(0).getProblems().get(0).getSubmissionId());
        assertEquals(9001L, original.getProblems().get(0).getSubmissionId());
    }

    @Test
    @DisplayName("排名分值等统计列原样保留")
    public void keepsAggregateColumns() {
        RankingRowVo safe = RankingPrivacy.withoutSubmissionIds(List.of(row(7001L, 9001L))).get(0);

        assertEquals(1, safe.getRank());
        assertEquals(7001L, safe.getUserId());
        assertEquals(new BigDecimal("88.00"), safe.getScore());
        RankingRowVo.Item item = safe.getProblems().get(0);
        assertEquals(11L, item.getProblemId());
        assertEquals("A+B", item.getTitle());
        assertEquals(new BigDecimal("40"), item.getScore());
        assertEquals("AC", item.getVerdict());
    }

    @Test
    @DisplayName("空输入返回空列表")
    public void emptyInput() {
        assertTrue(RankingPrivacy.withoutSubmissionIds(null).isEmpty());
        assertTrue(RankingPrivacy.withoutSubmissionIds(List.of()).isEmpty());
    }
}
