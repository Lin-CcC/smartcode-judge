package org.dromara.scj.activity.service;

import java.util.Date;

/**
 * 学生端"活跃题目集"分区。
 *
 * <p>刻意做成不读时钟、不读库的纯函数：分区错一次，学生可能就是整晚找不到该交的作业，
 * 所以四种边界（手动关闭、恰好开始、恰好结束、时间为空）必须能被逐个钉死。
 *
 * <p>比较符与提交侧保持一致（{@code now.after(endAt)} 才算过期），否则会出现
 * 列表说"进行中"、点进去提交却说"活动已结束"的自相矛盾。
 */
public enum ActivityPhase {

    UPCOMING, ACTIVE, CLOSED;

    public static ActivityPhase of(Date startAt, Date endAt, String status, Date now) {
        if ("closed".equals(status)) {
            return CLOSED;
        }
        if (startAt != null && now.before(startAt)) {
            return UPCOMING;
        }
        if (endAt != null && now.after(endAt)) {
            return CLOSED;
        }
        return ACTIVE;
    }
}
