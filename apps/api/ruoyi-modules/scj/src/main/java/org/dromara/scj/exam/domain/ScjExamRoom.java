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
 * 考场
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_exam_room")
public class ScjExamRoom extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String campus;
    private String building;
    private String roomNo;
    private Integer capacity;
    private String equipment;
    private String status;
    @TableLogic
    private String delFlag;
}
