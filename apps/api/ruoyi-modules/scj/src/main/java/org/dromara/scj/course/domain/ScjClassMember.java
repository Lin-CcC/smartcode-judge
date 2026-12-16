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
 * 班级成员
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_class_member")
public class ScjClassMember extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Long userId;

    /** student / assistant */
    private String memberRole;

    private String status;

    @TableLogic
    private String delFlag;
}
