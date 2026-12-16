package org.dromara.scj.submission.domain.vo;

import lombok.Data;
import org.dromara.common.translation.annotation.Translation;
import org.dromara.common.translation.constant.TransConstant;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 提交列表行（不含源码，对应 PTA 提交列表的列）。
 */
@Data
public class SubmissionRowVo {

    private Long id;
    private Long activityId;
    private Long attemptId;
    private Long problemId;
    private String problemTitle;
    private Long userId;

    @Translation(type = TransConstant.USER_ID_TO_NICKNAME, mapper = "userId")
    private String nickName;

    private String language;
    /** queued/judging/finished/failed */
    private String status;
    private String verdict;
    private BigDecimal score;
    private BigDecimal maxScore;
    private Integer timeMs;
    private Integer memoryKb;
    private Date createTime;
    private Date judgeAt;
}
