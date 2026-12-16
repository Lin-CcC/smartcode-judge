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
 * 监考安排
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_invigilator")
public class ScjExamInvigilator extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sessionId;
    private Long userId;
    /** chief/patrol/tech */
    private String role;
    private String status;
    private Date checkinAt;
    @TableLogic
    private String delFlag;
}
