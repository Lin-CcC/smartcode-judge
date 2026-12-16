-- ============================================================
-- 智程云评（SCJ）课题二 · 边界审计与自适应练习增强 迁移脚本骨架  v215
-- 依据：02 SDD v2.0 §14.3 数据字典 / EXT-07 §3
-- 状态：【设计骨架，非自动执行】并入 apps/api/sql 前须经教师评审，全新库两次验证幂等。
-- 号段：课题二 learn = v215+（见 EXT-07 §6.2 / 04 号段表）
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 说明：P1 增强列 + 1 张 P2 可选新表（错题本）。P0 表结构不变。
-- ============================================================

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

-- LN-F1 掌握度多模型可配
CALL scj_add_column('scj_learn_profile', 'model_code',
    'VARCHAR(16) NULL COMMENT ''增强LN-F1: statistical/bkt''')$$
-- LN-F2 知识点先修关系图
CALL scj_add_column('scj_learn_kp', 'prereq_json',
    'JSON NULL COMMENT ''增强LN-F2: 先修知识点ID列表 [kpId]''')$$
-- LN-F3 边界审计智能优先级
CALL scj_add_column('scj_learn_audit', 'priority_score',
    'INT NULL COMMENT ''增强LN-F3: 边界输入优先级分''')$$
-- LN-F4 生成题难度自适应校准
CALL scj_add_column('scj_learn_generated_problem', 'difficulty',
    'VARCHAR(8) NULL COMMENT ''增强LN-F4: easy/medium/hard''')$$
-- LN-F5 多周学习路径
CALL scj_add_column('scj_learn_plan', 'path_json',
    'JSON NULL COMMENT ''增强LN-F5: 多周学习路径''')$$

DROP PROCEDURE scj_add_column$$

-- ---------- P2 可选新表：错题本（LN-F6） ----------
CREATE TABLE IF NOT EXISTS scj_learn_error_book (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id    VARCHAR(20)  DEFAULT '000000',
    user_id      BIGINT       NOT NULL COMMENT '学生',
    kp_id        BIGINT       NULL COMMENT '知识点',
    problem_id   BIGINT       NOT NULL COMMENT '题目',
    source       VARCHAR(16)  NULL COMMENT 'submission/selftest/audit',
    source_ref   BIGINT       NULL COMMENT '来源记录id',
    create_dept  BIGINT       NULL,
    create_by    BIGINT       NULL,
    create_time  DATETIME     NULL,
    update_by    BIGINT       NULL,
    update_time  DATETIME     NULL,
    del_flag     CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_learn_error_book (user_id, problem_id),
    KEY idx_learn_error_book_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='增强LN-F6: 错题本（仅本人可见）';

-- 先修关系无环校验由应用层保证（DB 无法直接约束 JSON 图无环）。
-- C5 契约 learn_profile.v1 需增加 abilityTier/stability 字段（契约变更走 [契约] Issue）。