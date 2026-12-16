package org.dromara.scj.proctor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * 正式考试客户端门禁：场次开启 {@code client_required} 时，必须先完成扫码或密码授权才能开考。
 *
 * <p>只有已授权且令牌未过期的客户端会话才算数——仅有开考意图（pending）不算。
 */
@Component
@RequiredArgsConstructor
public class ExamClientGate {

    private final ScjExamClientSessionMapper clientSessionMapper;

    public void requireAuthorized(ScjExamSession session, Long userId) {
        if (session == null || !"1".equals(session.getClientRequired())) {
            return;
        }
        ScjExamClientSession client = clientSessionMapper.selectOne(Wrappers.lambdaQuery(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getSessionId, session.getId())
            .eq(ScjExamClientSession::getUserId, userId)
            .last("limit 1"));
        if (client == null || !"authorized".equals(client.getStatus())) {
            throw new ServiceException("本场考试必须通过考试客户端入场，请先扫码授权或输入考试密码");
        }
        if (client.getTokenExpiresAt() == null || client.getTokenExpiresAt().before(new Date())) {
            throw new ServiceException("考试客户端授权已过期，请重新扫码或输入考试密码");
        }
    }

    public boolean isAuthorized(Long sessionId, Long userId) {
        ScjExamClientSession client = clientSessionMapper.selectOne(Wrappers.lambdaQuery(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getSessionId, sessionId)
            .eq(ScjExamClientSession::getUserId, userId)
            .last("limit 1"));
        return client != null && "authorized".equals(client.getStatus())
            && client.getTokenExpiresAt() != null && client.getTokenExpiresAt().after(new Date());
    }
}
