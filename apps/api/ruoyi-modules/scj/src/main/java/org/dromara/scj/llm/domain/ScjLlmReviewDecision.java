package org.dromara.scj.llm.domain;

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
 * 人工终审决定（accept 接受建议 / override 改分 / reject 拒绝建议）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_review_decision")
public class ScjLlmReviewDecision extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long llmReviewId;

    private Long reviewerId;

    private String decision;

    private String finalDimensionsJson;

    private BigDecimal finalScore;

    private String comment;

    @TableLogic
    private String delFlag;
}
