package org.dromara.scj.activity.domain;

import lombok.Data;

import java.util.Date;
import java.util.List;

/**
 * 活动保存请求
 */
@Data
public class ActivitySaveBo {

    private Long id;

    private Long courseId;

    private Long classId;

    /** 多班发布：本活动的全部教学班。为空时退回 classId 单班。 */
    private List<Long> classIds;

    private String title;

    private String kind;

    private Date startAt;

    private Date endAt;

    private Integer durationMin;

    private String settingsJson;

    /** 本题目集要求语言；空串或 null 表示继承课程默认。 */
    private String languages;

    private List<Item> problems;

    @Data
    public static class Item {
        private Long problemId;
        private java.math.BigDecimal score;
        private Integer sortNo;
    }
}
