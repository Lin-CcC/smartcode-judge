package org.dromara.scj.invite.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.util.Date;

/**
 * 院系邀请码（spec §5.1）。使用明细不建表：申请单上的 invite_code_id 即凭证。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_invite_code")
public class ScjInviteCode extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String code;

    private String roleKey;

    private Long deptId;

    private Integer maxUses;

    private Integer usedCount;

    private Date validUntil;

    /** active / exhausted / expired / revoked */
    private String status;

    private Long creatorId;

    private String remark;
}
