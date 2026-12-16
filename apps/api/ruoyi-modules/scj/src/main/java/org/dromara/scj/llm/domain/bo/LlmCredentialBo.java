package org.dromara.scj.llm.domain.bo;

import lombok.Data;

@Data
public class LlmCredentialBo {

    private Long modelId;

    /** 明文只在这一层出现，入库前立即加密 */
    private String apiKey;

    private String label;
}
