package org.dromara.scj.proctor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.proctor.domain.ScjExamClientSession;
import org.dromara.scj.proctor.mapper.ScjExamClientSessionMapper;
import org.dromara.scj.proctor.support.ExamClientPolicy;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Date;

/**
 * 客户端令牌：明文只返回一次，服务端只存 SHA-256，Redis 键值只放会话主键。
 */
@Service
@RequiredArgsConstructor
public class ExamClientTokenService {

    private static final String TOKEN_KEY = "scj:exam:client-token:";
    private static final Duration TOKEN_TTL = Duration.ofHours(4);

    private final ScjExamClientSessionMapper clientSessionMapper;

    public String issue(ScjExamClientSession client) {
        String previous = client.getClientTokenHash();
        String token = ExamClientPolicy.randomHex(24);
        String hash = ExamClientPolicy.sha256Hex(token);
        Date expiresAt = new Date(System.currentTimeMillis() + TOKEN_TTL.toMillis());
        clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getId, client.getId())
            .set(ScjExamClientSession::getClientTokenHash, hash)
            .set(ScjExamClientSession::getTokenExpiresAt, expiresAt));
        client.setClientTokenHash(hash);
        client.setTokenExpiresAt(expiresAt);
        if (StringUtils.isNotBlank(previous)) {
            RedisUtils.deleteObject(TOKEN_KEY + previous);
        }
        RedisUtils.setCacheObject(TOKEN_KEY + hash, String.valueOf(client.getId()), TOKEN_TTL);
        return token;
    }

    public ScjExamClientSession resolve(String token) {
        if (StringUtils.isBlank(token)) {
            throw new ServiceException("缺少考试客户端令牌", 401);
        }
        String hash = ExamClientPolicy.sha256Hex(token.trim());
        String value = RedisUtils.getCacheObject(TOKEN_KEY + hash);
        if (StringUtils.isBlank(value)) {
            throw new ServiceException("考试客户端令牌无效或已过期，请重新入场", 401);
        }
        Long id;
        try {
            id = Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new ServiceException("考试客户端令牌无效，请重新入场", 401);
        }
        ScjExamClientSession client = clientSessionMapper.selectById(id);
        if (client == null || !"authorized".equals(client.getStatus())
            || !hash.equals(client.getClientTokenHash())) {
            throw new ServiceException("考试客户端令牌已失效，请重新入场", 401);
        }
        if (client.getTokenExpiresAt() == null || client.getTokenExpiresAt().before(new Date())) {
            RedisUtils.deleteObject(TOKEN_KEY + hash);
            throw new ServiceException("考试客户端令牌已过期，请重新入场", 401);
        }
        return client;
    }

    public void requireOwner(ScjExamClientSession client) {
        Long userId = LoginHelper.getUserId();
        if (userId == null || !userId.equals(client.getUserId())) {
            throw new ServiceException("该考试客户端会话不属于当前账号", 403);
        }
    }

    public void revoke(ScjExamClientSession client) {
        if (StringUtils.isNotBlank(client.getClientTokenHash())) {
            RedisUtils.deleteObject(TOKEN_KEY + client.getClientTokenHash());
        }
        clientSessionMapper.update(null, Wrappers.lambdaUpdate(ScjExamClientSession.class)
            .eq(ScjExamClientSession::getId, client.getId())
            .set(ScjExamClientSession::getClientTokenHash, null)
            .set(ScjExamClientSession::getTokenExpiresAt, new Date())
            .set(ScjExamClientSession::getStatus, "ended")
            .set(ScjExamClientSession::getEndedAt, new Date()));
        client.setClientTokenHash(null);
        client.setStatus("ended");
    }
}
