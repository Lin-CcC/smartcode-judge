package org.dromara.scj.activity.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 作答会话
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_attempt")
public class ScjAttempt extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long userId;

    private Date startedAt;

    /** 服务端截止时间，超时自动交卷 */
    private Date deadlineAt;

    private String ipFirst;

    private String uaFirst;

    private Date lastAutosaveAt;

    private Long sessionId;

    private Date submittedAt;

    /** in_progress / submitted / graded */
    private String status;

    private BigDecimal score;

    @TableLogic
    private String delFlag;
}
