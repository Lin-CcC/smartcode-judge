package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.dromara.scj.selftest.service.SelftestStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("自测丢失扫描：一条批量 UPDATE 标 failed，不做补偿重投")
public class SelftestSweepTest {

    private final SelftestRunMapper runMapper = mock(SelftestRunMapper.class);
    private final org.dromara.scj.problem.service.ProblemService problemService =
        mock(org.dromara.scj.problem.service.ProblemService.class);
    private final SelftestStore store = new SelftestStore(runMapper, problemService);

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            ScjSelftestRun.class);
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<ScjSelftestRun> capturedWrapper() {
        ArgumentCaptor<LambdaUpdateWrapper<ScjSelftestRun>> captor =
            ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(runMapper).update(any(), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("返回受影响行数，且绝不逐行查出来再改")
    public void sweepsInOneBatchUpdate() {
        when(runMapper.update(any(), any())).thenReturn(3);
        assertEquals(3, store.sweepStale(60));
        verify(runMapper, times(1)).update(any(), any());
        verify(runMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("只把 queued 且已超过时限的行标成 failed")
    public void conditionsOnQueuedAndStale() {
        when(runMapper.update(any(), any())).thenReturn(1);
        store.sweepStale(60, new Date());

        LambdaUpdateWrapper<ScjSelftestRun> wrapper = capturedWrapper();
        String where = wrapper.getSqlSegment();
        assertTrue(where.contains("status") && where.contains("create_time"),
            "WHERE 段应同时限定状态与创建时间，实际为：" + where);
        // SET 的值是参数化的，字面量落在 paramNameValuePairs 而不是 getSqlSet()
        assertTrue(wrapper.getParamNameValuePairs().containsValue("failed"),
            "SET 应把状态写成 failed，实际参数为：" + wrapper.getParamNameValuePairs());
    }

    @Test
    @DisplayName("时限换算：秒要变成毫秒往回推")
    public void cutoffConvertsSeconds() {
        Date now = new Date(1_793_300_000_000L);
        assertEquals(now.getTime() - 60_000L, SelftestStore.cutoff(60, now).getTime());
        assertEquals(now.getTime() - 300_000L, SelftestStore.cutoff(300, now).getTime());
    }

    @Test
    @DisplayName("调用方给的时限一路传到扫描本身，不被写死成 60")
    public void windowFlowsIntoScan() {
        when(runMapper.update(any(), any())).thenReturn(0);
        store.sweepStale(300, new Date());
        assertTrue(capturedWrapper().getParamNameValuePairs()
                .containsValue("评测节点未在 300 秒内领取任务"),
            "fail_reason 应带上调用方给的时限");
    }

    @Test
    @DisplayName("扫描用传入的 now，不再自己读挂钟")
    public void scanUsesGivenClock() {
        when(runMapper.update(any(), any())).thenReturn(0);
        Date fixed = new Date(1_793_300_000_000L);
        store.sweepStale(60, fixed);
        assertTrue(capturedWrapper().getParamNameValuePairs().containsValue(fixed),
            "finish_at 应等于传入的时间");
    }
}
