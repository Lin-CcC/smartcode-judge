package org.dromara.scj.llm.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.common.UserRateGuard;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.domain.ScjLlmModel;
import org.dromara.scj.llm.domain.ScjLlmUsage;
import org.springframework.stereotype.Service;

/**
 * 唯一 LLM 调用出口（spec §3 / §4）：闸门 → 目录/凭证 → HTTP → 台账。
 *
 * <p>闸门顺序：总闸 → 同意 → 限流 → 配额（仅 platform）。任何一道失败都抛带错误码前缀的
 * {@link ServiceException}，不静默换模型或换来源；调用本身失败也写台账（status=error）。
 * 台账不落 prompt 与回答正文，错误文本一律经 {@link SecretMask} 过滤。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmGateway {

    private static final int CHAT_PER_HOUR = 20;
    private static final int GENERATE_PER_HOUR = 10;

    private final LlmProperties properties;
    private final ConsentGate consentGate;
    private final QuotaService quotaService;
    private final UsageLedger usageLedger;
    private final ModelCatalogService catalog;
    private final CredentialService credentials;
    private final OpenAiClient client;
    private final UserRateGuard rateGuard;

    public record Request(String scene, String source, Long modelId, Long credentialId, Long userId,
                          String system, String user, double temperature, int maxTokens,
                          Long refActivityId, Long refProblemId, Long refChatId) {
    }

    public record Result(boolean ok, String content, int status, String errorCode, String errorMessage,
                         long latencyMs, Integer promptTokens, Integer completionTokens,
                         boolean tokenEstimated, long costFen, Long usageId,
                         Long modelId, String modelCode, String modelName, String source) {
    }

    public Result call(Request req) {
        if (!properties.isEnabled()) {
            throw new ServiceException("disabled: LLM 总闸已关闭");
        }
        String scene = requireScene(req.scene());
        String source = requireSource(req.source());
        Long userId = req.userId() == null ? LoginHelper.getUserId() : req.userId();
        consentGate.require(userId, scene);
        rateLimit(scene);

        ScjLlmModel model = resolveModel(req, source, scene);
        if ("byok".equals(source) && !"Y".equalsIgnoreCase(model.getSupportsByok())) {
            throw new ServiceException("no_credential: 该模型不允许自带 KEY");
        }
        String apiKey = "platform".equals(source)
            ? catalog.decryptPlatformKey(model)
            : credentials.plainKeyFor(userId, model.getId(), req.credentialId());
        String baseUrl;
        try {
            baseUrl = EndpointPolicy.validate(model.getBaseUrl(),
                ModelCatalogService.zoneOf(model.getNetworkZone()), properties.getAllowInsecureHosts());
        } catch (IllegalArgumentException e) {
            throw new ServiceException("endpoint_blocked: " + e.getMessage());
        }

        if ("platform".equals(source)) {
            long used = usageLedger.monthlyUsedFen(userId);
            long limit = quotaService.effectiveLimit(userId);
            long estimate = TokenEstimator.estimateCostFen(model,
                TokenEstimator.estimate(req.system() + "\n" + req.user()), Math.max(1, req.maxTokens()));
            QuotaDecision.Verdict verdict = QuotaDecision.decide(source, used, limit, estimate);
            if (!verdict.allowed()) {
                record(userId, scene, source, model, 0, 0, "N", 0, 0, "blocked", verdict.errorCode(), req);
                throw new ServiceException(verdict.errorCode() + ": 平台额度已用尽（本月 " + used
                    + " 分 / 额度 " + limit + " 分），请改用「我的 API-KEY」或联系管理员");
            }
        }

        String body = LlmPayload.chatBody(model.getModelName(), req.system(), req.user(),
            req.temperature(), req.maxTokens());
        OpenAiClient.Result response = client.post(baseUrl, apiKey, body);

        Integer promptTokens = null;
        Integer completionTokens = null;
        String content = null;
        boolean ok = response.ok();
        String errorCode = null;
        String errorMessage = null;
        if (ok) {
            try {
                JSONObject root = JSONUtil.parseObj(response.body());
                promptTokens = intOrNull(root.getByPath("usage.prompt_tokens"));
                completionTokens = intOrNull(root.getByPath("usage.completion_tokens"));
                content = (String) root.getByPath("choices.0.message.content");
                if (StringUtils.isBlank(content)) {
                    ok = false;
                    errorCode = "empty_content";
                    errorMessage = "端点返回了空内容";
                }
            } catch (Exception e) {
                ok = false;
                errorCode = "upstream_error";
                errorMessage = "端点返回的不是合法 JSON";
            }
        } else {
            errorCode = OpenAiClient.authRequired(response.status()) ? "key_invalid" : response.errorCode();
            errorMessage = SecretMask.mask(response.errorMessage(), apiKey);
            if ("key_invalid".equals(errorCode) && "byok".equals(source)) {
                credentials.markInvalid(userId, model.getId(), errorMessage);
            }
        }

        boolean estimated = false;
        if (promptTokens == null) {
            promptTokens = TokenEstimator.estimate(req.system() + "\n" + req.user());
            estimated = true;
        }
        if (completionTokens == null) {
            completionTokens = TokenEstimator.estimate(content);
            estimated = true;
        }
        long costFen = LlmMoney.costFen(promptTokens, model.getPriceIn(), completionTokens, model.getPriceOut());
        Long usageId = record(userId, scene, source, model, promptTokens, completionTokens,
            estimated ? "Y" : "N", costFen, response.latencyMs(), ok ? "ok" : "error", errorCode, req);
        return new Result(ok, content, response.status(), errorCode, errorMessage, response.latencyMs(),
            promptTokens, completionTokens, estimated, costFen, usageId,
            model.getId(), model.getCode(), model.getModelName(), source);
    }

    private ScjLlmModel resolveModel(Request req, String source, String scene) {
        if (req.modelId() != null) {
            return catalog.requireEnabled(req.modelId());
        }
        if ("platform".equals(source)) {
            return catalog.defaultForScene(scene);
        }
        throw new ServiceException("no_model: 使用自带 KEY 时必须指定模型");
    }

    private void rateLimit(String scene) {
        if ("chat".equals(scene)) {
            rateGuard.require("llm-chat", CHAT_PER_HOUR, 3600);
        } else if ("generate".equals(scene)) {
            rateGuard.require("llm-generate", GENERATE_PER_HOUR, 3600);
        }
    }

    private Long record(Long userId, String scene, String source, ScjLlmModel model,
                        int promptTokens, int completionTokens, String tokenEstimated,
                        long costFen, long latencyMs, String status, String errorCode, Request req) {
        ScjLlmUsage usage = new ScjLlmUsage();
        usage.setUserId(userId);
        usage.setScene(scene);
        usage.setSource(source);
        usage.setModelId(model.getId());
        usage.setModelCode(model.getCode());
        usage.setPromptTokens(promptTokens);
        usage.setCompletionTokens(completionTokens);
        usage.setTokenEstimated(tokenEstimated);
        usage.setCostFen(costFen);
        usage.setLatencyMs((int) Math.min(latencyMs, Integer.MAX_VALUE));
        usage.setStatus(status);
        usage.setErrorCode(errorCode);
        usage.setRefActivityId(req.refActivityId());
        usage.setRefProblemId(req.refProblemId());
        usage.setRefChatId(req.refChatId());
        usageLedger.record(usage);
        return usage.getId();
    }

    private static String requireScene(String scene) {
        if (!ConsentGate.SCENES.contains(scene)) {
            throw new ServiceException("未知场景：" + scene);
        }
        return scene;
    }

    private static String requireSource(String source) {
        if (!"platform".equals(source) && !"byok".equals(source)) {
            throw new ServiceException("未知来源：" + source);
        }
        return source;
    }

    private static Integer intOrNull(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }
}
