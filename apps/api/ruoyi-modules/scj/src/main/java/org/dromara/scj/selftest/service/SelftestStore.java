package org.dromara.scj.selftest.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * 自测记录的存取层。
 *
 * <p>这里只放"给定记录之后能算出来"的部分：徽章判定与丢失扫描。发起与回调落地不在这里，
 * 因为逐用例结果必须在**入队时**就把 sort_no/sample_flag 快照下来，
 * 而那要等自测执行通道（与并行会话的 SampleRunService 收敛成同一套执行器）定下来才能写对，
 * 先写一版"回调时回查题库"的实现，等通道来了就得推翻。
 */
@Service
@RequiredArgsConstructor
public class SelftestStore {

    public static final String ACTOR_TEACHER = "teacher";
    public static final String SCOPE_ALL = "all";

    private final SelftestRunMapper runMapper;
    private final ProblemService problemService;

    /**
     * 「自检通过」徽章口径：存在一次教师全量自测 AC，且它晚于题面或用例的最后一次变更。
     *
     * <p>后半句是关键。只看"历史上有没有 AC 过"，教师改完期望输出后徽章仍绿，
     * 等于拿过期证据给当前状态背书。两边变更时间都为空的历史数据，一律按未自检处理。
     */
    public boolean hasPassedSinceChange(Long problemId) {
        Date changedAt = lastChangedAt(problemId);
        if (changedAt == null) {
            return false;
        }
        ScjSelftestRun run = runMapper.selectOne(Wrappers.lambdaQuery(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getProblemId, problemId)
            .eq(ScjSelftestRun::getActorRole, ACTOR_TEACHER)
            .eq(ScjSelftestRun::getCaseScope, SCOPE_ALL)
            .eq(ScjSelftestRun::getStatus, "finished")
            .eq(ScjSelftestRun::getVerdict, "AC")
            .orderByDesc(ScjSelftestRun::getCreateTime)
            .last("limit 1"));
        return run != null && run.getCreateTime() != null && run.getCreateTime().after(changedAt);
    }

    /**
     * 丢失扫描：把超时仍未被领取的自测标成 failed。
     *
     * <p>自测与提交相反，不做补偿重投——提交丢了是丢成绩必须重投，
     * 自测丢了只是教师多点一次按钮，重投反而放大"同一份代码跑两遍"的窗口。
     *
     * @return 被标记的行数
     */
    public int sweepStale(long olderThanSeconds) {
        return sweepStale(olderThanSeconds, new Date());
    }

    /** 拆开 now 参数是为了让时限换算能被直接断言，不必反射 MyBatis-Plus 的参数表。 */
    public int sweepStale(long olderThanSeconds, Date now) {
        return runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getStatus, "queued")
            .lt(ScjSelftestRun::getCreateTime, cutoff(olderThanSeconds, now))
            .set(ScjSelftestRun::getStatus, "failed")
            .set(ScjSelftestRun::getVerdict, "SE")
            .set(ScjSelftestRun::getFailReason, "评测节点未在 " + olderThanSeconds + " 秒内领取任务")
            .set(ScjSelftestRun::getFinishAt, now));
    }

    public static Date cutoff(long olderThanSeconds, Date now) {
        return new Date(now.getTime() - olderThanSeconds * 1000L);
    }

    /** 题面与用例两边取更晚的变更时间；都没记录过更新时间则返回 null。 */
    private Date lastChangedAt(Long problemId) {
        ScjProblem problem = problemService.getById(problemId);
        Date latest = problem.getUpdateTime();
        for (ScjProblemCase item : problemService.listCases(problemId)) {
            if (item.getUpdateTime() != null
                && (latest == null || item.getUpdateTime().after(latest))) {
                latest = item.getUpdateTime();
            }
        }
        return latest;
    }
}
