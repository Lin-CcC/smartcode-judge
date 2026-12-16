package org.dromara.scj.grade.domain;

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
 * 成绩调整留痕（每次调分一行，只增不改）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_grade_adjustment")
public class ScjGradeAdjustment extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long gradeId;

    private Long activityId;

    private Long userId;

    private Long problemId;

    private BigDecimal delta;

    private String reason;

    private Long operatorId;

    @TableLogic
    private String delFlag;
}
