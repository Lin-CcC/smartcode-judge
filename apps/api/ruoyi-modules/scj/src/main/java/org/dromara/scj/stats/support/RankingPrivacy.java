package org.dromara.scj.stats.support;

import org.dromara.scj.stats.domain.RankingRowVo;

import java.util.ArrayList;
import java.util.List;

/**
 * 排名下发给管理端时剥掉提交句柄。
 *
 * <p>院系管理员只读统计列（spec §8）；提交详情本身由教师端守卫拦着，
 * 句柄不下发就不存在"拿到 id 再摸一次"的路径。原对象不修改，返回副本。
 */
public final class RankingPrivacy {

    private RankingPrivacy() {
    }

    public static List<RankingRowVo> withoutSubmissionIds(List<RankingRowVo> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<RankingRowVo> safe = new ArrayList<>(rows.size());
        for (RankingRowVo row : rows) {
            if (row == null) {
                continue;
            }
            RankingRowVo copy = new RankingRowVo();
            copy.setRank(row.getRank());
            copy.setUserId(row.getUserId());
            copy.setNickName(row.getNickName());
            copy.setScore(row.getScore());
            copy.setStatus(row.getStatus());
            copy.setStartedAt(row.getStartedAt());
            copy.setSubmittedAt(row.getSubmittedAt());
            if (row.getProblems() != null) {
                List<RankingRowVo.Item> items = new ArrayList<>(row.getProblems().size());
                for (RankingRowVo.Item source : row.getProblems()) {
                    if (source == null) {
                        continue;
                    }
                    RankingRowVo.Item item = new RankingRowVo.Item();
                    item.setProblemId(source.getProblemId());
                    item.setTitle(source.getTitle());
                    item.setScore(source.getScore());
                    item.setMaxScore(source.getMaxScore());
                    item.setVerdict(source.getVerdict());
                    items.add(item);
                }
                copy.setProblems(items);
            }
            safe.add(copy);
        }
        return safe;
    }
}
