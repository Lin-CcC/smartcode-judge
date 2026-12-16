-- SCJ v14：自测逐用例输出与回调截断对齐
-- SelftestService 写入前截断到 2000 字符，而 v8 建表时 output_excerpt 只有 VARCHAR(500)，
-- 严格模式下超长输出会让回调 UPDATE 直接失败（教师自测与学生运行样例共用这张表）。
-- 学生样例接管原 Redis 缓存通道后沿用同一上限，故在此放宽到 2000。
-- 脚本可重复执行：已是 >=2000 时不做任何改动。

SET @len = (SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'scj_selftest_run_case' AND COLUMN_NAME = 'output_excerpt');
SET @ddl = IF(@len IS NOT NULL AND @len < 2000,
    'ALTER TABLE scj_selftest_run_case MODIFY COLUMN output_excerpt VARCHAR(2000) NULL',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
