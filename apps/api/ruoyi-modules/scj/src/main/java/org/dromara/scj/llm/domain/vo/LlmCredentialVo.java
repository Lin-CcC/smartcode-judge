package org.dromara.scj.llm.domain.vo;

import lombok.Data;

import java.util.Date;

/**
 * 凭证对外视图：只有末 4 位与状态，没有任何可还原明文的信息。
 */
@Data
public class LlmCredentialVo {

    private Long id;

    private Long modelId;

    private String modelCode;

    private String modelName;

    private String label;

    private String keyTail;

    private String status;

    private Date lastCheckAt;

    private String lastError;
}
