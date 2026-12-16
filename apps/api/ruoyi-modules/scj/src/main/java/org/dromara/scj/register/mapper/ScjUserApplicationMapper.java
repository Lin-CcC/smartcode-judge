package org.dromara.scj.register.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.scj.register.domain.ScjUserApplication;

/**
 * 审核动作一律写成带 {@code status='pending'} 条件的 UPDATE：
 * 重复点击/并发审核时第二次影响 0 行，由服务层返回「该申请已处理」，不会建出第二个账号。
 */
public interface ScjUserApplicationMapper extends BaseMapperPlus<ScjUserApplication, ScjUserApplication> {

    @Update("UPDATE scj_user_application SET status='approved', reviewer_id=#{reviewerId}, "
        + "review_time=NOW(), user_id=#{userId}, update_by=#{reviewerId}, update_time=NOW() "
        + "WHERE id=#{id} AND status='pending'")
    int markApproved(@Param("id") Long id, @Param("reviewerId") Long reviewerId, @Param("userId") Long userId);

    @Update("UPDATE scj_user_application SET status='rejected', reviewer_id=#{reviewerId}, "
        + "review_time=NOW(), review_note=#{note}, update_by=#{reviewerId}, update_time=NOW() "
        + "WHERE id=#{id} AND status='pending'")
    int markRejected(@Param("id") Long id, @Param("reviewerId") Long reviewerId, @Param("note") String note);

    @Update("UPDATE scj_user_application SET status='expired', update_time=NOW() "
        + "WHERE id=#{id} AND status='pending'")
    int markExpired(@Param("id") Long id);

    /** 批量标记过期：读取待审队列前先落一次，避免把早过期的单子当成还能通过。 */
    @Update("UPDATE scj_user_application SET status='expired', update_time=NOW() "
        + "WHERE status='pending' AND create_time < DATE_SUB(NOW(), INTERVAL #{days} DAY)")
    int expireStale(@Param("days") int days);
}
