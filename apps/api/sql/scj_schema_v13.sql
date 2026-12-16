-- SCJ v13：LLM 网关基座（模型目录 / 用户凭证 / 用量台账 / 配额覆盖 / 同意记录）
-- 依据 spec: docs/superpowers/specs/2026-10-29-llm-ai-usage-design.md §5（M1 切片）
--
-- 只加表与列：chat / generate 两族表归 M2 / M3，本节不建。
-- 表结构用 CREATE TABLE IF NOT EXISTS，加列走 scj_add_column 存储过程，脚本可重复执行。

CREATE TABLE IF NOT EXISTS scj_llm_model (
    id                  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id           VARCHAR(20)  DEFAULT '000000',
    code                VARCHAR(64)  NOT NULL COMMENT '稳定标识，如 qwen-plus / mock-local',
    display_name        VARCHAR(128) NOT NULL COMMENT '给用户看的名字',
    base_url            VARCHAR(255) NOT NULL DEFAULT '' COMMENT 'OpenAI 兼容根，含 /v1，不含 /chat/completions',
    protocol            VARCHAR(32)  NOT NULL DEFAULT 'openai' COMMENT '当前只实现 openai',
    network_zone        VARCHAR(16)  NOT NULL DEFAULT 'internet' COMMENT 'internet 强制 https / campus 允许 http 但主机须白名单',
    probe_status        VARCHAR(16)  NOT NULL DEFAULT 'unprobed' COMMENT 'unprobed/passed/failed，未 passed 不能启用',
    probe_at            DATETIME     NULL,
    probe_latency_ms    INT          NULL,
    probe_error         VARCHAR(255) NULL COMMENT '最近一次连通测试错误（已过滤 KEY）',
    default_for_scenes  VARCHAR(64)  NULL COMMENT '逗号分隔：review,chat,generate',
    model_name          VARCHAR(128) NOT NULL COMMENT '请求体里的 model',
    platform_key        VARCHAR(512) NULL COMMENT '平台 KEY 密文（AES-GCM），本地模型可空',
    price_in            BIGINT       NOT NULL DEFAULT 0 COMMENT '每 1000 输入 token 的分',
    price_out           BIGINT       NOT NULL DEFAULT 0 COMMENT '每 1000 输出 token 的分',
    supports_byok       CHAR(1)      NOT NULL DEFAULT 'N' COMMENT '是否允许用户自带 KEY',
    allow_student       CHAR(1)      NOT NULL DEFAULT 'N' COMMENT '是否出现在学生可选列表',
    max_output_tokens   INT          NOT NULL DEFAULT 1024,
    enabled             CHAR(1)      NOT NULL DEFAULT 'N',
    remark              VARCHAR(255) NULL,
    create_dept         BIGINT       NULL,
    create_by           BIGINT       NULL,
    create_time         DATETIME     NULL,
    update_by           BIGINT       NULL,
    update_time         DATETIME     NULL,
    del_flag            CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_llm_model_code (code),
    KEY idx_scj_llm_model_enabled (enabled, allow_student)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'LLM 模型目录';

CREATE TABLE IF NOT EXISTS scj_llm_credential (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id     VARCHAR(20)  DEFAULT '000000',
    user_id       BIGINT       NOT NULL COMMENT '归属用户',
    model_id      BIGINT       NOT NULL COMMENT '只能绑目录里的模型',
    label         VARCHAR(64)  NULL COMMENT '用户自取别名',
    api_key_enc   VARCHAR(512) NOT NULL COMMENT 'KEY 密文（AES-GCM）',
    key_tail      VARCHAR(8)   NOT NULL COMMENT '末 4 位，仅用于回显',
    status        VARCHAR(16)  NOT NULL DEFAULT 'unverified' COMMENT 'unverified/valid/invalid',
    last_check_at DATETIME     NULL,
    last_error    VARCHAR(255) NULL COMMENT '已过滤 KEY 的失败原因',
    create_dept   BIGINT       NULL,
    create_by     BIGINT       NULL,
    create_time   DATETIME     NULL,
    update_by     BIGINT       NULL,
    update_time   DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_llm_credential_user_model (user_id, model_id),
    KEY idx_scj_llm_credential_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户自带 LLM KEY（物理删，不做逻辑删）';

CREATE TABLE IF NOT EXISTS scj_llm_usage (
    id                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id         VARCHAR(20) DEFAULT '000000',
    user_id           BIGINT      NOT NULL COMMENT '发起人',
    scene             VARCHAR(16) NOT NULL COMMENT 'review/chat/generate',
    source            VARCHAR(16) NOT NULL COMMENT 'platform/byok',
    model_id          BIGINT      NULL,
    model_code        VARCHAR(64) NULL COMMENT '目录快照，改名后历史不失真',
    prompt_tokens     INT         NOT NULL DEFAULT 0,
    completion_tokens INT         NOT NULL DEFAULT 0,
    token_estimated   CHAR(1)     NOT NULL DEFAULT 'N',
    cost_fen          BIGINT      NOT NULL DEFAULT 0,
    latency_ms        INT         NOT NULL DEFAULT 0,
    status            VARCHAR(16) NOT NULL COMMENT 'ok/error/blocked',
    error_code        VARCHAR(32) NULL,
    ref_activity_id   BIGINT      NULL,
    ref_problem_id    BIGINT      NULL,
    ref_chat_id       BIGINT      NULL,
    create_dept       BIGINT      NULL,
    create_by         BIGINT      NULL,
    create_time       DATETIME    NULL,
    update_by         BIGINT      NULL,
    update_time       DATETIME    NULL,
    PRIMARY KEY (id),
    KEY idx_scj_llm_usage_user_time (user_id, create_time),
    KEY idx_scj_llm_usage_scene_time (scene, create_time),
    KEY idx_scj_llm_usage_time (create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'LLM 用量台账（不存 prompt 与回答正文）';

CREATE TABLE IF NOT EXISTS scj_llm_quota (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20) DEFAULT '000000',
    scope       VARCHAR(16) NOT NULL DEFAULT 'user' COMMENT '当前只支持 user',
    scope_id    BIGINT      NOT NULL COMMENT '用户 id',
    period      VARCHAR(16) NOT NULL COMMENT 'yyyy-MM，* 表示长期',
    limit_fen   BIGINT      NOT NULL DEFAULT 0 COMMENT '0 表示不限',
    create_dept BIGINT      NULL,
    create_by   BIGINT      NULL,
    create_time DATETIME    NULL,
    update_by   BIGINT      NULL,
    update_time DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_llm_quota (scope, scope_id, period)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'LLM 配额覆盖（只存覆盖行）';

CREATE TABLE IF NOT EXISTS scj_llm_consent (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    user_id        BIGINT       NOT NULL,
    scene          VARCHAR(16)  NOT NULL COMMENT 'review/chat/generate',
    policy_version VARCHAR(32)  NOT NULL,
    ip             VARCHAR(64)  NULL,
    ua             VARCHAR(255) NULL,
    create_time    DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_llm_consent (user_id, scene, policy_version)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '数据外发同意记录（只追加）';

-- ---------- 既有表加列 ----------
DELIMITER $$
DROP PROCEDURE IF EXISTS scj_add_column$$
CREATE PROCEDURE scj_add_column(
    IN tbl VARCHAR(64) CHARACTER SET utf8mb4,
    IN col VARCHAR(64) CHARACTER SET utf8mb4,
    IN col_ddl VARCHAR(512) CHARACTER SET utf8mb4)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col) THEN
        SET @ddl = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN `', col, '` ', col_ddl);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
CALL scj_add_column('scj_llm_review', 'source', 'VARCHAR(16) NULL COMMENT ''platform/byok/local''')$$
CALL scj_add_column('scj_llm_review', 'model_id', 'BIGINT NULL COMMENT ''目录 id''')$$
CALL scj_add_column('scj_llm_review', 'usage_id', 'BIGINT NULL COMMENT ''用量台账 id''')$$
DROP PROCEDURE scj_add_column$$
DELIMITER ;

-- ---------- 预置：本地 mock 模型（仅测试/联调用，端点固定回环） ----------
INSERT INTO scj_llm_model (code, display_name, base_url, protocol, network_zone, probe_status,
                           default_for_scenes, model_name, price_in, price_out,
                           supports_byok, allow_student, max_output_tokens, enabled, remark,
                           create_dept, create_by, create_time, update_by, update_time)
SELECT 'mock-local', '本地 Mock 模型', 'http://127.0.0.1:18123/v1', 'openai', 'campus', 'passed',
       'review,chat,generate', 'mock-gpt', 0, 0, 'Y', 'Y', 1024, 'Y',
       '仅供本机联调与自动化测试，单价为 0，不对外',
       103, 1, NOW(), 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM scj_llm_model WHERE code = 'mock-local');

-- 真实供应商条目：端点与单价由管理员按官方文档填写后才可 probe/enable（spec §5.9）
INSERT INTO scj_llm_model (code, display_name, base_url, protocol, network_zone, probe_status,
                           model_name, price_in, price_out, supports_byok, allow_student,
                           max_output_tokens, enabled, remark, create_dept, create_by, create_time, update_by, update_time)
SELECT 'qwen-plus', '通义千问 Plus', '', 'openai', 'internet', 'unprobed',
       'qwen-plus', 0, 0, 'Y', 'N', 2048, 'N', '端点与单价请按阿里云百炼官方文档填写', 103, 1, NOW(), 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM scj_llm_model WHERE code = 'qwen-plus');

INSERT INTO scj_llm_model (code, display_name, base_url, protocol, network_zone, probe_status,
                           model_name, price_in, price_out, supports_byok, allow_student,
                           max_output_tokens, enabled, remark, create_dept, create_by, create_time, update_by, update_time)
SELECT 'deepseek-chat', 'DeepSeek Chat', '', 'openai', 'internet', 'unprobed',
       'deepseek-chat', 0, 0, 'Y', 'N', 2048, 'N', '端点与单价请按 DeepSeek 官方文档填写', 103, 1, NOW(), 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM scj_llm_model WHERE code = 'deepseek-chat');
