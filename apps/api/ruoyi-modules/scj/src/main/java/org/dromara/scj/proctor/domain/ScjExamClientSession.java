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
 * 考试客户端会话：一名考生在一场考试中的设备、授权与令牌状态。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_client_session")
public class ScjExamClientSession extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;
    private Long sessionId;
    private Long userId;
    /** 安装实例哈希，不采集硬件序列号 */
    private String deviceId;
    private String clientVersion;
    private String osVersion;
    /** qr/password/resume */
    private String entryMode;
    /** pending/authorized/rejected/ended/expired */
    private String status;
    private String consentVersion;
    private Date consentAt;
    private Long authorizedBy;
    private Date authorizedAt;
    /** 令牌 SHA-256，不存明文 */
    private String clientTokenHash;
    private Date tokenExpiresAt;
    private Date qrRotatedAt;
    private Date lastSeenAt;
    private Date endedAt;
    /** none/info/warn/critical */
    private String riskLevel;

    @TableLogic
    private String delFlag;
}
