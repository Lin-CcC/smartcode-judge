package org.dromara.scj.exam.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.scj.exam.domain.ScjExamSeat;

public interface ScjExamSeatMapper extends BaseMapperPlus<ScjExamSeat, ScjExamSeat> {

    /** 座位是派生数据：物理删除，避免逻辑删除行继续占用 (session_id, seat_no) 唯一键。 */
    @Delete("DELETE FROM scj_exam_seat WHERE id = #{id}")
    int deleteByIdPhysical(@Param("id") Long id);
}
