package org.dromara.scj.submission.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.submission.domain.ScjSubmission;
import org.dromara.scj.submission.domain.ScjSubmissionCase;
import org.dromara.scj.submission.mapper.ScjSubmissionCaseMapper;
import org.dromara.scj.submission.mapper.ScjSubmissionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 评测结果落库（事务只覆盖一次提交自身的行）。
 *
 * <p>刻意把成绩重算放在本事务之外：原先"改用例 + 重算成绩"同处一个事务时，
 * 并发回调会在 MySQL 上互相死锁（24 人并发提交实测必现一例回滚），
 * 而回调失败对 Worker 不可见，任务就永久丢了。
 */
@Service
@RequiredArgsConstructor
public class JudgeResultWriter {

    private final ScjSubmissionMapper submissionMapper;
    private final ScjSubmissionCaseMapper submissionCaseMapper;

    /**
     * 写入一次提交的用例结果与判定。
     *
     * @param itemWeight 该题在活动内的分值（得分 = itemWeight × 通过用例权重 / 用例总权重）
     * @return 已完成的提交；若该提交此前已完成则返回 null（幂等）
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjSubmission write(ScjSubmission submission, Map<Long, ScjProblemCase> caseMap,
                               List<Map<String, Object>> results, BigDecimal itemWeight) {
        if ("finished".equals(submission.getStatus())) {
            return null;
        }
        submissionCaseMapper.delete(Wrappers.lambdaQuery(ScjSubmissionCase.class)
            .eq(ScjSubmissionCase::getSubmissionId, submission.getId()));

        // 总分权重按题目全部测试点计，而不是只按 Worker 回报的用例计。
        // 否则回报缺项（崩溃、截断、恶意回调）时，分子分母同时缩小，缺陷用例会被"洗掉"。
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (ScjProblemCase problemCase : caseMap.values()) {
            totalWeight = totalWeight.add(problemCase.getScore() == null ? BigDecimal.TEN : problemCase.getScore());
        }
        BigDecimal earnedWeight = BigDecimal.ZERO;
        String worst = "AC";
        int maxTime = 0;
        int maxMemory = 0;
        int reported = 0;
        if (results != null) {
            for (Map<String, Object> result : results) {
                Long caseId = Long.valueOf(String.valueOf(result.get("caseId")));
                String verdict = String.valueOf(result.getOrDefault("verdict", "SE"));
                ScjProblemCase problemCase = caseMap.get(caseId);
                if (problemCase == null) {
                    // 不在本题用例表里的回调记录不回填，也不计入权重
                    continue;
                }
                reported++;
                BigDecimal weight = problemCase.getScore() == null ? BigDecimal.TEN : problemCase.getScore();
                if ("AC".equals(verdict)) {
                    earnedWeight = earnedWeight.add(weight);
                } else if (rank(verdict) > rank(worst)) {
                    worst = verdict;
                }
                int timeMs = result.get("timeMs") == null ? 0 : ((Number) result.get("timeMs")).intValue();
                int memoryKb = result.get("memoryKb") == null ? 0 : ((Number) result.get("memoryKb")).intValue();
                maxTime = Math.max(maxTime, timeMs);
                maxMemory = Math.max(maxMemory, memoryKb);

                ScjSubmissionCase row = new ScjSubmissionCase();
                row.setSubmissionId(submission.getId());
                row.setCaseId(caseId);
                row.setVerdict(verdict);
                row.setTimeMs(timeMs);
                row.setMemoryKb(memoryKb);
                String output = result.get("output") == null ? null : String.valueOf(result.get("output"));
                row.setOutputExcerpt(output == null ? null : output.substring(0, Math.min(1000, output.length())));
                submissionCaseMapper.insert(row);
            }
        }
        if (caseMap.isEmpty()) {
            worst = "SE";
        } else if (reported < caseMap.size()) {
            // 有测试点没有回报结果：按系统错误处理，且这些点的权重已经计入分母
            worst = "SE";
        }

        BigDecimal weight = itemWeight == null ? new BigDecimal("100") : itemWeight;
        BigDecimal score = totalWeight.signum() == 0 ? BigDecimal.ZERO
            : weight.multiply(earnedWeight).divide(totalWeight, 2, RoundingMode.HALF_UP);
        if (score.compareTo(weight) > 0) {
            score = weight;
        }
        submission.setStatus("finished");
        submission.setVerdict(worst);
        submission.setScore(score);
        submission.setTimeMs(maxTime);
        submission.setMemoryKb(maxMemory);
        submission.setJudgeAt(new Date());
        submissionMapper.updateById(submission);
        return submission;
    }

    private int rank(String verdict) {
        return switch (verdict) {
            case "AC" -> 0;
            case "PE" -> 1;
            case "WA" -> 2;
            case "OLE" -> 3;
            case "MLE" -> 4;
            case "TLE" -> 5;
            case "RE" -> 6;
            case "CE" -> 7;
            default -> 8;
        };
    }
}
