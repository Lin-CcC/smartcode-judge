package org.dromara.scj.llm.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.scj.llm.config.LlmProperties;
import org.dromara.scj.llm.config.LlmSecretCodec;
import org.dromara.scj.llm.domain.ScjLlmModel;
import org.dromara.scj.llm.domain.bo.LlmModelBo;
import org.dromara.scj.llm.domain.vo.LlmModelVo;
import org.dromara.scj.llm.mapper.ScjLlmModelMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 模型目录：管理员维护端点与单价，任何非管理员都不能提交 URL（spec §8 L-03）。
 *
 * <p>能启用的前提是连通测试 passed——填错地址就放给全校用，是这一层最贵的错误。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelCatalogService {

    private final ScjLlmModelMapper modelMapper;
    private final LlmProperties properties;
    private final LlmSecretCodec codec;
    private final OpenAiClient client;

    public List<LlmModelVo> listForUser(boolean student) {
        List<ScjLlmModel> rows = modelMapper.selectList(Wrappers.lambdaQuery(ScjLlmModel.class)
            .eq(ScjLlmModel::getEnabled, "Y")
            .eq(student, ScjLlmModel::getAllowStudent, "Y")
            .orderByAsc(ScjLlmModel::getId));
        List<LlmModelVo> out = new ArrayList<>(rows.size());
        for (ScjLlmModel row : rows) {
            LlmModelVo vo = toVo(row, false);
            out.add(vo);
        }
        return out;
    }

    public List<LlmModelVo> listForAdmin() {
        List<ScjLlmModel> rows = modelMapper.selectList(Wrappers.lambdaQuery(ScjLlmModel.class)
            .orderByAsc(ScjLlmModel::getId));
        List<LlmModelVo> out = new ArrayList<>(rows.size());
        for (ScjLlmModel row : rows) {
            out.add(toVo(row, true));
        }
        return out;
    }

    public LlmModelVo detail(Long id) {
        return toVo(require(id), true);
    }

    public ScjLlmModel require(Long id) {        ScjLlmModel model = id == null ? null : modelMapper.selectById(id);
        if (model == null) {
            throw new ServiceException("模型不存在");
        }
        return model;
    }

    public ScjLlmModel requireEnabled(Long id) {
        ScjLlmModel model = require(id);
        if (!"Y".equals(model.getEnabled())) {
            throw new ServiceException("模型未启用");
        }
        return model;
    }

    /** 场景默认模型：default_for_scenes 含该场景且已启用；没有就退回配置的兜底 code */
    public ScjLlmModel defaultForScene(String scene) {
        List<ScjLlmModel> enabled = modelMapper.selectList(Wrappers.lambdaQuery(ScjLlmModel.class)
            .eq(ScjLlmModel::getEnabled, "Y"));
        for (ScjLlmModel model : enabled) {
            if (containsScene(model.getDefaultForScenes(), scene)) {
                return model;
            }
        }
        for (ScjLlmModel model : enabled) {
            if (model.getCode() != null && model.getCode().equals(properties.getDefaultModelCode())) {
                return model;
            }
        }
        throw new ServiceException("no_model: 没有可用的模型，请联系管理员");
    }

    public ScjLlmModel create(LlmModelBo bo) {
        validate(bo, true);
        if (modelMapper.selectCount(Wrappers.lambdaQuery(ScjLlmModel.class)
            .eq(ScjLlmModel::getCode, bo.getCode().trim())) > 0) {
            throw new ServiceException("模型代码已存在");
        }
        ScjLlmModel model = new ScjLlmModel();
        apply(model, bo);
        model.setProbeStatus("unprobed");
        // 新建永远不直接启用：没有连通测试结论的端点不许放给任何人
        model.setEnabled("N");
        modelMapper.insert(model);
        return model;
    }

    public ScjLlmModel update(Long id, LlmModelBo bo) {
        ScjLlmModel model = require(id);
        validate(bo, false);
        boolean endpointChanged = !equalsText(model.getBaseUrl(), normalizedEndpoint(bo))
            || !equalsText(model.getNetworkZone(), zoneOf(bo.getNetworkZone()).name().toLowerCase());
        apply(model, bo);
        if (endpointChanged) {
            model.setProbeStatus("unprobed");
            model.setProbeAt(null);
            model.setProbeLatencyMs(null);
            model.setProbeError(null);
        }
        if ("Y".equals(model.getEnabled()) && !"passed".equals(model.getProbeStatus())) {
            throw new ServiceException("请先通过连通测试再启用");
        }
        modelMapper.updateById(model);
        return model;
    }

    public void delete(Long id) {
        require(id);
        modelMapper.deleteById(id);
    }

    public Map<String, Object> probe(Long id) {
        ScjLlmModel model = require(id);
        String url;
        try {
            url = EndpointPolicy.validate(model.getBaseUrl(), zoneOf(model.getNetworkZone()), properties.getAllowInsecureHosts());
        } catch (IllegalArgumentException e) {
            model.setProbeStatus("failed");
            model.setProbeAt(new Date());
            model.setProbeError(SecretMask.mask(e.getMessage()));
            modelMapper.updateById(model);
            throw new ServiceException(e.getMessage());
        }
        String key = decryptPlatformKey(model);
        OpenAiClient.Result result = client.post(url, key, client.pingBody(model.getModelName()));
        boolean authRequired = OpenAiClient.authRequired(result.status());
        boolean reachable = result.ok() || authRequired;
        model.setProbeStatus(reachable ? "passed" : "failed");
        model.setProbeAt(new Date());
        model.setProbeLatencyMs((int) Math.min(result.latencyMs(), Integer.MAX_VALUE));
        model.setProbeError(reachable ? null : SecretMask.mask(result.errorMessage(), key));
        modelMapper.updateById(model);
        return Map.of(
            "reachable", reachable,
            "status", model.getProbeStatus(),
            "latencyMs", result.latencyMs(),
            "authRequired", authRequired,
            "message", reachable ? "端点可达" : String.valueOf(model.getProbeError()));
    }

    public ScjLlmModel enable(Long id) {
        ScjLlmModel model = require(id);
        if (!"passed".equals(model.getProbeStatus())) {
            throw new ServiceException("请先通过连通测试");
        }
        model.setEnabled("Y");
        modelMapper.updateById(model);
        return model;
    }

    public void disable(Long id) {
        ScjLlmModel model = require(id);
        model.setEnabled("N");
        modelMapper.updateById(model);
    }

    public void setPlatformKey(Long id, String apiKey) {
        ScjLlmModel model = require(id);
        if (StringUtils.isBlank(apiKey)) {
            throw new ServiceException("平台 KEY 不能为空");
        }
        model.setPlatformKey(codec.encrypt(apiKey.trim()));
        modelMapper.updateById(model);
    }

    /** 解密平台 KEY；没有配置时返回 null（本地 mock 模型不需要） */
    public String decryptPlatformKey(ScjLlmModel model) {
        if (model == null || StringUtils.isBlank(model.getPlatformKey())) {
            return null;
        }
        return codec.decrypt(model.getPlatformKey());
    }

    public static EndpointPolicy.Zone zoneOf(String zone) {
        return "campus".equalsIgnoreCase(zone) ? EndpointPolicy.Zone.CAMPUS : EndpointPolicy.Zone.INTERNET;
    }

    private void validate(LlmModelBo bo, boolean creating) {
        if (creating && StringUtils.isBlank(bo.getCode())) {
            throw new ServiceException("模型代码不能为空");
        }
        if (StringUtils.isBlank(bo.getDisplayName())) {
            throw new ServiceException("显示名不能为空");
        }
        if (StringUtils.isBlank(bo.getModelName())) {
            throw new ServiceException("请求体里的 model 名不能为空");
        }
        if (!"openai".equalsIgnoreCase(StringUtils.isBlank(bo.getProtocol()) ? "openai" : bo.getProtocol())) {
            throw new ServiceException("当前只支持 openai 协议");
        }
        if (bo.getPriceIn() != null && bo.getPriceIn() < 0 || bo.getPriceOut() != null && bo.getPriceOut() < 0) {
            throw new ServiceException("单价不能为负");
        }
        if (bo.getMaxOutputTokens() != null && (bo.getMaxOutputTokens() < 1 || bo.getMaxOutputTokens() > 8192)) {
            throw new ServiceException("最大输出 token 需在 1-8192 之间");
        }
        try {
            EndpointPolicy.validate(bo.getBaseUrl(), zoneOf(bo.getNetworkZone()), properties.getAllowInsecureHosts());
        } catch (IllegalArgumentException e) {
            throw new ServiceException("endpoint_blocked: " + e.getMessage());
        }
    }

    private String normalizedEndpoint(LlmModelBo bo) {
        try {
            return EndpointPolicy.validate(bo.getBaseUrl(), zoneOf(bo.getNetworkZone()), properties.getAllowInsecureHosts());
        } catch (IllegalArgumentException e) {
            return bo.getBaseUrl();
        }
    }

    private void apply(ScjLlmModel model, LlmModelBo bo) {
        if (bo.getCode() != null) {
            model.setCode(bo.getCode().trim());
        }
        model.setDisplayName(bo.getDisplayName() == null ? null : bo.getDisplayName().trim());
        model.setBaseUrl(normalizedEndpoint(bo));
        model.setProtocol("openai");
        model.setNetworkZone(zoneOf(bo.getNetworkZone()).name().toLowerCase());
        model.setDefaultForScenes(bo.getDefaultForScenes());
        model.setModelName(bo.getModelName() == null ? null : bo.getModelName().trim());
        model.setPriceIn(bo.getPriceIn() == null ? 0L : bo.getPriceIn());
        model.setPriceOut(bo.getPriceOut() == null ? 0L : bo.getPriceOut());
        model.setSupportsByok(yes(bo.getSupportsByok()) ? "Y" : "N");
        model.setAllowStudent(yes(bo.getAllowStudent()) ? "Y" : "N");
        model.setMaxOutputTokens(bo.getMaxOutputTokens() == null ? 1024 : bo.getMaxOutputTokens());
        if (bo.getEnabled() != null) {
            model.setEnabled(yes(bo.getEnabled()) ? "Y" : "N");
        }
        model.setRemark(bo.getRemark());
    }

    private LlmModelVo toVo(ScjLlmModel model, boolean admin) {
        LlmModelVo vo = new LlmModelVo();
        vo.setId(model.getId());
        vo.setCode(model.getCode());
        vo.setDisplayName(model.getDisplayName());
        vo.setModelName(model.getModelName());
        vo.setSupportsByok(model.getSupportsByok());
        vo.setAllowStudent(model.getAllowStudent());
        vo.setMaxOutputTokens(model.getMaxOutputTokens());
        vo.setEnabled(model.getEnabled());
        vo.setNetworkZone(model.getNetworkZone());
        if (admin) {
            vo.setBaseUrl(model.getBaseUrl());
            vo.setProtocol(model.getProtocol());
            vo.setProbeStatus(model.getProbeStatus());
            vo.setProbeAt(model.getProbeAt());
            vo.setProbeLatencyMs(model.getProbeLatencyMs());
            vo.setProbeError(model.getProbeError());
            vo.setDefaultForScenes(model.getDefaultForScenes());
            vo.setPriceIn(model.getPriceIn());
            vo.setPriceOut(model.getPriceOut());
            vo.setRemark(model.getRemark());
            vo.setHasPlatformKey(StringUtils.isNotBlank(model.getPlatformKey()));
        }
        return vo;
    }

    private static boolean containsScene(String csv, String scene) {
        if (StringUtils.isBlank(csv) || StringUtils.isBlank(scene)) {
            return false;
        }
        for (String token : csv.split(",")) {
            if (token.trim().equalsIgnoreCase(scene)) {
                return true;
            }
        }
        return false;
    }

    private static boolean yes(String value) {
        return "Y".equalsIgnoreCase(value) || "true".equalsIgnoreCase(value) || "1".equals(value);
    }

    private static boolean equalsText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
