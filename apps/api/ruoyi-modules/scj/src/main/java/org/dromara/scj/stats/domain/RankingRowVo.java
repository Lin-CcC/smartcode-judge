package org.dromara.scj.stats.domain;

import lombok.Data;
import org.dromara.common.translation.annotation.Translation;
import org.dromara.common.translation.constant.TransConstant;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 排名行（对应 PTA 排名表：序号/排名/用户/分数/逐题得分/开始时间）。
 */
@Data
public class RankingRowVo {

    private Integer rank;
    private Long userId;

    @Translation(type = TransConstant.USER_ID_TO_NICKNAME, mapper = "userId")
    private String nickName;

    private BigDecimal score = BigDecimal.ZERO;
    /** 作答状态：in_progress/submitted/graded，null 表示未开始 */
    private String status;
    private Date startedAt;
    private Date submittedAt;

    private List<Item> problems = new ArrayList<>();

    @Data
    public static class Item {
        private Long problemId;
        private String title;
        private BigDecimal score = BigDecimal.ZERO;
        private BigDecimal maxScore;
        private String verdict;
        private Long submissionId;
    }
}
