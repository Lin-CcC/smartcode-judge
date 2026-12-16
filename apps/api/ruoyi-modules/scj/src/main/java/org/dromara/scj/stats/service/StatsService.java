package org.dromara.scj.stats.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.answer.domain.ScjAnswer;
import org.dromara.scj.answer.mapper.ScjAnswerMapper;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.mapper.ScjClassMemberMapper;
import org.dromara.scj.course.mapper.ScjClazzMapper;
import org.dromara.scj.grade.domain.ScjGrade;
import org.dromara.scj.grade.mapper.ScjGradeMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.service.ObjectiveGrader;
import org.dromara.scj.stats.domain.ActivityOverviewVo;
import org.dromara.scj.stats.domain.PaperAnalysisVo;
import org.dromara.scj.stats.domain.ProblemStatVo;
import org.dromara.scj.stats.domain.RankingRowVo;
import org.dromara.scj.stats.support.ScoreRules;
import org.dromara.scj.submission.domain.ScjSubmission;
import org.dromara.scj.submission.mapper.ScjSubmissionMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 成绩汇总分析：活动概览、排名、题目通过率。
 *
 * <p>所有指标都是<b>派生投影</b>，随时可由 {@code scj_submission}/{@code scj_grade} 重算，
 * 不落独立事实表（对应竞品分析第 14.9 条）。
 */
@Service
@RequiredArgsConstructor
public class StatsService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjSubmissionMapper submissionMapper;
    private final ScjAttemptMapper attemptMapper;
    private final ScjGradeMapper gradeMapper;
    private final ScjProblemMapper problemMapper;
    private final ScjClazzMapper clazzMapper;
    private final ScjClassMemberMapper classMemberMapper;
    private final ScjAnswerMapper answerMapper;
    private final GradeService gradeService;

    public ActivityOverviewVo overview(ScjActivity activity) {
        ActivityOverviewVo vo = new ActivityOverviewVo();
        vo.setActivityId(activity.getId());
        vo.setTitle(activity.getTitle());
        vo.setKind(activity.getKind());
        vo.setStatus(activity.getStatus());
        vo.setStartAt(activity.getStartAt());
        vo.setEndAt(activity.getEndAt());
        vo.setDurationMin(activity.getDurationMin());
        vo.setClassId(activity.getClassId());

        ScjClazz clazz = clazzMapper.selectById(activity.getClassId());
        if (clazz != null) {
            vo.setClassName(clazz.getName());
        }
        Long members = classMemberMapper.selectCount(Wrappers.lambdaQuery(ScjClassMember.class)
            .eq(ScjClassMember::getClassId, activity.getClassId())
            .eq(ScjClassMember::getMemberRole, "student"));
        vo.setMemberCount(members == null ? 0 : members.intValue());

        List<ScjActivityProblem> items = problems(activity.getId());
        vo.setProblemCount(items.size());
        BigDecimal totalScore = BigDecimal.ZERO;
        for (ScjActivityProblem item : items) {
            totalScore = totalScore.add(item.getScore() == null ? BigDecimal.ZERO : item.getScore());
        }
        vo.setTotalScore(totalScore.setScale(2, RoundingMode.HALF_UP));

        List<ScjAttempt> attempts = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activity.getId()));
        vo.setStartedCount(attempts.size());
        vo.setSubmittedCount((int) attempts.stream()
            .filter(a -> !"in_progress".equals(a.getStatus())).count());

        List<ScjGrade> grades = gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activity.getId()));
        vo.setGradedCount(grades.size());
        vo.setSubmissionCount(countSubmissions(activity.getId()));

        if (!grades.isEmpty()) {
            BigDecimal sum = BigDecimal.ZERO;
            BigDecimal max = null;
            BigDecimal min = null;
            int pass = 0;
            for (ScjGrade grade : grades) {
                BigDecimal score = grade.getScore() == null ? BigDecimal.ZERO : grade.getScore();
                sum = sum.add(score);
                max = max == null || score.compareTo(max) > 0 ? score : max;
                min = min == null || score.compareTo(min) < 0 ? score : min;
                if (ScoreRules.reachesPassLine(score, totalScore)) {
                    pass++;
                }
            }
            vo.setMaxScore(max.setScale(2, RoundingMode.HALF_UP));
            vo.setMinScore(min.setScale(2, RoundingMode.HALF_UP));
            vo.setAvgScore(sum.divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
            vo.setPassRate(new BigDecimal(pass)
                .multiply(HUNDRED)
                .divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
            if (totalScore.signum() > 0) {
                vo.setAvgScoreRate(sum.multiply(HUNDRED)
                    .divide(totalScore.multiply(new BigDecimal(grades.size())), 2, RoundingMode.HALF_UP));
            }
            vo.setScoreBuckets(buckets(grades, totalScore));
        }

        vo.setProblems(activityProblemStats(activity.getId(), items));
        return vo;
    }

    public List<RankingRowVo> ranking(ScjActivity activity) {
        List<ScjActivityProblem> items = problems(activity.getId());
        Map<Long, String> titles = titles(items);
        List<ScjGrade> grades = gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activity.getId()));
        Map<Long, ScjAttempt> attempts = new HashMap<>();
        for (ScjAttempt attempt : attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activity.getId()))) {
            attempts.put(attempt.getUserId(), attempt);
        }

        Map<Long, RankingRowVo> rows = new LinkedHashMap<>();
        for (ScjGrade grade : grades) {
            RankingRowVo row = new RankingRowVo();
            row.setUserId(grade.getUserId());
            row.setScore(grade.getScore() == null ? BigDecimal.ZERO : grade.getScore());
            row.setProblems(parseDetail(grade.getDetailJson(), titles));
            ScjAttempt attempt = attempts.get(grade.getUserId());
            if (attempt != null) {
                row.setStatus(attempt.getStatus());
                row.setStartedAt(attempt.getStartedAt());
                row.setSubmittedAt(attempt.getSubmittedAt());
            }
            rows.put(grade.getUserId(), row);
        }
        for (ScjAttempt attempt : attempts.values()) {
            if (rows.containsKey(attempt.getUserId())) {
                continue;
            }
            RankingRowVo row = new RankingRowVo();
            row.setUserId(attempt.getUserId());
            row.setStatus(attempt.getStatus());
            row.setStartedAt(attempt.getStartedAt());
            row.setSubmittedAt(attempt.getSubmittedAt());
            row.setProblems(parseDetail(null, titles));
            rows.put(attempt.getUserId(), row);
        }

        List<RankingRowVo> list = new ArrayList<>(rows.values());
        list.sort((a, b) -> {
            int byScore = b.getScore().compareTo(a.getScore());
            if (byScore != 0) {
                return byScore;
            }
            if (a.getSubmittedAt() != null && b.getSubmittedAt() != null) {
                return a.getSubmittedAt().compareTo(b.getSubmittedAt());
            }
            return Long.compare(a.getUserId(), b.getUserId());
        });
        // 同分同名次（竞赛式排名）
        BigDecimal previous = null;
        int rank = 0;
        for (int i = 0; i < list.size(); i++) {
            RankingRowVo row = list.get(i);
            if (previous == null || row.getScore().compareTo(previous) != 0) {
                rank = i + 1;
                previous = row.getScore();
            }
            row.setRank(rank);
        }
        return list;
    }

    /**
     * 重建派生数据：按当前提交事实重算活动内所有考生的成绩。
     */
    /**
     * 试卷分析：逐题难度系数、得分率、满分/零分人数、区分度（27% 分组法）、判定与选项分布。
     */
    public PaperAnalysisVo paperAnalysis(ScjActivity activity) {
        PaperAnalysisVo vo = new PaperAnalysisVo();
        vo.setActivityId(activity.getId());
        vo.setTitle(activity.getTitle());
        vo.setKind(activity.getKind());

        List<ScjActivityProblem> items = problems(activity.getId());
        Map<Long, String> titles = titles(items);
        BigDecimal totalScore = BigDecimal.ZERO;
        for (ScjActivityProblem item : items) {
            totalScore = totalScore.add(nullSafe(item.getScore()));
        }
        vo.setTotalScore(totalScore.setScale(2, RoundingMode.HALF_UP));

        List<ScjGrade> grades = gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activity.getId()));
        vo.setStudentCount(grades.size());

        // 逐题得分矩阵：problemId -> (userId -> score)
        Map<Long, Map<Long, BigDecimal>> perProblem = new LinkedHashMap<>();
        Map<Long, Map<Long, String>> perProblemVerdict = new LinkedHashMap<>();
        Map<Long, BigDecimal> totals = new LinkedHashMap<>();        for (ScjGrade grade : grades) {
            totals.put(grade.getUserId(), nullSafe(grade.getScore()));
            if (grade.getDetailJson() == null || !JSONUtil.isTypeJSONArray(grade.getDetailJson())) {
                continue;
            }
            for (Object element : JSONUtil.parseArray(grade.getDetailJson())) {
                JSONObject node = (JSONObject) element;
                Long problemId = node.getLong("problemId");
                if (problemId == null) {
                    continue;
                }
                perProblem.computeIfAbsent(problemId, k -> new LinkedHashMap<>())
                    .put(grade.getUserId(), node.getBigDecimal("score") == null ? BigDecimal.ZERO : node.getBigDecimal("score"));
                if (node.getStr("verdict") != null) {
                    perProblemVerdict.computeIfAbsent(problemId, k -> new LinkedHashMap<>())
                        .put(grade.getUserId(), node.getStr("verdict"));
                }
            }
        }

        if (!grades.isEmpty()) {
            BigDecimal sum = totals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            vo.setAvgScore(sum.divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
            BigDecimal max = null;
            BigDecimal min = null;
            int pass = 0;
            for (BigDecimal score : totals.values()) {
                max = max == null || score.compareTo(max) > 0 ? score : max;
                min = min == null || score.compareTo(min) < 0 ? score : min;
                if (ScoreRules.reachesPassLine(score, totalScore)) {
                    pass++;
                }
            }
            vo.setMaxScore(max.setScale(2, RoundingMode.HALF_UP));
            vo.setMinScore(min.setScale(2, RoundingMode.HALF_UP));
            vo.setPassRate(new BigDecimal(pass).multiply(HUNDRED).divide(new BigDecimal(grades.size()), 2, RoundingMode.HALF_UP));
            if (totalScore.signum() > 0) {
                vo.setAvgScoreRate(sum.multiply(HUNDRED)
                    .divide(totalScore.multiply(new BigDecimal(grades.size())), 2, RoundingMode.HALF_UP));
            }
        }

        // 27% 分组：按总分降序
        List<Long> ranked = totals.entrySet().stream()
            .sorted(Map.Entry.<Long, BigDecimal>comparingByValue().reversed())
            .map(Map.Entry::getKey).toList();
        int groupSize = ranked.isEmpty() ? 0 : Math.max(1, (int) Math.round(ranked.size() * 0.27));
        List<Long> high = ranked.subList(0, Math.min(groupSize, ranked.size()));
        List<Long> low = ranked.isEmpty() ? List.of()
            : ranked.subList(Math.max(0, ranked.size() - groupSize), ranked.size());

        Map<Long, Map<String, Integer>> optionCounts = optionDistribution(activity.getId(), items);
        // 成绩明细对每题都写一行（未作答记 0），不能拿它当"作答人数"；作答事实要从答案与提交记录取
        Map<Long, Set<Long>> answered = answeredUsers(activity.getId(),
            items.stream().map(ScjActivityProblem::getProblemId).toList());
        for (ScjActivityProblem item : items) {
            PaperAnalysisVo.Item row = new PaperAnalysisVo.Item();
            Set<Long> answeredSet = answered.getOrDefault(item.getProblemId(), Set.of());
            Map<Long, BigDecimal> scores = new LinkedHashMap<>();
            perProblem.getOrDefault(item.getProblemId(), Map.of()).forEach((userId, score) -> {
                if (answeredSet.contains(userId)) {
                    scores.put(userId, score);
                }
            });
            row.setProblemId(item.getProblemId());
            row.setTitle(titles.get(item.getProblemId()));
            row.setMaxScore(item.getScore());
            row.setType(scoresType(perProblemVerdict.get(item.getProblemId())));
            row.setAnsweredCount(answeredSet.isEmpty() ? scores.size() : answeredSet.size());
            BigDecimal sum = scores.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            row.setAvgScore(scores.isEmpty() ? BigDecimal.ZERO
                : sum.divide(new BigDecimal(scores.size()), 2, RoundingMode.HALF_UP));
            row.setFullScoreCount((int) scores.values().stream()
                .filter(v -> item.getScore() != null && v.compareTo(item.getScore()) >= 0).count());
            row.setZeroScoreCount((int) scores.values().stream().filter(v -> v.signum() == 0).count());
            if (item.getScore() != null && item.getScore().signum() > 0) {
                BigDecimal difficulty = scores.isEmpty() ? BigDecimal.ZERO
                    : sum.divide(new BigDecimal(scores.size()), 4, RoundingMode.HALF_UP)
                        .divide(item.getScore(), 4, RoundingMode.HALF_UP);
                row.setDifficulty(difficulty.setScale(2, RoundingMode.HALF_UP));
                row.setScoreRate(difficulty.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP));
                row.setDiscrimination(groupRate(high, scores, item.getScore())
                    .subtract(groupRate(low, scores, item.getScore())).setScale(2, RoundingMode.HALF_UP));
            }
            Map<String, Integer> verdicts = new LinkedHashMap<>();
            for (String verdict : perProblemVerdict.getOrDefault(item.getProblemId(), Map.of()).values()) {
                verdicts.merge(verdict, 1, Integer::sum);
            }
            row.setVerdicts(verdicts);
            row.setOptions(optionCounts.getOrDefault(item.getProblemId(), Map.of()));
            row.setSuggestion(suggest(row, scores.size()));
            vo.getItems().add(row);
        }
        return vo;
    }

    /**
     * 逐题"实际作答"的考生集合：主观/客观题看答案记录，编程题看是否交过评测。
     */
    private Map<Long, Set<Long>> answeredUsers(Long activityId, List<Long> problemIds) {
        Map<Long, Set<Long>> result = new LinkedHashMap<>();
        if (problemIds.isEmpty()) {
            return result;
        }
        List<ScjAttempt> attempts = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .select(ScjAttempt::getId, ScjAttempt::getUserId)
            .eq(ScjAttempt::getActivityId, activityId));
        if (attempts.isEmpty()) {
            return result;
        }
        Map<Long, Long> userByAttempt = new HashMap<>();
        for (ScjAttempt attempt : attempts) {
            userByAttempt.put(attempt.getId(), attempt.getUserId());
        }
        for (ScjAnswer answer : answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
            .in(ScjAnswer::getAttemptId, new ArrayList<>(userByAttempt.keySet()))
            .in(ScjAnswer::getProblemId, problemIds))) {
            Long userId = userByAttempt.get(answer.getAttemptId());
            if (userId != null) {
                result.computeIfAbsent(answer.getProblemId(), k -> new LinkedHashSet<>()).add(userId);
            }
        }
        for (ScjSubmission submission : submissionMapper.selectList(Wrappers.lambdaQuery(ScjSubmission.class)
            .select(ScjSubmission::getUserId, ScjSubmission::getProblemId)
            .eq(ScjSubmission::getActivityId, activityId)
            .in(ScjSubmission::getProblemId, problemIds))) {
            result.computeIfAbsent(submission.getProblemId(), k -> new LinkedHashSet<>()).add(submission.getUserId());
        }
        return result;
    }

    /**
     * 客观题选项分布：统计每个选项被选择的次数（按题聚合）。
     */
    private Map<Long, Map<String, Integer>> optionDistribution(Long activityId, List<ScjActivityProblem> items) {
        Map<Long, Map<String, Integer>> result = new LinkedHashMap<>();
        List<Long> problemIds = items.stream().map(ScjActivityProblem::getProblemId).toList();
        if (problemIds.isEmpty()) {
            return result;
        }
        List<Long> attemptIds = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
                .select(ScjAttempt::getId)
                .eq(ScjAttempt::getActivityId, activityId))
            .stream().map(ScjAttempt::getId).toList();
        if (attemptIds.isEmpty()) {
            return result;
        }
        Map<Long, ScjProblem> problems = new LinkedHashMap<>();
        for (ScjProblem problem : problemMapper.selectList(Wrappers.lambdaQuery(ScjProblem.class)
            .in(ScjProblem::getId, problemIds))) {
            problems.put(problem.getId(), problem);
        }
        for (ScjAnswer answer : answerMapper.selectList(Wrappers.lambdaQuery(ScjAnswer.class)
            .in(ScjAnswer::getAttemptId, attemptIds)
            .in(ScjAnswer::getProblemId, problemIds))) {
            ScjProblem problem = problems.get(answer.getProblemId());
            if (problem == null || !ObjectiveGrader.isKnown(problem.getType())
                || "programming".equals(problem.getType()) || "subjective".equals(problem.getType())) {
                continue;
            }
            Map<String, Integer> bucket = result.computeIfAbsent(answer.getProblemId(), k -> new LinkedHashMap<>());
            JSONObject payload = JSONUtil.isTypeJSONObject(answer.getPayload()) ? JSONUtil.parseObj(answer.getPayload()) : null;
            if (payload == null) {
                continue;
            }
            List<String> picked = new ArrayList<>();
            if (payload.get("keys") != null) {
                for (Object key : payload.getJSONArray("keys")) {
                    picked.add(String.valueOf(key));
                }
            } else if (payload.getStr("key") != null) {
                picked.add(payload.getStr("key"));
            }
            for (String key : picked) {
                bucket.merge(key == null ? "?" : key.trim().toUpperCase(Locale.ROOT), 1, Integer::sum);
            }
        }
        return result;
    }

    private BigDecimal groupRate(List<Long> userIds, Map<Long, BigDecimal> scores, BigDecimal maxScore) {
        if (userIds.isEmpty() || maxScore == null || maxScore.signum() == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int counted = 0;
        for (Long userId : userIds) {
            if (scores.containsKey(userId)) {
                sum = sum.add(scores.get(userId));
                counted++;
            }
        }
        if (counted == 0) {
            return BigDecimal.ZERO;
        }
        return sum.divide(new BigDecimal(counted), 4, RoundingMode.HALF_UP)
            .divide(maxScore, 4, RoundingMode.HALF_UP);
    }

    private String suggest(PaperAnalysisVo.Item row, int answered) {
        if (answered == 0) {
            return "无人作答：检查题面可达性与活动发布范围";
        }
        double p = row.getDifficulty().doubleValue();
        double d = row.getDiscrimination().doubleValue();
        if (row.getFullScoreCount() == answered && answered > 3) {
            return "全员满分：该题无区分作用，可作为送分题或加深";
        }
        if (p >= 0.9) {
            return "过易（难度系数 " + row.getDifficulty() + "）";
        }
        if (p <= 0.2) {
            return "过难（难度系数 " + row.getDifficulty() + "）：检查题面表述与测试点覆盖";
        }
        if (d < 0.2) {
            return "区分度偏低（D=" + row.getDiscrimination() + "）：高分段与低分段表现接近";
        }
        return "";
    }

    private String scoresType(Map<Long, String> verdicts) {
        return verdicts == null || verdicts.isEmpty() ? "answer" : "programming";
    }

    /**
     * 成绩导出用：逐题得分展平。
     */
    public List<Map<String, Object>> gradeExportRows(ScjActivity activity) {
        List<ScjActivityProblem> items = problems(activity.getId());
        Map<Long, String> titles = titles(items);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScjGrade grade : gradeMapper.selectList(Wrappers.lambdaQuery(ScjGrade.class)
            .eq(ScjGrade::getActivityId, activity.getId())
            .orderByDesc(ScjGrade::getScore))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", grade.getUserId());
            row.put("score", grade.getScore());
            row.put("published", grade.getPublished());
            Map<String, Object> perProblem = new LinkedHashMap<>();
            if (grade.getDetailJson() != null && JSONUtil.isTypeJSONArray(grade.getDetailJson())) {
                for (Object element : JSONUtil.parseArray(grade.getDetailJson())) {
                    JSONObject node = (JSONObject) element;
                    perProblem.put(String.valueOf(node.getLong("problemId")), node.getBigDecimal("score"));
                }
            }
            row.put("problems", perProblem);
            row.put("titles", titles);
            rows.add(row);
        }
        return rows;
    }

    public List<ScjActivityProblem> activityProblems(Long activityId) {
        return problems(activityId);
    }

    public Map<Long, String> problemTitles(List<ScjActivityProblem> items) {
        return titles(items);
    }

    /**
     * 重建派生数据：按当前提交与作答事实重算活动内所有考生的成绩。
     */
    public int recomputeAll(ScjActivity activity) {
        Set<Long> userIds = new LinkedHashSet<>();
        for (ScjAttempt attempt : attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activity.getId()))) {
            userIds.add(attempt.getUserId());
        }
        for (ScjSubmission submission : lightSubmissions(null, activity.getId())) {
            userIds.add(submission.getUserId());
        }
        for (Long userId : userIds) {
            gradeService.recompute(activity.getId(), userId);
        }
        return userIds.size();
    }

    /**
     * 题目通过率（跨活动的全局口径），供题库列表展示。
     *
     * <p>口径与 PTA 一致：{@code passRate = 判定为 AC 的提交数 / 总提交数}；
     * 得分类指标依赖活动内分值，故此处不填 {@code avgScore}。
     */
    public Map<Long, ProblemStatVo> problemStats(Collection<Long> problemIds) {
        Map<Long, ProblemStatVo> result = new LinkedHashMap<>();
        if (problemIds == null || problemIds.isEmpty()) {
            return result;
        }
        for (Long id : problemIds) {
            ProblemStatVo stat = new ProblemStatVo();
            stat.setProblemId(id);
            result.put(id, stat);
        }
        Map<Long, Set<Long>> users = new HashMap<>();
        Map<Long, Set<Long>> acceptedUsers = new HashMap<>();
        for (ScjSubmission submission : lightSubmissions(problemIds, null)) {
            ProblemStatVo stat = result.get(submission.getProblemId());
            if (stat == null) {
                continue;
            }
            stat.setSubmitCount(stat.getSubmitCount() + 1);
            users.computeIfAbsent(stat.getProblemId(), k -> new LinkedHashSet<>()).add(submission.getUserId());
            if ("AC".equals(submission.getVerdict())) {
                stat.setAcceptCount(stat.getAcceptCount() + 1);
                acceptedUsers.computeIfAbsent(stat.getProblemId(), k -> new LinkedHashSet<>()).add(submission.getUserId());
            }
        }
        for (ProblemStatVo stat : result.values()) {
            stat.setSubmitUsers(users.getOrDefault(stat.getProblemId(), Set.of()).size());
            stat.setAcceptUsers(acceptedUsers.getOrDefault(stat.getProblemId(), Set.of()).size());
            stat.setPassRate(stat.getSubmitCount() == 0 ? BigDecimal.ZERO
                : new BigDecimal(stat.getAcceptCount())
                    .multiply(HUNDRED)
                    .divide(new BigDecimal(stat.getSubmitCount()), 2, RoundingMode.HALF_UP));
        }
        return result;
    }

    private List<ProblemStatVo> activityProblemStats(Long activityId, List<ScjActivityProblem> items) {
        List<Long> ids = items.stream().map(ScjActivityProblem::getProblemId).toList();
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, ProblemStatVo> stats = new LinkedHashMap<>();
        for (Long id : ids) {
            ProblemStatVo stat = new ProblemStatVo();
            stat.setProblemId(id);
            stats.put(id, stat);
        }
        Map<Long, Map<Long, BigDecimal>> bestPerUser = new HashMap<>();
        for (ScjSubmission submission : lightSubmissions(ids, activityId)) {
            ProblemStatVo stat = stats.get(submission.getProblemId());
            if (stat == null) {
                continue;
            }
            bestPerUser.computeIfAbsent(submission.getProblemId(), k -> new HashMap<>())
                .merge(submission.getUserId(), nullSafe(submission.getScore()),
                    (a, b) -> a.compareTo(b) >= 0 ? a : b);
            stat.setSubmitCount(stat.getSubmitCount() + 1);
            if ("AC".equals(submission.getVerdict())) {
                stat.setAcceptCount(stat.getAcceptCount() + 1);
            }
        }
        Map<Long, String> titles = titles(items);
        List<ProblemStatVo> list = new ArrayList<>();
        for (ScjActivityProblem item : items) {
            ProblemStatVo stat = stats.get(item.getProblemId());
            stat.setTitle(titles.get(item.getProblemId()));
            stat.setScore(item.getScore());
            Map<Long, BigDecimal> best = bestPerUser.getOrDefault(item.getProblemId(), Map.of());
            stat.setSubmitUsers(best.size());
            stat.setAcceptUsers((int) best.values().stream()
                .filter(v -> item.getScore() == null ? v.compareTo(HUNDRED) >= 0 : v.compareTo(item.getScore()) >= 0)
                .count());
            stat.setPassRate(stat.getSubmitCount() == 0 ? BigDecimal.ZERO
                : new BigDecimal(stat.getAcceptCount())
                    .multiply(HUNDRED)
                    .divide(new BigDecimal(stat.getSubmitCount()), 2, RoundingMode.HALF_UP));
            BigDecimal sum = best.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            stat.setAvgScore(best.isEmpty() ? BigDecimal.ZERO
                : sum.divide(new BigDecimal(best.size()), 2, RoundingMode.HALF_UP));
            list.add(stat);
        }
        return list;
    }

    private List<ScjSubmission> lightSubmissions(Collection<Long> problemIds, Long activityId) {
        return submissionMapper.selectList(Wrappers.lambdaQuery(ScjSubmission.class)
            .select(ScjSubmission::getId, ScjSubmission::getProblemId, ScjSubmission::getUserId,
                ScjSubmission::getVerdict, ScjSubmission::getScore)
            .eq(activityId != null, ScjSubmission::getActivityId, activityId)
            .in(problemIds != null && !problemIds.isEmpty(), ScjSubmission::getProblemId, problemIds)
            .eq(ScjSubmission::getStatus, "finished"));
    }

    private int countSubmissions(Long activityId) {
        Long count = submissionMapper.selectCount(Wrappers.lambdaQuery(ScjSubmission.class)
            .eq(ScjSubmission::getActivityId, activityId));
        return count == null ? 0 : count.intValue();
    }

    private List<ScjActivityProblem> problems(Long activityId) {
        return activityProblemMapper.selectList(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activityId)
            .orderByAsc(ScjActivityProblem::getSortNo));
    }

    private Map<Long, String> titles(List<ScjActivityProblem> items) {
        Map<Long, String> titles = new HashMap<>();
        List<Long> ids = items.stream().map(ScjActivityProblem::getProblemId).toList();
        if (ids.isEmpty()) {
            return titles;
        }
        for (ScjProblem problem : problemMapper.selectList(Wrappers.lambdaQuery(ScjProblem.class)
            .in(ScjProblem::getId, ids))) {
            titles.put(problem.getId(), problem.getTitle());
        }
        return titles;
    }

    private List<RankingRowVo.Item> parseDetail(String detailJson, Map<Long, String> titles) {
        List<RankingRowVo.Item> list = new ArrayList<>();
        for (Map.Entry<Long, String> entry : titles.entrySet()) {
            RankingRowVo.Item item = new RankingRowVo.Item();
            item.setProblemId(entry.getKey());
            item.setTitle(entry.getValue());
            item.setScore(BigDecimal.ZERO);
            list.add(item);
        }
        if (detailJson == null || detailJson.isBlank() || !JSONUtil.isTypeJSONArray(detailJson)) {
            return list;
        }
        Map<Long, RankingRowVo.Item> byProblem = new LinkedHashMap<>();
        for (RankingRowVo.Item item : list) {
            byProblem.put(item.getProblemId(), item);
        }
        for (Object element : JSONUtil.parseArray(detailJson)) {
            JSONObject node = (JSONObject) element;
            Long problemId = node.getLong("problemId");
            if (problemId == null) {
                continue;
            }
            RankingRowVo.Item item = byProblem.get(problemId);
            if (item == null) {
                item = new RankingRowVo.Item();
                item.setProblemId(problemId);
                item.setTitle(titles.get(problemId));
                list.add(item);
                byProblem.put(problemId, item);
            }
            item.setScore(node.getBigDecimal("score") == null ? BigDecimal.ZERO : node.getBigDecimal("score"));
            item.setMaxScore(node.getBigDecimal("maxScore"));
            item.setSubmissionId(node.getLong("submissionId"));
            item.setVerdict(node.getStr("verdict"));
        }
        return list;
    }

    private List<ActivityOverviewVo.Bucket> buckets(List<ScjGrade> grades, BigDecimal totalScore) {
        int[][] ranges = {{0, 59}, {60, 69}, {70, 79}, {80, 89}, {90, Integer.MAX_VALUE}};
        String[] labels = {"0-59%", "60-69%", "70-79%", "80-89%", "90-100%"};
        int[] counts = new int[ranges.length];
        for (ScjGrade grade : grades) {
            int rate = scoreRate(grade.getScore(), totalScore);
            for (int i = 0; i < ranges.length; i++) {
                if (rate >= ranges[i][0] && rate <= ranges[i][1]) {
                    counts[i]++;
                    break;
                }
            }
        }
        List<ActivityOverviewVo.Bucket> buckets = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            buckets.add(new ActivityOverviewVo.Bucket(labels[i], counts[i]));
        }
        return buckets;
    }

    private int scoreRate(BigDecimal score, BigDecimal totalScore) {
        if (totalScore == null || totalScore.signum() == 0) {
            return 0;
        }
        return (score == null ? BigDecimal.ZERO : score)
            .multiply(HUNDRED)
            .divide(totalScore, 0, RoundingMode.DOWN)
            .intValue();
    }

    private BigDecimal nullSafe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
