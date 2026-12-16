package org.dromara.scj.grade.domain;

import lombok.Data;
import org.dromara.common.translation.annotation.Translation;
import org.dromara.common.translation.constant.TransConstant;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 成绩行（含用户昵称，避免教师端只能看到雪花 ID）。
 */
@Data
public class GradeRowVo {

    private Long activityId;
    private Long userId;

    @Translation(type = TransConstant.USER_ID_TO_NICKNAME, mapper = "userId")
    private String nickName;

    private BigDecimal score;
    private BigDecimal adjustScore;
    /** none / pending_review / reviewed */
    private String reviewState;
    /** Y 已发布 / N 未发布 */
    private String published;
    private String detailJson;
    private Date updateTime;
}
