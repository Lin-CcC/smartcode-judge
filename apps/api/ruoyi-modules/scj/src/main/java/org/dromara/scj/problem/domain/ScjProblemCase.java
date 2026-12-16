package org.dromara.scj.problem.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.math.BigDecimal;

/**
 * 测试用例
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_problem_case")
public class ScjProblemCase extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long problemId;

    private String inputData;

    private String expectedOutput;

    private BigDecimal score;

    private Integer sortNo;

    /** Y 样例 / N 隐藏 */
    private String sampleFlag;

    @TableLogic
    private String delFlag;
}
