package org.dromara.scj.llm.domain.bo;

import lombok.Data;

/**
 * 模型目录写入体。platform_key 不在此列：平台 KEY 只能走单独接口，避免与其它字段同请求被回显。
 */
@Data
public class LlmModelBo {

    private String code;

    private String displayName;

    private String baseUrl;

    private String protocol;

    /** internet / campus */
    private String networkZone;

    private String defaultForScenes;

    private String modelName;

    private Long priceIn;

    private Long priceOut;

    private String supportsByok;

    private String allowStudent;

    private Integer maxOutputTokens;

    private String enabled;

    private String remark;
}
