package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.util.Date;

/**
 * 用户自带的 LLM KEY（spec §5.2）。物理删除，不做逻辑删；api_key_enc 永不出现在响应里。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_credential")
public class ScjLlmCredential extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long modelId;

    private String label;

    private String apiKeyEnc;

    /** 末 4 位，仅用于回显 */
    private String keyTail;

    /** unverified / valid / invalid */
    private String status;

    private Date lastCheckAt;

    private String lastError;
}
