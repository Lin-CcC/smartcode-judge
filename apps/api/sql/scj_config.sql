-- 智程云评（SCJ）运行参数配置
-- 目的：把登录会话有效期对齐 SDD 第 11 章（绝对 12 小时 / 空闲 2 小时）。
--       框架默认 pc 客户端为 604800s(7 天)/1800s(30 分钟)，空闲 30 分钟会让
--       考试中学生长时间只读题不请求接口时被踢出，导致自动保存失败。
-- 幂等：UPDATE 可重复执行。
-- 生效前提：sys_client 被 Redisson @Cacheable 缓存（键 global:sys_client），直接改库不会立刻生效，
--          需删除该 Redis 键，或在前端「系统管理-客户端」保存一次触发缓存清理。
-- 回退：UPDATE `sys_client` SET timeout=604800, active_timeout=1800 WHERE id IN (1,2);

UPDATE `sys_client` SET `timeout` = 43200, `active_timeout` = 7200 WHERE `id` = 1; -- pc
UPDATE `sys_client` SET `timeout` = 43200, `active_timeout` = 7200 WHERE `id` = 2; -- app
