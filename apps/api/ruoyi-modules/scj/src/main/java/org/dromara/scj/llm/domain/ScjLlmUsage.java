package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 用量台账（spec §5.3）。只记数字与错误码，不存 prompt 与回答正文。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_usage")
public class ScjLlmUsage extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** review / chat / generate */
    private String scene;

    /** platform / byok */
    private String source;

    private Long modelId;

    /** 目录快照，目录改名后历史不失真 */
    private String modelCode;

    private Integer promptTokens;

    private Integer completionTokens;

    private String tokenEstimated;

    private Long costFen;

    private Integer latencyMs;

    /** ok / error / blocked */
    private String status;

    private String errorCode;

    private Long refActivityId;

    private Long refProblemId;

    private Long refChatId;
}
