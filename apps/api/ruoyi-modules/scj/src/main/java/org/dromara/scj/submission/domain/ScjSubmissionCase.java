package org.dromara.scj.submission.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 提交的逐用例结果
 */
@Data
@TableName("scj_submission_case")
public class ScjSubmissionCase implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long submissionId;

    private Long caseId;

    private String verdict;

    private Integer timeMs;

    private Integer memoryKb;

    private String outputExcerpt;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;
}
