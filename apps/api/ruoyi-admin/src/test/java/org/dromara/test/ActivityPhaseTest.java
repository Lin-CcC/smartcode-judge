package org.dromara.test;

import org.dromara.scj.activity.service.ActivityPhase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("dev")
@DisplayName("学生端题目集分区：phase 只由服务端时间窗与状态决定")
public class ActivityPhaseTest {

    private static final Date S = at("2026-06-01T00:00:00");
    private static final Date E = at("2026-06-30T00:00:00");

    private static Date at(String local) {
        return Date.from(LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    @DisplayName("教师手动关闭优先于时间窗")
    public void closedStatusWins() {
        assertEquals(ActivityPhase.CLOSED,
            ActivityPhase.of(S, at("2099-01-01T00:00:00"), "closed", at("2026-06-15T00:00:00")));
    }

    @Test
    @DisplayName("早于开始算未开始")
    public void beforeStartIsUpcoming() {
        assertEquals(ActivityPhase.UPCOMING,
            ActivityPhase.of(S, E, "published", at("2026-05-31T23:59:59")));
    }

    @Test
    @DisplayName("恰好等于开始时刻算进行中")
    public void startBoundaryIsActive() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(S, E, "published", S));
    }

    @Test
    @DisplayName("恰好等于结束时刻仍算进行中，与提交侧 now.after(endAt) 同口径")
    public void endBoundaryIsActive() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(S, E, "published", E));
    }

    @Test
    @DisplayName("晚于结束时刻算已结束")
    public void afterEndIsClosed() {
        assertEquals(ActivityPhase.CLOSED,
            ActivityPhase.of(S, E, "published", at("2026-06-30T00:00:01")));
    }

    @Test
    @DisplayName("无开始时间等于发布即开始")
    public void nullStartMeansStarted() {
        assertEquals(ActivityPhase.ACTIVE,
            ActivityPhase.of(null, E, "published", at("2026-06-15T00:00:00")));
    }

    @Test
    @DisplayName("无结束时间等于不过期")
    public void nullEndNeverExpires() {
        assertEquals(ActivityPhase.ACTIVE,
            ActivityPhase.of(S, null, "published", at("2099-01-01T00:00:00")));
    }

    @Test
    @DisplayName("两端皆空算进行中")
    public void bothNullActive() {
        assertEquals(ActivityPhase.ACTIVE,
            ActivityPhase.of(null, null, "published", at("2026-06-15T00:00:00")));
    }
}
