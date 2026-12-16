package org.dromara.scj.llm.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * LLM 网关配置。provider/baseUrl/apiKey/model 仅作为 {@code local} 启发式评阅的默认值保留，
 * 真正的外发目标一律以数据库目录（scj_llm_model）为准。
 */
@Data
@Component
@ConfigurationProperties(prefix = "scj.llm")
public class LlmProperties {

    /** 总开关：关闭时评阅接口直接返回 skipped */
    private boolean enabled = true;

    /** local（内置启发式，不联网） / openai（OpenAI 兼容端点） */
    private String provider = "local";

    /** OpenAI 兼容服务地址，例如 http://127.0.0.1:11434/v1 */
    private String baseUrl = "http://127.0.0.1:11434/v1";

    private String apiKey = "";

    private String model = "local-heuristic-v1";

    private String promptVersion = "v1";

    private long timeoutMs = 20000;

    private int maxTokens = 800;

    private double temperature = 0.1;

    /** 置信度低于该值必须转人工（即使教师点接受也仍留痕） */
    private double confidenceThreshold = 0.75;

    /**
     * 是否允许把作答内容发往非本机/非内网地址。
     * 默认 false：数据不出校；开启前必须过合规评审。
     */
    private boolean allowRemote = false;

    /** 单次批量评阅的最大份数，防止一次请求打爆模型服务 */
    private int maxBatch = 50;

    /**
     * KEY 落库加密口令（spec §8 L-02）。缺省时启动失败——宁可起不来，也不把明文 KEY 写进库。
     * 生产由环境变量 SCJ_LLM_ENCRYPT_KEY 注入；dev 配置里的回退值只用于本机联调。
     */
    private String encryptKey = "";

    /** 每人每月平台额度（分），0 表示不限；个人覆盖行优先（scj_llm_quota） */
    private long monthlyLimitFen = 0;

    /** 数据外发告知的当前政策版本；版本变更即视为用户未同意 */
    private String consentVersion = "v1";

    /** 校内 zone 允许 http 的主机白名单（spec §8 L-03 默认 127.0.0.1,localhost） */
    private List<String> allowInsecureHosts = new ArrayList<>(List.of("127.0.0.1", "localhost"));

    /** 无显式模型选择时的兜底模型 code */
    private String defaultModelCode = "mock-local";
}
