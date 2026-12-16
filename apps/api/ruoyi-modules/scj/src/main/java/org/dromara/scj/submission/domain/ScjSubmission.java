package org.dromara.scj.submission.domain;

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
 * 代码提交
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_submission")
public class ScjSubmission extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long attemptId;

    private Long activityId;

    private Long problemId;

    private Long userId;

    private String language;

    private String sourceCode;

    /** queued / judging / finished / failed */
    private String status;

    /** AC/WA/TLE/MLE/RE/CE/OLE/PE/SE */
    private String verdict;

    private BigDecimal score;

    private Integer timeMs;

    private Integer memoryKb;

    private String compileOutput;

    private Date judgeAt;

    @TableLogic
    private String delFlag;
}
