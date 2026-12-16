package org.dromara.scj.answer.domain;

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
 * 作答（客观题选项、主观题文本、程序题草稿的服务端副本）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_answer")
public class ScjAnswer extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long attemptId;

    private Long problemId;

    /** 作答内容 JSON */
    private String payload;

    private Integer wordCount;

    /** 客观题自动分 / 主观题人工终分 */
    private BigDecimal score;

    private Long scoredBy;

    private Date scoredAt;

    private Integer version;

    private Date savedAt;

    @TableLogic
    private String delFlag;
}
