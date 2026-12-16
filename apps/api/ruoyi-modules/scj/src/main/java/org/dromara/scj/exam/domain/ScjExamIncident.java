package org.dromara.scj.exam.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;
import java.util.Date;

/**
 * 监考事件（断线、切屏、粘贴异常、超时未交等）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_incident")
public class ScjExamIncident extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private Long activityId;

    private Long userId;

    /** 考试客户端会话（Web 端事件为空） */
    private Long clientSessionId;

    /** offline/reconnect/blur/paste/multi_tab/no_answer/late_checkin/force_submit/client_* */
    private String type;

    /** info/warn/critical */
    private String level;

    private String detail;

    /** open/handled */
    private String status;

    private Long handledBy;

    private Date handledAt;

    @TableField(exist = false)
    private String nickName;

    @TableLogic
    private String delFlag;
}
