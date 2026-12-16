package org.dromara.scj.llm.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.domain.ScjLlmConsent;
import org.dromara.scj.llm.mapper.ScjLlmConsentMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据外发同意（spec §8 L-07）：未同意不发任何网络请求。政策版本变更即视为未同意。
 */
@Service
@RequiredArgsConstructor
public class ConsentGate {

    public static final List<String> SCENES = List.of("review", "chat", "generate");

    private final ScjLlmConsentMapper consentMapper;
    private final LlmProperties properties;

    public boolean isAgreed(Long userId, String scene) {
        return consentMapper.selectCount(Wrappers.lambdaQuery(ScjLlmConsent.class)
            .eq(ScjLlmConsent::getUserId, userId)
            .eq(ScjLlmConsent::getScene, scene)
            .eq(ScjLlmConsent::getPolicyVersion, properties.getConsentVersion())) > 0;
    }

    public void require(Long userId, String scene) {
        if (!isAgreed(userId, scene)) {
            throw new ServiceException("consent_required: 请先阅读并同意数据外发告知");
        }
    }

    public void agree(Long userId, String scene, String ip, String ua) {
        if (!SCENES.contains(scene)) {
            throw new ServiceException("未知场景: " + scene);
        }
        if (isAgreed(userId, scene)) {
            return;
        }
        ScjLlmConsent consent = new ScjLlmConsent();
        consent.setUserId(userId);
        consent.setScene(scene);
        consent.setPolicyVersion(properties.getConsentVersion());
        consent.setIp(ip);
        consent.setUa(ua);
        consent.setCreateTime(new Date());
        try {
            consentMapper.insert(consent);
        } catch (DuplicateKeyException ignored) {
            // 并发重复提交：唯一键已经保证了只追加一条，这里按成功处理
        }
    }

    public Map<String, Object> policy(Long userId) {
        Map<String, Boolean> agreed = new LinkedHashMap<>();
        for (String scene : SCENES) {
            agreed.put(scene, isAgreed(userId, scene));
        }
        return Map.of("version", properties.getConsentVersion(), "scenes", agreed);
    }
}
