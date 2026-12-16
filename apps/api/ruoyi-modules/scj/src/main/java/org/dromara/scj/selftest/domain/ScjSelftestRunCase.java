package org.dromara.scj.selftest.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/**
 * 自测的逐用例结果。
 *
 * <p>{@code sortNo} 与 {@code sampleFlag} 是**入队那一刻**的快照，不是回查题库得到的：
 * 教师可能在用例跑完之前就把某条样例改成了隐藏点，回调时回查会让历史结果的解释发生漂移。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_selftest_run_case")
public class ScjSelftestRunCase extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long runId;

    private Long caseId;

    private Integer sortNo;

    /** Y 样例 / N 隐藏 */
    private String sampleFlag;

    /** 入队时先占位，回收后写真实判定 */
    private String verdict;

    private Integer timeMs;

    private Integer memoryKb;

    private String outputExcerpt;

    @TableLogic
    private String delFlag;
}
