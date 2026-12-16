package org.dromara.scj.proctor.domain;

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
 * 考试入场一次性密码：只存 BCrypt 哈希，明文仅生成时返回一次。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_entry_code")
public class ScjExamEntryCode extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sessionId;
    private Long activityId;
    private Long userId;
    /** BCrypt 哈希 */
    private String codeHash;
    /** active/used/revoked/expired */
    private String status;
    private Integer attempts;
    private Long issuedBy;
    private Date issuedAt;
    private Date usedAt;
    private Date expiresAt;

    @TableLogic
    private String delFlag;
}
