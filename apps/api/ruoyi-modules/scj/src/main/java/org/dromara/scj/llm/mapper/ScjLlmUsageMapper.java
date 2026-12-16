package org.dromara.scj.llm.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.scj.llm.domain.ScjLlmUsage;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface ScjLlmUsageMapper extends BaseMapperPlus<ScjLlmUsage, ScjLlmUsage> {

    /** 与 spec §6.4 逐字一致：只算 platform、排除 blocked、落在本自然月 */
    @Select("SELECT COALESCE(SUM(cost_fen),0) FROM scj_llm_usage "
        + "WHERE user_id=#{userId} AND source='platform' AND status<>'blocked' AND create_time>=#{monthStart}")
    long sumPlatformCostFen(@Param("userId") Long userId, @Param("monthStart") LocalDateTime monthStart);

    @Select("SELECT COALESCE(SUM(prompt_tokens),0) FROM scj_llm_usage "
        + "WHERE user_id=#{userId} AND create_time>=#{monthStart}")
    long sumPromptTokens(@Param("userId") Long userId, @Param("monthStart") LocalDateTime monthStart);

    @Select("SELECT COALESCE(SUM(completion_tokens),0) FROM scj_llm_usage "
        + "WHERE user_id=#{userId} AND create_time>=#{monthStart}")
    long sumCompletionTokens(@Param("userId") Long userId, @Param("monthStart") LocalDateTime monthStart);

    @Select("SELECT model_code AS modelCode, scene, source, COUNT(*) AS calls, "
        + "COALESCE(SUM(prompt_tokens),0) AS promptTokens, COALESCE(SUM(completion_tokens),0) AS completionTokens, "
        + "COALESCE(SUM(cost_fen),0) AS costFen, SUM(token_estimated='Y') AS estimatedCalls "
        + "FROM scj_llm_usage WHERE create_time>=#{monthStart} "
        + "GROUP BY model_code, scene, source ORDER BY costFen DESC")
    List<Map<String, Object>> summary(@Param("monthStart") LocalDateTime monthStart);
}
