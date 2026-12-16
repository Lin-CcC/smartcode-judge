package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 数据外发同意记录（spec §5.5）。只追加，不更新、不删除；表上也就没有 update_* 列。
 */
@Data
@TableName("scj_llm_consent")
public class ScjLlmConsent implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** review / chat / generate */
    private String scene;

    private String policyVersion;

    private String ip;

    private String ua;

    private Date createTime;
}
