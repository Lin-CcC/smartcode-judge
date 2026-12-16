package org.dromara.scj.exam.domain;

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
 * 考试场次
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_session")
public class ScjExamSession extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;
    private Long classId;
    private Long roomId;
    private Date startAt;
    private Date endAt;
    private Integer durationMin;
    private Integer capacity;
    /** draft/published/closed */
    private String status;
    private Date publishedAt;
    /** 1=必须经考试客户端授权入场 */
    private String clientRequired;
    @TableLogic
    private String delFlag;
}
