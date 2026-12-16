package org.dromara.scj.invite.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.scj.invite.domain.ScjInviteCode;

public interface ScjInviteCodeMapper extends BaseMapperPlus<ScjInviteCode, ScjInviteCode> {

    /**
     * 原子占用一次：只有 active 且未用满才成功；用满的同一句顺手改成 exhausted。
     * 返回 0 表示这一码在并发下已被抢满，调用方不得再自动通过。
     */
    @Update("UPDATE scj_invite_code SET used_count=used_count+1, update_time=NOW(), "
        + "status=CASE WHEN max_uses>0 AND used_count+1>=max_uses THEN 'exhausted' ELSE status END "
        + "WHERE id=#{id} AND status='active' AND (max_uses<=0 OR used_count<max_uses)")
    int consume(@Param("id") Long id);
}
