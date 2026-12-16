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
 * 成绩
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_grade")
public class ScjGrade extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long userId;

    private BigDecimal score;

    /** 人工调整累计值（可正可负），已计入 score */
    private BigDecimal adjustScore;

    /** none / pending_review / reviewed */
    private String reviewState;

    private String detailJson;

    /** Y 已发布 / N 未发布 */
    private String published;

    @TableLogic
    private String delFlag;
}
