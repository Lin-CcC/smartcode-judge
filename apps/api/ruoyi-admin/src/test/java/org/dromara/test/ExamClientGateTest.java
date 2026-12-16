package org.dromara.test;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.dromara.scj.proctor.service.ExamClientGate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("考试客户端门禁：未授权的客户端考试不能开考")
public class ExamClientGateTest {

    private final ScjExamClientSessionMapper mapper = mock(ScjExamClientSessionMapper.class);
    private final ExamClientGate gate = new ExamClientGate(mapper);

    @Test
    @DisplayName("未启用客户端门禁的场次直接放行")
    public void optionalSessionPasses() {
        ScjExamSession session = session("0");
        assertDoesNotThrow(() -> gate.requireAuthorized(session, 9001L));
        verify(mapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("无客户端会话时拒绝开考")
    public void missingSessionRejected() {
        when(mapper.selectOne(any())).thenReturn(null);
        assertThrows(ServiceException.class, () -> gate.requireAuthorized(session("1"), 9001L));
    }

    @Test
    @DisplayName("会话未授权时拒绝开考")
    public void pendingSessionRejected() {
        ScjExamClientSession client = client("pending", new Date(System.currentTimeMillis() + 3_600_000L));
        when(mapper.selectOne(any())).thenReturn(client);
        assertThrows(ServiceException.class, () -> gate.requireAuthorized(session("1"), 9001L));
    }

    @Test
    @DisplayName("令牌过期的已授权会话拒绝开考")
    public void expiredTokenRejected() {
        ScjExamClientSession client = client("authorized", new Date(System.currentTimeMillis() - 1000L));
        when(mapper.selectOne(any())).thenReturn(client);
        assertThrows(ServiceException.class, () -> gate.requireAuthorized(session("1"), 9001L));
    }

    @Test
    @DisplayName("已授权且令牌有效时放行")
    public void authorizedSessionPasses() {
        ScjExamClientSession client = client("authorized", new Date(System.currentTimeMillis() + 3_600_000L));
        when(mapper.selectOne(any())).thenReturn(client);
        assertDoesNotThrow(() -> gate.requireAuthorized(session("1"), 9001L));
    }

    private ScjExamSession session(String clientRequired) {
        ScjExamSession session = new ScjExamSession();
        session.setId(45L);
        session.setActivityId(123L);
        session.setClientRequired(clientRequired);
        return session;
    }

    private ScjExamClientSession client(String status, Date tokenExpiresAt) {
        ScjExamClientSession client = new ScjExamClientSession();
        client.setId(7L);
        client.setSessionId(45L);
        client.setUserId(9001L);
        client.setStatus(status);
        client.setTokenExpiresAt(tokenExpiresAt);
        return client;
    }
}
