package org.dromara.scj.course.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 课程
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_course")
public class ScjCourse extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String code;

    private String name;

    private String term;

    private Long teacherId;

    private String description;

    /** 课程默认要求语言，逗号分隔；空为不限。活动可用自己的值覆盖。 */
    private String languages;

    /** active / archived */
    private String status;

    @TableLogic
    private String delFlag;
}
