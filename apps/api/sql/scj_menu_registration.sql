-- 智程云评（SCJ）R2 注册与审核：菜单与授权种子
-- 背景：scj_menu.sql 只给教师/学生发了菜单，院系管理员（scj_org_admin）在库里 0 条 sys_role_menu，
--       没有这批菜单则 /scj/application/**（scj:user:audit）与 /scj/invite-code/**（scj:invite:manage）
--       对院系管理员恒 403；教师的批量建号按钮（scj:user:student）同理。
-- 幂等：INSERT IGNORE + 固定 menu_id；重复执行不覆盖管理员改过的名称与排序。
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件

-- ---------- 菜单 ----------
INSERT IGNORE INTO `sys_menu`
    (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`,
     `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`,
     `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
VALUES
    -- 管理端：注册审核（含待办徽标的数据源 /scj/application/pending-count）
    (1931100000000000001, '注册审核', 2115254583073398785, 20, 'application', 'scj/admin/application/index', NULL,
     1, 0, 'C', '0', '0', 'scj:user:audit', 'user',
     103, 1, NOW(), 1, NOW(), 'R2 教师注册申请审核队列'),
    -- 管理端：院系邀请码
    (1931100000000000002, '邀请码', 2115254583073398785, 21, 'invite', 'scj/admin/invite/index', NULL,
     1, 0, 'C', '0', '0', 'scj:invite:manage', 'password',
     103, 1, NOW(), 1, NOW(), 'R2 院系邀请码管理'),
    -- 教师端：课程管理内的「批量建学生」按钮权限（F 型，不发新路径）
    (1931100000000000003, '批量建学生', 2115254584017117186, 2, '', NULL, NULL,
     1, 0, 'F', '0', '0', 'scj:user:student', '',
     103, 1, NOW(), 1, NOW(), 'R2 教师批量创建学生账号');

-- ---------- 授权 ----------
-- 院系管理员：根目录 + 注册审核 + 邀请码（该角色此前 0 条菜单，侧栏为空）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115631158558105601, 2115254583073398785),
    (2115631158558105601, 1931100000000000001),
    (2115631158558105601, 1931100000000000002);

-- SCJ教师：课程管理下新增的批量建学生按钮
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115255325591035906, 1931100000000000003);
