package org.dromara.scj.problem.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 题目参考解。
 *
 * <p>它的用途不是"给学生看答案"，而是让教师在出题阶段验证题面、测试数据与期望输出
 * 三者是否自洽：一份参考解跑不出全 AC，要么参考解错，要么测试数据错。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_problem_solution")
public class ScjProblemSolution extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long problemId;

    /** c/cpp/java/python */
    private String language;

    private String sourceCode;

    @TableLogic
    private String delFlag;
}
