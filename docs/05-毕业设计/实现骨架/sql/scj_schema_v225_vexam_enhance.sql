-- ============================================================
-- 智程云评（SCJ）课题三 · LLM 虚拟考生对抗测试增强 迁移脚本骨架  v225
-- 依据：03 SDD v2.0 §14.3 数据字典 / EXT-07 §4
-- 状态：【设计骨架，非自动执行】并入 apps/api/sql 前须经教师评审，全新库两次验证幂等。
-- 号段：课题三 vexam = v22x（本骨架取 v225，见 EXT-07 §6.2 / 04 号段表）
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 说明：1 张断言库新表 + 缺陷/场景/运行增强列。P0 表结构不变。
-- ============================================================

-- ---------- 增强新表：不变量断言库（VX-F1） ----------
CREATE TABLE IF NOT EXISTS scj_vexam_assertion_lib (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id        VARCHAR(20)  DEFAULT '000000',
    code             VARCHAR(64)  NOT NULL COMMENT '断言码，如 time.remaining_non_increase',
    invariant_class  VARCHAR(16)  NOT NULL COMMENT 'time/state/idempotency/permission/score',
    name             VARCHAR(128) NOT NULL COMMENT '断言名称',
    expr_spec_json   JSON         NULL COMMENT '声明式断言定义(纯函数入参→bool)',
    enabled          CHAR(1)      NOT NULL DEFAULT 'Y',
    create_dept      BIGINT NULL, create_by BIGINT NULL, create_time DATETIME NULL,
    update_by BIGINT NULL, update_time DATETIME NULL, del_flag CHAR(1) DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_vexam_assert_code (code),
    KEY idx_vexam_assert_class (invariant_class)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='增强VX-F1: 不变量断言库';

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

-- VX-F3 根因签名（参与 dedup_key）
CALL scj_add_column('scj_vexam_finding', 'root_cause_signature',
    'VARCHAR(128) NULL COMMENT ''增强VX-F3: 根因签名(normalize(expected|actual|class))''')$$
-- VX-F3 根因簇
CALL scj_add_column('scj_vexam_finding', 'cluster_id',
    'BIGINT NULL COMMENT ''增强VX-F3: 同根因簇id''')$$
-- VX-F8 缺陷严重度自动分级
CALL scj_add_column('scj_vexam_finding', 'severity_auto',
    'VARCHAR(8) NULL COMMENT ''增强VX-F8: P0/P1/P2/P3''')$$
-- VX-F2 场景组合编排
CALL scj_add_column('scj_vexam_scenario', 'compose_json',
    'JSON NULL COMMENT ''增强VX-F2: 场景组合编排模板''')$$
-- VX-F6 混沌注入参数
CALL scj_add_column('scj_vexam_scenario', 'chaos_json',
    'JSON NULL COMMENT ''增强VX-F6: 网络抖动/延迟/断线参数''')$$
-- VX-F5 差分回归基线
CALL scj_add_column('scj_vexam_run', 'baseline_run_id',
    'BIGINT NULL COMMENT ''增强VX-F5: 差分回归基线运行id''')$$

DROP PROCEDURE scj_add_column$$

-- C8 契约 vexam_finding.v1 需增加 severityAuto 字段（契约变更走 [契约] Issue）。