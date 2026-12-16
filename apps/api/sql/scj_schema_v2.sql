-- 智程云评（SCJ）v2 迁移：题型扩展与作答层
-- 适用：已按 v1 建库的环境。新装直接跑 scj_schema.sql 即可（已含这些列）。
-- 幂等：列存在则跳过；表用 IF NOT EXISTS。
-- 说明：过程体内含分号，必须用 DELIMITER 包住（mysql CLI 指令，非服务端语法）。
--       参数声明显式带 utf8mb4，否则中文注释会在 latin1 的过程参数上报 1366。
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件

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

CALL scj_add_column('scj_problem', 'type', 'VARCHAR(16) NOT NULL DEFAULT ''programming'' COMMENT ''programming/subjective/judgement/single/multiple/blank'' AFTER title')$$
CALL scj_add_column('scj_problem', 'options_json', 'TEXT NULL COMMENT ''客观题选项 [{key,text}]'' AFTER sample_json')$$
CALL scj_add_column('scj_problem', 'answer_json', 'TEXT NULL COMMENT ''客观题答案 {key}/{keys}/{value}/{blanks}'' AFTER options_json')$$
CALL scj_add_column('scj_problem', 'rubric_json', 'TEXT NULL COMMENT ''主观题评分标准 [{name,max,hint}]'' AFTER answer_json')$$

DROP PROCEDURE scj_add_column$$

DELIMITER ;

CREATE TABLE IF NOT EXISTS scj_answer (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    attempt_id  BIGINT       NOT NULL,
    problem_id  BIGINT       NOT NULL,
    payload     MEDIUMTEXT   NOT NULL COMMENT '作答内容 JSON',
    word_count  INT          NOT NULL DEFAULT 0 COMMENT '字符数（主观题参考）',
    score       DECIMAL(6, 2) NULL COMMENT '客观题自动分 / 主观题人工终分',
    scored_by   BIGINT       NULL COMMENT '主观题评分人',
    scored_at   DATETIME     NULL,
    version     INT          NOT NULL DEFAULT 0,
    saved_at    DATETIME     NOT NULL,
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_answer (attempt_id, problem_id),
    KEY idx_scj_answer_problem (problem_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '作答';
