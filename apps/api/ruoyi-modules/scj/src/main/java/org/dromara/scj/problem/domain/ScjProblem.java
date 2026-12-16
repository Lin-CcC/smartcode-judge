package org.dromara.scj.problem.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 题目
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_problem")
public class ScjProblem extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private String title;

    /** programming / subjective / judgement / single / multiple / blank */
    private String type;

    private Integer difficulty;

    private String statementMd;

    private String inputSpec;

    private String outputSpec;

    /** 客观题选项 [{key,text}] */
    private String optionsJson;

    /** 客观题答案 {key}/{keys}/{value}/{blanks} */
    private String answerJson;

    /** 主观题评分标准 [{name,max,hint}] */
    private String rubricJson;

    /** 逗号分隔：python,java,c,cpp */
    private String languages;

    /** 函数题模板，{{code}} 为学生代码插入点；为空表示普通编程题 */
    private String functionTemplate;

    /** 函数题唯一可用语言 */
    private String functionLanguage;

    private Integer timeLimitMs;

    private Integer memoryLimitMb;

    /** draft / published */
    private String status;

    private Long ownerId;

    /** 程序填空题的空数（对学生暴露题面结构但不暴露答案） */
    @TableField(exist = false)
    private Integer blankCount;

    @TableLogic
    private String delFlag;
}
