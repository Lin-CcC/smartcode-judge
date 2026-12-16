package org.dromara.scj.activity.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 活动与教学班多对多。scj_activity.class_id 是主班，本表是真实归属。
 */
@Data
@TableName("scj_activity_class")
public class ScjActivityClass implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long classId;

    private Date createTime;
}
