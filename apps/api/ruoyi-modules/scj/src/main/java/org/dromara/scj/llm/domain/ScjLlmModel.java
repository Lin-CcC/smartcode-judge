package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.util.Date;

/**
 * LLM 模型目录（spec §5.3）。platform_key 是密文，任何对外响应都不得携带。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_model")
public class ScjLlmModel extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String code;

    private String displayName;

    private String baseUrl;

    private String protocol;

    /** internet / campus */
    private String networkZone;

    /** unprobed / passed / failed */
    private String probeStatus;

    private Date probeAt;

    private Integer probeLatencyMs;

    private String probeError;

    private String defaultForScenes;

    private String modelName;

    /** AES-GCM 密文；等值于 L-01 的"永不回传明文" */
    private String platformKey;

    private Long priceIn;

    private Long priceOut;

    private String supportsByok;

    private String allowStudent;

    private Integer maxOutputTokens;

    private String enabled;

    private String remark;

    @TableLogic
    private String delFlag;
}
