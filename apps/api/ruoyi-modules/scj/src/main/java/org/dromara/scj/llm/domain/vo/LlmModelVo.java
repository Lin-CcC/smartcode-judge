package org.dromara.scj.llm.domain.vo;

import lombok.Data;

import java.util.Date;

/**
 * 目录对外视图：{@code platformKey} 不在此类里——想泄露都拿不到（spec §8 L-01）。
 */
@Data
public class LlmModelVo {

    private Long id;

    private String code;

    private String displayName;

    private String baseUrl;

    private String protocol;

    private String networkZone;

    private String probeStatus;

    private Date probeAt;

    private Integer probeLatencyMs;

    private String probeError;

    private String defaultForScenes;

    private String modelName;

    private Long priceIn;

    private Long priceOut;

    private String supportsByok;

    private String allowStudent;

    private Integer maxOutputTokens;

    private String enabled;

    private String remark;

    /** 是否已配置平台 KEY，供管理端显示"已设置/未设置"而无需回显内容 */
    private Boolean hasPlatformKey;
}
