-- 智程云评（SCJ）v3 迁移：主观题评阅、人工终审、成绩调整留痕
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 幂等：表用 IF NOT EXISTS；列存在则跳过。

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

CALL scj_add_column('scj_grade', 'adjust_score', 'DECIMAL(6, 2) NOT NULL DEFAULT 0.00 COMMENT ''人工调整累计值，final = score'' AFTER score')$$
CALL scj_add_column('scj_grade', 'review_state', 'VARCHAR(16) NOT NULL DEFAULT ''none'' COMMENT ''none/pending_review/reviewed'' AFTER adjust_score')$$

DROP PROCEDURE scj_add_column$$

DELIMITER ;

CREATE TABLE IF NOT EXISTS scj_llm_review (
    id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id          VARCHAR(20)  DEFAULT '000000',
    activity_id        BIGINT       NOT NULL,
    problem_id         BIGINT       NOT NULL,
    user_id            BIGINT       NOT NULL,
    answer_id          BIGINT       NULL COMMENT '被评阅的作答',
    submission_id      BIGINT       NULL COMMENT '评阅代码提交时填写',
    mode               VARCHAR(32)  NOT NULL DEFAULT 'subjective' COMMENT 'subjective/code-quality',
    provider           VARCHAR(16)  NOT NULL DEFAULT 'local' COMMENT 'local/openai',
    model              VARCHAR(128) NOT NULL,
    prompt_version     VARCHAR(32)  NOT NULL,
    status             VARCHAR(16)  NOT NULL DEFAULT 'queued' COMMENT 'queued/running/succeeded/failed/skipped',
    parsed_json        MEDIUMTEXT   NULL COMMENT '结构化建议 {dimensions,total,confidence,comment}',
    confidence         DECIMAL(4, 3) NULL,
    needs_human_review TINYINT(1)   NOT NULL DEFAULT 1,
    latency_ms         INT          NULL,
    token_in           INT          NULL,
    token_out          INT          NULL,
    error_code         VARCHAR(64)  NULL,
    finished_at        DATETIME     NULL,
    create_dept        BIGINT       NULL,
    create_by          BIGINT       NULL,
    create_time        DATETIME     NULL,
    update_by          BIGINT       NULL,
    update_time        DATETIME     NULL,
    del_flag           CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_llm_target (activity_id, problem_id, user_id),
    KEY idx_scj_llm_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'LLM 评阅建议';

CREATE TABLE IF NOT EXISTS scj_llm_review_decision (
    id                    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id             VARCHAR(20)  DEFAULT '000000',
    llm_review_id         BIGINT       NOT NULL,
    reviewer_id           BIGINT       NOT NULL,
    decision              VARCHAR(16)  NOT NULL COMMENT 'accept/override/reject',
    final_dimensions_json MEDIUMTEXT   NULL,
    final_score           DECIMAL(6, 2) NULL,
    comment               VARCHAR(1024) NULL,
    create_dept           BIGINT       NULL,
    create_by             BIGINT       NULL,
    create_time           DATETIME     NULL,
    update_by             BIGINT       NULL,
    update_time           DATETIME     NULL,
    del_flag              CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_decision_review (llm_review_id),
    KEY idx_scj_decision_reviewer (reviewer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '人工终审决定';

CREATE TABLE IF NOT EXISTS scj_grade_adjustment (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    grade_id    BIGINT       NOT NULL,
    activity_id BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    problem_id  BIGINT       NULL,
    delta       DECIMAL(6, 2) NOT NULL,
    reason      VARCHAR(512) NOT NULL,
    operator_id BIGINT       NOT NULL,
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_adjust_grade (grade_id),
    KEY idx_scj_adjust_activity (activity_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '成绩调整留痕';
