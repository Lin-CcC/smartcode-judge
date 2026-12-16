-- 智程云评（SCJ）v7 迁移：正式考试客户端入场授权与监考会话
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 幂等：表用 IF NOT EXISTS；列存在则跳过。
-- 说明：v5/v6 已预留给 LLM 使用能力与三端角色设计，本迁移使用 v7，避免版本号撞车。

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

CALL scj_add_column('scj_exam_session', 'client_required',
    'CHAR(1) NOT NULL DEFAULT ''0'' COMMENT ''1=必须经考试客户端授权入场'' AFTER published_at')$$
CALL scj_add_column('scj_exam_incident', 'client_session_id',
    'BIGINT NULL COMMENT ''考试客户端会话'' AFTER user_id')$$

DROP PROCEDURE scj_add_column$$

DELIMITER ;

CREATE TABLE IF NOT EXISTS scj_exam_client_session (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id        VARCHAR(20)  DEFAULT '000000',
    activity_id      BIGINT       NOT NULL,
    session_id       BIGINT       NOT NULL,
    user_id          BIGINT       NOT NULL,
    device_id        VARCHAR(64)  NOT NULL COMMENT '安装实例哈希，不采集硬件序列号',
    client_version   VARCHAR(32)  NULL,
    os_version       VARCHAR(64)  NULL,
    entry_mode       VARCHAR(16)  NULL COMMENT 'qr/password/resume',
    status           VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'pending/authorized/rejected/ended/expired',
    consent_version  VARCHAR(32)  NULL,
    consent_at       DATETIME     NULL,
    authorized_by    BIGINT       NULL,
    authorized_at    DATETIME     NULL,
    client_token_hash VARCHAR(128) NULL COMMENT 'SHA-256，不存明文',
    token_expires_at DATETIME     NULL,
    qr_rotated_at    DATETIME     NULL,
    last_seen_at     DATETIME     NULL,
    ended_at         DATETIME     NULL,
    risk_level       VARCHAR(16)  NOT NULL DEFAULT 'none' COMMENT 'none/info/warn/critical',
    create_dept      BIGINT       NULL,
    create_by        BIGINT       NULL,
    create_time      DATETIME     NULL,
    update_by        BIGINT       NULL,
    update_time      DATETIME     NULL,
    del_flag         CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_client_session (session_id, user_id),
    KEY idx_scj_client_activity (activity_id, status),
    KEY idx_scj_client_session_status (session_id, status),
    KEY idx_scj_client_token (client_token_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '考试客户端会话';

CREATE TABLE IF NOT EXISTS scj_exam_entry_code (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    session_id  BIGINT       NOT NULL,
    activity_id BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    code_hash   VARCHAR(128) NOT NULL COMMENT 'BCrypt 哈希',
    status      VARCHAR(16)  NOT NULL DEFAULT 'active' COMMENT 'active/used/revoked/expired',
    attempts    INT          NOT NULL DEFAULT 0,
    issued_by   BIGINT       NULL,
    issued_at   DATETIME     NULL,
    used_at     DATETIME     NULL,
    expires_at  DATETIME     NULL,
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_entry_code (session_id, user_id),
    KEY idx_scj_entry_code_expires (session_id, status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '考试入场一次性密码';
