package org.dromara.scj.activity.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.scj.activity.domain.ScjActivityProblem;

public interface ScjActivityProblemMapper extends BaseMapperPlus<ScjActivityProblem, ScjActivityProblem> {

    /**
     * 学生可见口径：题目被非草稿活动引用，且学生是该活动任一班级的在册成员。
     * 学生端只经活动拿题，不能用可枚举的 id 直接读题库。
     * 班级口径与 {@code ActivityService.classIdsOf} 一致：以 scj_activity_class 为准，
     * 该表没有行时回退到活动自带的 class_id（历史活动只有单班列）。
     */
    @Select("SELECT COUNT(1) FROM scj_activity_problem ap "
        + "JOIN scj_activity a ON a.id = ap.activity_id AND a.del_flag = '0' AND a.status <> 'draft' "
        + "JOIN scj_class_member m ON m.user_id = #{userId} "
        + "    AND m.status = 'active' AND m.del_flag = '0' "
        + "WHERE ap.problem_id = #{problemId} AND ap.del_flag = '0' "
        + "  AND (EXISTS (SELECT 1 FROM scj_activity_class ac "
        + "               WHERE ac.activity_id = a.id AND ac.class_id = m.class_id) "
        + "       OR (NOT EXISTS (SELECT 1 FROM scj_activity_class ac2 WHERE ac2.activity_id = a.id) "
        + "           AND a.class_id = m.class_id))")
    long countStudentVisible(@Param("problemId") Long problemId, @Param("userId") Long userId);
}
