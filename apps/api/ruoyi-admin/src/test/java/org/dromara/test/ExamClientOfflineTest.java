package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.service.UserService;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.dromara.scj.proctor.service.ExamClientService;
import org.dromara.scj.proctor.service.ExamClientTokenService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("客户端离线扫描：只落异常不改成绩")
public class ExamClientOfflineTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjExamClientSession.class);
        TableInfoHelper.initTableInfo(assistant, ScjExamIncident.class);
    }

    private final ScjExamClientSessionMapper clientMapper = mock(ScjExamClientSessionMapper.class);
    private final ScjExamIncidentMapper incidentMapper = mock(ScjExamIncidentMapper.class);
    private final ExamClientService service = new ExamClientService(
        clientMapper, incidentMapper, mock(ScjExamSeatMapper.class), mock(ActivityService.class),
        mock(ExamClientTokenService.class), mock(UserService.class), mock(UserRateGuard.class));

    @Test
    @DisplayName("超过 60 秒无心跳写入一条离线异常并抬升风险")
    public void marksOfflineOnce() {
        ScjExamClientSession client = client("none", future());
        when(clientMapper.selectList(any())).thenReturn(List.of(client));
        when(incidentMapper.selectCount(any())).thenReturn(0L);

        assertEquals(1, service.markOfflineSessions());

        ArgumentCaptor<ScjExamIncident> captor = ArgumentCaptor.forClass(ScjExamIncident.class);
        verify(incidentMapper).insert(captor.capture());
        ScjExamIncident incident = captor.getValue();
        assertEquals("client_offline", incident.getType());
        assertEquals("warn", incident.getLevel());
        assertEquals("open", incident.getStatus());
        assertEquals(77L, incident.getClientSessionId());
        assertEquals(45L, incident.getSessionId());
        assertEquals(9001L, incident.getUserId());
        assertEquals("warn", client.getRiskLevel());
    }

    @Test
    @DisplayName("已有未处理离线异常时不重复落单")
    public void skipsWhenOpenIncidentExists() {
        when(clientMapper.selectList(any())).thenReturn(List.of(client("none", future())));
        when(incidentMapper.selectCount(any())).thenReturn(1L);

        assertEquals(0, service.markOfflineSessions());
        verify(incidentMapper, never()).insert(any(ScjExamIncident.class));
    }

    @Test
    @DisplayName("令牌已过期时标记 expired 且不写离线异常")
    public void expiredTokenMarksExpired() {
        ScjExamClientSession client = client("none", new Date(System.currentTimeMillis() - 1000L));
        when(clientMapper.selectList(any())).thenReturn(List.of(client));

        assertEquals(0, service.markOfflineSessions());
        verify(clientMapper).update(any(), any());
        verify(incidentMapper, never()).insert(any(ScjExamIncident.class));
    }

    @Test
    @DisplayName("已处于 critical 的客户端不会被离线事件降级")
    public void keepsHigherRisk() {
        ScjExamClientSession client = client("critical", future());
        when(clientMapper.selectList(any())).thenReturn(List.of(client));
        when(incidentMapper.selectCount(any())).thenReturn(0L);

        service.markOfflineSessions();
        assertEquals("critical", client.getRiskLevel());
    }

    @Test
    @DisplayName("没有超时客户端时不做任何写入")
    public void noClientsNoWrites() {
        when(clientMapper.selectList(any())).thenReturn(List.of());
        assertEquals(0, service.markOfflineSessions());
        verify(clientMapper, never()).updateById(any(ScjExamClientSession.class));
        verify(incidentMapper, never()).insert(any(ScjExamIncident.class));
    }

    private Date future() {
        return new Date(System.currentTimeMillis() + 3_600_000L);
    }

    private ScjExamClientSession client(String risk, Date tokenExpiresAt) {
        ScjExamClientSession client = new ScjExamClientSession();
        client.setId(77L);
        client.setSessionId(45L);
        client.setActivityId(133L);
        client.setUserId(9001L);
        client.setStatus("authorized");
        client.setRiskLevel(risk);
        client.setTokenExpiresAt(tokenExpiresAt);
        client.setLastSeenAt(new Date(System.currentTimeMillis() - 120_000L));
        return client;
    }
}
