package org.dromara.scj.course.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 编程语言有效集的唯一权威判据：题目是技术上限，课程是默认要求，活动是本次要求。
 *
 * <p>刻意做成不读库、不读时钟的纯函数——三层优先级和交集规则很容易写反，而它一旦错了，
 * 学生在考场上要么交不了卷、要么用了没被允许的语言还照样过。
 *
 * <p>解析与保存的容错度是故意不同的：{@link #required} 丢弃未知 token（防历史脏数据炸掉判据），
 * {@link #normalizeRequired} 拒绝未知 token（防教师写了 csharp 却被静默忽略，还以为限制生效了）。
 */
public final class LanguagePolicy {

    /** 与 scj_problem.languages 的 DDL 默认值逐字同序 */
    public static final List<String> FULL = List.of("python", "java", "c", "cpp");

    private LanguagePolicy() {
    }

    public static boolean supported(String language) {
        return language != null && FULL.contains(language);
    }

    /** 拆分、去空白、去重、丢弃未知，保持给定顺序 */
    public static List<String> required(String csv) {
        if (StringUtils.isBlank(csv)) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String value = token.trim();
            if (!value.isEmpty() && FULL.contains(value)) {
                seen.add(value);
            }
        }
        return new ArrayList<>(seen);
    }

    /** 有效语言集：(活动 ?? 课程 ?? 不限) ∩ 题目上限，顺序按题目声明。 */
    public static List<String> resolve(String problemCsv, String courseCsv, String activityCsv) {
        List<String> cap = required(problemCsv);
        if (cap.isEmpty()) {
            cap = FULL;
        }
        List<String> course = required(courseCsv);
        List<String> activity = required(activityCsv);
        List<String> want = !activity.isEmpty() ? activity : (!course.isEmpty() ? course : null);
        if (want == null) {
            return cap;
        }
        Set<String> wanted = new LinkedHashSet<>(want);
        List<String> allowed = new ArrayList<>();
        for (String language : cap) {
            if (wanted.contains(language)) {
                allowed.add(language);
            }
        }
        return allowed;
    }

    /** 写库前用：空白等于不限返回 null，未知 token 直接拒绝。 */
    public static String normalizeRequired(String csv) {
        if (StringUtils.isBlank(csv)) {
            return null;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String value = token.trim();
            if (value.isEmpty()) {
                continue;
            }
            if (!FULL.contains(value)) {
                throw new ServiceException("未知语言：" + value);
            }
            seen.add(value);
        }
        return seen.isEmpty() ? null : String.join(",", seen);
    }
}
