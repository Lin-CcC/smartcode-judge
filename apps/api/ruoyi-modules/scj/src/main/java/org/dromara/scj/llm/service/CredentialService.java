package org.dromara.scj.llm.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.config.LlmSecretCodec;
import org.dromara.scj.llm.domain.ScjLlmCredential;
import org.dromara.scj.llm.domain.ScjLlmModel;
import org.dromara.scj.llm.domain.bo.LlmCredentialBo;
import org.dromara.scj.llm.domain.vo.LlmCredentialVo;
import org.dromara.scj.llm.mapper.ScjLlmCredentialMapper;
import org.dromara.scj.llm.mapper.ScjLlmModelMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 用户自带 KEY（spec §7.1）：只能增删自己的，端点永远来自管理员目录，KEY 只以末 4 位回显。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CredentialService {

    private static final int TEST_PER_HOUR = 10;

    private final ScjLlmCredentialMapper credentialMapper;
    private final ScjLlmModelMapper modelMapper;
    private final LlmSecretCodec codec;
    private final LlmProperties properties;
    private final OpenAiClient client;
    private final UserRateGuard rateGuard;

    public List<LlmCredentialVo> listMine() {
        List<ScjLlmCredential> rows = credentialMapper.selectList(Wrappers.lambdaQuery(ScjLlmCredential.class)
            .eq(ScjLlmCredential::getUserId, LoginHelper.getUserId())
            .orderByDesc(ScjLlmCredential::getId));
        List<LlmCredentialVo> out = new ArrayList<>(rows.size());
        for (ScjLlmCredential row : rows) {
            out.add(toVo(row));
        }
        return out;
    }

    public LlmCredentialVo create(LlmCredentialBo bo) {
        Long userId = LoginHelper.getUserId();
        ScjLlmModel model = requireModel(bo.getModelId());
        if (!"Y".equals(model.getSupportsByok())) {
            throw new ServiceException("该模型不支持自带 KEY");
        }
        if (StringUtils.isBlank(bo.getApiKey())) {
            throw new ServiceException("API-KEY 不能为空");
        }
        if (credentialMapper.selectCount(Wrappers.lambdaQuery(ScjLlmCredential.class)
            .eq(ScjLlmCredential::getUserId, userId)
            .eq(ScjLlmCredential::getModelId, model.getId())) > 0) {
            throw new ServiceException("该模型已配置 KEY，请先删除原条目或重测");
        }
        rateGuard.require("llm-credential-test", TEST_PER_HOUR, 3600);
        String plain = bo.getApiKey().trim();
        OpenAiClient.Result result = callTest(model, plain);
        if (!result.ok()) {
            throw new ServiceException("KEY 校验失败：" + failureText(result));
        }
        ScjLlmCredential credential = new ScjLlmCredential();
        credential.setUserId(userId);
        credential.setModelId(model.getId());
        credential.setLabel(StringUtils.isBlank(bo.getLabel()) ? model.getDisplayName() : bo.getLabel().trim());
        credential.setApiKeyEnc(codec.encrypt(plain));
        credential.setKeyTail(LlmSecretCodec.tailOf(plain));
        credential.setStatus("valid");
        credential.setLastCheckAt(new Date());
        credentialMapper.insert(credential);
        return toVo(credential);
    }

    public void delete(Long id) {
        ScjLlmCredential credential = requireOwn(id);
        // 物理删除：凭证表没有逻辑删列，删掉即不可恢复
        credentialMapper.deleteById(credential.getId());
    }

    public LlmCredentialVo test(Long id) {
        ScjLlmCredential credential = requireOwn(id);
        rateGuard.require("llm-credential-test", TEST_PER_HOUR, 3600);
        ScjLlmModel model = requireModel(credential.getModelId());
        String plain = codec.decrypt(credential.getApiKeyEnc());
        OpenAiClient.Result result = callTest(model, plain);
        credential.setStatus(result.ok() ? "valid" : "invalid");
        credential.setLastCheckAt(new Date());
        credential.setLastError(result.ok() ? null : failureText(result));
        credentialMapper.updateById(credential);
        return toVo(credential);
    }

    /** 网关取 KEY：只能取自己的；没有则抛 no_credential（spec §9） */
    public String plainKeyFor(Long userId, Long modelId, Long credentialId) {
        ScjLlmCredential credential = credentialId == null
            ? credentialMapper.selectOne(Wrappers.lambdaQuery(ScjLlmCredential.class)
                .eq(ScjLlmCredential::getUserId, userId)
                .eq(ScjLlmCredential::getModelId, modelId))
            : credentialMapper.selectOne(Wrappers.lambdaQuery(ScjLlmCredential.class)
                .eq(ScjLlmCredential::getId, credentialId)
                .eq(ScjLlmCredential::getUserId, userId)
                .eq(ScjLlmCredential::getModelId, modelId));
        if (credential == null) {
            throw new ServiceException("no_credential: 请先在「我的 AI 用量与 KEY」里配置该模型的 API-KEY");
        }
        return codec.decrypt(credential.getApiKeyEnc());
    }

    /** 网关收到 401/403 时回写凭证状态；错误文本已过 SecretMask */
    public void markInvalid(Long userId, Long modelId, String reason) {
        ScjLlmCredential credential = credentialMapper.selectOne(Wrappers.lambdaQuery(ScjLlmCredential.class)
            .eq(ScjLlmCredential::getUserId, userId)
            .eq(ScjLlmCredential::getModelId, modelId));
        if (credential == null) {
            return;
        }
        credential.setStatus("invalid");
        credential.setLastCheckAt(new Date());
        credential.setLastError(SecretMask.mask(reason));
        credentialMapper.updateById(credential);
    }

    private ScjLlmCredential requireOwn(Long id) {
        ScjLlmCredential credential = id == null ? null : credentialMapper.selectById(id);
        if (credential == null || !credential.getUserId().equals(LoginHelper.getUserId())) {
            throw new ServiceException("凭证不存在");
        }
        return credential;
    }

    private ScjLlmModel requireModel(Long modelId) {
        ScjLlmModel model = modelId == null ? null : modelMapper.selectById(modelId);
        if (model == null) {
            throw new ServiceException("模型不存在");
        }
        return model;
    }

    private OpenAiClient.Result callTest(ScjLlmModel model, String plainKey) {
        String url;
        try {
            url = EndpointPolicy.validate(model.getBaseUrl(),
                ModelCatalogService.zoneOf(model.getNetworkZone()), properties.getAllowInsecureHosts());
        } catch (IllegalArgumentException e) {
            throw new ServiceException("endpoint_blocked: " + e.getMessage());
        }
        return client.post(url, plainKey, client.pingBody(model.getModelName()));
    }

    private String failureText(OpenAiClient.Result result) {
        if ("timeout".equals(result.errorCode())) {
            return "端点超时";
        }
        String message = result.errorMessage();
        if (StringUtils.isBlank(message)) {
            return "端点返回 HTTP " + result.status();
        }
        return SecretMask.mask(message);
    }

    private LlmCredentialVo toVo(ScjLlmCredential credential) {
        LlmCredentialVo vo = new LlmCredentialVo();
        vo.setId(credential.getId());
        vo.setModelId(credential.getModelId());
        vo.setLabel(credential.getLabel());
        vo.setKeyTail(credential.getKeyTail());
        vo.setStatus(credential.getStatus());
        vo.setLastCheckAt(credential.getLastCheckAt());
        vo.setLastError(credential.getLastError());
        ScjLlmModel model = credential.getModelId() == null ? null : modelMapper.selectById(credential.getModelId());
        if (model != null) {
            vo.setModelCode(model.getCode());
            vo.setModelName(model.getDisplayName());
        }
        return vo;
    }
}
