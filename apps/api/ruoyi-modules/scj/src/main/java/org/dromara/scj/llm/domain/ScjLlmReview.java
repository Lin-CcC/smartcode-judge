package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.math.BigDecimal;
import java.util.Date;

/**
 * LLM 评阅建议（只出建议，最终分数由人工终审决定）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_review")
public class ScjLlmReview extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long problemId;

    private Long userId;

    private Long answerId;

    private Long submissionId;

    /** subjective / code-quality */
    private String mode;

    /** local / platform / byok */
    private String source;

    /** 目录 id（local 或历史数据为空） */
    private Long modelId;

    /** 本次调用对应的台账 id */
    private Long usageId;

    /** local / openai（provider 协议，历史字段） */
    private String provider;

    private String model;

    private String promptVersion;

    /** queued/running/succeeded/failed/skipped */
    private String status;

    private String parsedJson;

    private BigDecimal confidence;

    private Integer needsHumanReview;

    private Integer latencyMs;

    private Integer tokenIn;

    private Integer tokenOut;

    private String errorCode;

    private Date finishedAt;

    @TableLogic
    private String delFlag;

    /** 展示用，不落库 */
    @TableField(exist = false)
    private String nickName;

    /** 展示用：该建议上的人工终审结果 */
    @TableField(exist = false)
    private ScjLlmReviewDecision decision;
}
