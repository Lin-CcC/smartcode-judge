package org.dromara.scj.register.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.util.Date;

/**
 * 教师注册申请（spec §5.1）。无逻辑删除：驳回/过期都是状态，历史单据要能查。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_user_application")
public class ScjUserApplication extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String applyNo;

    private String userName;

    private String nickName;

    private String staffNo;

    private String phonenumber;

    private String email;

    private Long deptId;

    private String titleInfo;

    /** 注册自设密码的 BCrypt 值，审核通过才写进 sys_user */
    private String passwordHash;

    private Long inviteCodeId;

    /** pending / approved / rejected / expired / activated */
    private String status;

    private Long reviewerId;

    private Date reviewTime;

    private String reviewNote;

    private Long userId;

    private String ip;

    private String ua;
}
