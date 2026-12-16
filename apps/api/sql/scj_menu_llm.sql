-- 智程云评（SCJ）LLM M1：菜单与授权种子
-- 依据 spec: docs/superpowers/specs/2026-10-29-llm-ai-usage-design.md §5.9
--   scj:llm:manage → 仅 superadmin 与 scj_org_admin（教师不得持有）
--   scj:llm:use    → scj_teacher（评阅与出题调用）
--   scj:llm:chat   → scj_student（M2 答疑上线时再发，本段不发无实现的权限点）
-- 幂等：INSERT IGNORE + 固定 menu_id；重复执行不覆盖管理员改过的名称与排序。
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件

-- ---------- 菜单 ----------
INSERT IGNORE INTO `sys_menu`
    (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`,
     `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`,
     `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
VALUES
    -- 管理端：模型目录、平台 KEY、连通测试、额度与全局用量
    (1931200000000000001, '模型与额度', 2115254583073398785, 22, 'llm-model', 'scj/llm/model/index', NULL,
     1, 0, 'C', '0', '0', 'scj:llm:manage', 'model',
     103, 1, NOW(), 1, NOW(), 'LLM M1 管理员目录与平台 KEY'),
    -- 教师与学生共用：我的 API-KEY、我的本月用量
    (1931200000000000002, '我的 AI 用量与 KEY', 2115254583073398785, 23, 'llm-credential', 'scj/llm/credential/index', NULL,
     1, 0, 'C', '0', '0', '', 'lock',
     103, 1, NOW(), 1, NOW(), 'LLM M1 本人凭证与用量'),
    -- 接口权限点（F 型，不出现在侧栏）：评阅与出题调用
    (1931200000000000003, 'AI 评阅与出题调用', 1931200000000000002, 1, '', NULL, NULL,
     1, 0, 'F', '0', '0', 'scj:llm:use', '',
     103, 1, NOW(), 1, NOW(), 'LLM M1 教师发起评阅/出题');

-- ---------- 授权 ----------
-- 院系管理员：目录与额度 + 本人凭证
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115631158558105601, 1931200000000000001),
    (2115631158558105601, 1931200000000000002);

-- SCJ教师：本人凭证 + 评阅/出题调用（不给 scj:llm:manage，避免自改端点与单价）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115255325591035906, 1931200000000000002),
    (2115255325591035906, 1931200000000000003);

-- SCJ学生：本人凭证（M1 学生可用 BYOK，但答疑场景 M2 才开放）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115255326501199874, 1931200000000000002);

-- superadmin（role_id=1）走 RuoYi 的 *:*:* 与全菜单分支，无需显式授权。
