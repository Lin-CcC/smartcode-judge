-- SCJ v11：函数题（学生在函数体内作答，评测前由后端套模板）
-- function_template 里用 {{code}} 标记学生代码插入点；function_language 指定唯一可用语言。
-- 题目类型仍记为 programming，沿用既有的编程题判分、语言限制与发布校验。
-- 脚本可重复执行：先用 information_schema 判断列是否存在。

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'scj_problem' AND COLUMN_NAME = 'function_template');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE scj_problem ADD COLUMN function_template TEXT NULL COMMENT ''函数题模板，{{code}} 为插入点'' AFTER languages',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'scj_problem' AND COLUMN_NAME = 'function_language');
SET @ddl = IF(@col_exists = 0,
    'ALTER TABLE scj_problem ADD COLUMN function_language VARCHAR(16) NULL COMMENT ''函数题指定语言'' AFTER function_template',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
