-- ============================================================
-- 智程云评（SCJ）课题一 · 对抗式题库质检增强 迁移脚本骨架  v205
-- 依据：01 SDD v2.0 §14.3 数据字典 / EXT-07 §2
-- 状态：【设计骨架，非自动执行】并入 apps/api/sql 前须经教师评审，
--       并在全新库执行两次验证幂等（本骨架不改任何既有列/数据）。
-- 号段：课题一 qa = v205+（见 EXT-07 §6.2 / 04 号段表；后提交者改号）
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 说明：全部为 P1/P2 增强列（QA-F1/F2/F3/F5/F6/F9）；P0 表结构不变。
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

-- QA-F1 自适应变异调度：本轮各算子配额计划
CALL scj_add_column('scj_qa_job', 'strategy_plan_json',
    'JSON NULL COMMENT ''增强QA-F1: 本轮各变异算子配额计划 [{strategy,quota}]''')$$
-- QA-F5 增量质检：基线任务 id（同题、已完成）
CALL scj_add_column('scj_qa_job', 'incremental_base_job_id',
    'BIGINT NULL COMMENT ''增强QA-F5: 增量质检基线任务id''')$$
-- QA-F2 错误解难度分级
CALL scj_add_column('scj_qa_mutant', 'difficulty',
    'VARCHAR(8) NULL COMMENT ''增强QA-F2: easy/medium/hard''')$$
-- QA-F3 测试点价值评分
CALL scj_add_column('scj_qa_report', 'case_value_json',
    'JSON NULL COMMENT ''增强QA-F3: 各测试点价值分 [{caseId,value,redundant}]''')$$
-- QA-F6 错误类型分类与教学提示
CALL scj_add_column('scj_qa_report', 'bug_class_json',
    'JSON NULL COMMENT ''增强QA-F6: 存活错误解bug类型分布 {type:count}''')$$
-- QA-F9 质量标签分级（供课题二排序）
CALL scj_add_column('scj_qa_report', 'quality_grade',
    'CHAR(1) NULL COMMENT ''增强QA-F9: A/B/C/D 质量等级''')$$

DROP PROCEDURE scj_add_column$$

-- 索引建议（P1，若查询性能需要；可选）
-- ALTER TABLE scj_qa_report ADD INDEX idx_qa_report_grade (problem_id, quality_grade);

-- 说明：C7 契约 qa_report.v1 需增加 qualityGrade 字段（契约变更，走 [契约] Issue，非 SQL 变更）。