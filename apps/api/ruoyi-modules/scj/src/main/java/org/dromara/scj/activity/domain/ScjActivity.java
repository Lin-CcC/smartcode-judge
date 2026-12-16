package org.dromara.scj.activity.domain;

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
import java.util.List;

/**
 * 练习 / 作业 / 考试
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_activity")
public class ScjActivity extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long classId;

    /** 多班归属，列表响应填充；库表以 scj_activity_class 为准。 */
    @TableField(exist = false)
    private List<Long> classIds;

    /** classIds 对应的班级名称，列表页直接展示。 */
    @TableField(exist = false)
    private List<String> classNames;

    private String title;

    /** practice / homework / exam */
    private String kind;

    private Date startAt;

    private Date endAt;

    private Integer durationMin;

    /** draft / published / closed */
    private String status;

    private String settingsJson;

    /** 本题目集要求语言；发布时固化，空为不限。 */
    private String languages;

    @TableLogic
    private String delFlag;
}
