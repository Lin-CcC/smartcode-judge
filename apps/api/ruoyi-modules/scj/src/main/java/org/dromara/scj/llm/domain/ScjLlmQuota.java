package org.dromara.scj.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 配额覆盖（spec §5.4）。只存覆盖行；没有行时取全局配置。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_llm_quota")
public class ScjLlmQuota extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 当前只支持 user */
    private String scope;

    private Long scopeId;

    /** yyyy-MM，* 表示长期 */
    private String period;

    /** 0 表示不限 */
    private Long limitFen;
}
