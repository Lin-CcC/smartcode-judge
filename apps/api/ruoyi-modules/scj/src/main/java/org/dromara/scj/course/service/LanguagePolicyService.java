package org.dromara.scj.course.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.problem.domain.ScjProblem;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 语言判据的取数外壳。规则在 {@link LanguagePolicy} 里，这里只负责"去哪儿把三层取来"和"报错怎么说"。
 *
 * <p>存在的全部理由：提交、运行样例、教师自测三处原先各自复制了一遍
 * {@code List.of(languages.split(","))}。三层模型一加，复制份数就从三变六，
 * 改一处漏一处是必然结果。
 */
@Service
@RequiredArgsConstructor
public class LanguagePolicyService {

    private final CourseService courseService;

    public List<String> allowedFor(ScjActivity activity, ScjProblem problem) {
        String activityCsv = activity.getLanguages();
        // 活动已有自己的值（发布固化后必然如此）就不再查课程：省一次查询，
        // 更重要的是让"固化后的活动"在语义上彻底脱离课程，不给课程改动追溯已发布考试留缝。
        String courseCsv = LanguagePolicy.required(activityCsv).isEmpty() ? courseLanguages(activity) : null;
        return LanguagePolicy.resolve(problem.getLanguages(), courseCsv, activityCsv);
    }

    /** 学生侧入口用：提交、运行样例、学生自测。 */
    public void requireAllowed(ScjActivity activity, ScjProblem problem, String language) {
        if (!isProgramming(problem)) {
            return;
        }
        List<String> allowed = allowedFor(activity, problem);
        if (allowed.isEmpty()) {
            throw new ServiceException("本题目集与该题允许的语言无交集，请联系任课教师");
        }
        if (!allowed.contains(language)) {
            throw new ServiceException("本题目集要求 " + String.join("/", allowed) + "，当前使用 " + language);
        }
    }

    /**
     * 教师侧入口用：题还没进任何题目集时也要能自测，所以只按题目上限判，
     * 不套活动有效集。文案与既有提交路径保持一致。
     */
    public void requireSupported(ScjProblem problem, String language) {
        if (!isProgramming(problem)) {
            return;
        }
        if (!LanguagePolicy.required(problem.getLanguages()).contains(language)) {
            throw new ServiceException("该题不支持 " + language + " 语言");
        }
    }

    private String courseLanguages(ScjActivity activity) {
        if (activity.getCourseId() == null) {
            return null;
        }
        ScjCourse course = courseService.getById(activity.getCourseId());
        return course == null ? null : course.getLanguages();
    }

    private boolean isProgramming(ScjProblem problem) {
        String type = problem.getType() == null ? "programming" : problem.getType();
        return "programming".equals(type);
    }
}
