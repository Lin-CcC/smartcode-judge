package org.dromara.scj.selftest.domain;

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
 * 非计分自测的一次执行记录。
 *
 * <p>刻意不含 attemptId 与 activityId：教师对一道尚未进入任何活动的题自测时两者都不存在，
 * 而 {@code scj_submission} 把它们定成 NOT NULL，复用那张表会逼着所有成绩与排名查询
 * 补一层 kind 过滤，漏一处就把自测记录混进成绩。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_selftest_run")
public class ScjSelftestRun extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long problemId;

    /** 发起人，教师或学生 */
    private Long userId;

    /** teacher|student */
    private String actorRole;

    /** sample|all */
    private String caseScope;

    private String language;

    private String sourceCode;

    /** 本次实际跑了几个用例 */
    private Integer caseTotal;

    /** queued|running|finished|failed */
    private String status;

    private String verdict;

    private String compileOutput;

    private Date finishAt;

    private String failReason;

    @TableLogic
    private String delFlag;
}
