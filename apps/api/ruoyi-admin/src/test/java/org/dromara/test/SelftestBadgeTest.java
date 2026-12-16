package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.selftest.domain.ScjSelftestRun;
import org.dromara.scj.selftest.mapper.SelftestRunMapper;
import org.dromara.scj.selftest.service.SelftestStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("自检通过徽章：只认晚于题目最后一次变更的全 AC 教师自测")
public class SelftestBadgeTest {

    private final SelftestRunMapper runMapper = mock(SelftestRunMapper.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final SelftestStore store = new SelftestStore(runMapper, problemService);

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            ScjSelftestRun.class);
    }

    private static Date at(String local) {
        return Date.from(LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant());
    }

    private ScjProblem problemWithUpdate(String time) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setOwnerId(1L);
        p.setUpdateTime(time == null ? null : at(time));
        return p;
    }

    private ScjProblemCase caseWithUpdate(String time) {
        ScjProblemCase c = new ScjProblemCase();
        c.setId(31L);
        c.setUpdateTime(time == null ? null : at(time));
        return c;
    }

    private ScjSelftestRun passedRun(String createTime) {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setId(5L);
        run.setVerdict("AC");
        run.setCreateTime(at(createTime));
        return run;
    }

    private void givenProblemAndCases(String problemTime, String caseTime) {
        when(problemService.getById(7L)).thenReturn(problemWithUpdate(problemTime));
        when(problemService.listCases(7L)).thenReturn(List.of(caseWithUpdate(caseTime)));
    }

    @Test
    @DisplayName("AC 之后改了期望输出，徽章必须灭")
    public void changeAfterPassInvalidatesBadge() {
        givenProblemAndCases("2026-06-02T09:00:00", "2026-06-01T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(passedRun("2026-06-01T10:00:00"));
        assertFalse(store.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("AC 晚于题面与用例的所有变更，徽章亮")
    public void passAfterChangeShowsBadge() {
        givenProblemAndCases("2026-06-02T09:00:00", "2026-06-05T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(passedRun("2026-06-06T10:00:00"));
        assertTrue(store.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("用例变更比题面更晚时取更晚的那个作基准")
    public void caseChangeIsTheLaterBaseline() {
        givenProblemAndCases("2026-06-20T00:00:00", "2026-06-01T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(passedRun("2026-06-10T10:00:00"));
        assertFalse(store.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("题面与用例都没有变更时间的历史数据按未自检处理")
    public void missingChangeTimeMeansNotVerified() {
        givenProblemAndCases(null, null);
        when(runMapper.selectOne(any())).thenReturn(passedRun("2026-06-05T10:00:00"));
        assertFalse(store.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("没有任何全 AC 的教师自测时不亮")
    public void noPassedRunMeansNotVerified() {
        givenProblemAndCases("2026-06-02T09:00:00", "2026-06-01T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(null);
        assertFalse(store.hasPassedSinceChange(7L));
    }

    /**
     * 筛选条件全写在 SQL 里，mock 掉 mapper 后"删掉一个 eq"是不会让任何断言变红的。
     * 这里直接钉 WHERE 段，防止徽章被放宽成"学生的样例自测也算通过"或"跑过一半也算"。
     */
    @Test
    @DisplayName("徽章只认教师、全量、已完成、AC 四个条件同时成立")
    public void queryFiltersOnAllFourConditions() {
        givenProblemAndCases("2026-06-02T09:00:00", "2026-06-01T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(null);
        store.hasPassedSinceChange(7L);

        ArgumentCaptor<LambdaQueryWrapper<ScjSelftestRun>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(runMapper).selectOne(captor.capture());
        String where = captor.getValue().getSqlSegment();
        for (String column : List.of("problem_id", "actor_role", "case_scope", "status", "verdict")) {
            assertTrue(where.contains(column), "WHERE 应包含 " + column + "，实际为：" + where);
        }
    }

    @Test
    @DisplayName("教师自测按创建时间倒序取最近一次")
    public void queryOrdersByCreateTimeDesc() {
        givenProblemAndCases("2026-06-02T09:00:00", "2026-06-01T08:00:00");
        when(runMapper.selectOne(any())).thenReturn(null);
        store.hasPassedSinceChange(7L);

        ArgumentCaptor<LambdaQueryWrapper<ScjSelftestRun>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(runMapper).selectOne(captor.capture());
        String where = captor.getValue().getSqlSegment();
        assertTrue(where.toUpperCase().contains("ORDER BY") && where.contains("create_time"),
            "应按创建时间排序，实际为：" + where);
    }
}
