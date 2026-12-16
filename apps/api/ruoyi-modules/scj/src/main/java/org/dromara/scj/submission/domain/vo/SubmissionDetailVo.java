package org.dromara.scj.submission.domain.vo;

import lombok.Data;
import org.dromara.common.translation.annotation.Translation;
import org.dromara.common.translation.constant.TransConstant;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 提交详情（证据页）：资源用量“已用/上限”+ 测试点表 + 源码 + 编译输出。
 * 对应竞品分析 EV-11 与第 14.10 条。
 */
@Data
public class SubmissionDetailVo {

    private Long id;
    private Long activityId;
    private Long attemptId;
    private Long problemId;
    private String problemTitle;
    private Long userId;

    @Translation(type = TransConstant.USER_ID_TO_NICKNAME, mapper = "userId")
    private String nickName;

    private String language;
    private String status;
    private String verdict;

    private BigDecimal score;
    private BigDecimal maxScore;

    private Integer timeMs;
    private Integer timeLimitMs;
    private Integer memoryKb;
    private Integer memoryLimitMb;

    private Date createTime;
    private Date judgeAt;

    private String sourceCode;
    private String compileOutput;

    private List<SubmissionCaseVo> cases = new ArrayList<>();
}
