-- 智程云评（SCJ）菜单、角色与授权种子
-- 目的：全新部署时，框架 SQL 里没有 SCJ 的侧边栏菜单与 scj_teacher/scj_student 角色，
--       教师登录后看不到任何入口，接口也会 403。本文补齐这部分（含 5 个权限标识）。
-- 幂等：全部使用 INSERT IGNORE（menu_id / role_id 为固定雪花值，主键冲突即跳过）。
--       已在使用的库重复执行不会覆盖管理员改过的名称、排序或授权。
-- 前提：已导入框架 SQL（sys_menu / sys_role / sys_role_menu 已存在）。
-- 注意：本文件只建角色，不建用户；教师/学生账号需在「系统管理-用户管理」中创建，
--       再到「分配角色」里勾选 SCJ教师 / SCJ学生（或自行写 sys_user_role）。
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件

-- ---------- 角色 ----------
INSERT IGNORE INTO `sys_role`
    (`role_id`, `tenant_id`, `role_name`, `role_key`, `role_sort`, `data_scope`,
     `menu_check_strictly`, `dept_check_strictly`, `status`, `del_flag`,
     `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
VALUES
    (2115255325591035906, '000000', 'SCJ教师', 'scj_teacher', 5, '1', 1, 1, '0', '0',
     103, 1, NOW(), 1, NOW(), 'SCJ seeded role'),
    (2115255326501199874, '000000', 'SCJ学生', 'scj_student', 5, '1', 1, 1, '0', '0',
     103, 1, NOW(), 1, NOW(), 'SCJ seeded role');

-- ---------- 菜单 ----------
-- 根目录
INSERT IGNORE INTO `sys_menu`
    (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`,
     `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`,
     `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
VALUES
    (2115254583073398785, 'SCJ教学', 0, 10, 'scj', NULL, NULL,
     1, 0, 'M', '0', '0', '', 'education',
     103, 1, NOW(), 1, NOW(), 'SCJ 业务根目录');

-- 教师端
INSERT IGNORE INTO `sys_menu`
    (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`,
     `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`,
     `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
VALUES
    (2115254584017117186, '课程管理', 2115254583073398785, 1, 'course', 'scj/course/index', NULL,
     1, 0, 'C', '0', '0', 'scj:course:edit', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115255323053481985, '题库管理', 2115254583073398785, 1, 'problem', 'scj/problem/index', NULL,
     1, 0, 'C', '0', '0', 'scj:problem:edit', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115255323464523777, '作业考试', 2115254583073398785, 1, 'activity', 'scj/activity/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:edit', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115255323837816833, '成绩管理', 2115254583073398785, 1, 'grade', 'scj/grade/index', NULL,
     1, 0, 'C', '0', '0', 'scj:grade:publish', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115298946004492289, '活动概览', 2115254583073398785, 5, 'activity-overview', 'scj/stats/overview/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115298946361008130, '排名', 2115254583073398785, 6, 'ranking', 'scj/stats/ranking/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115298946742689794, '提交记录', 2115254583073398785, 7, 'submission', 'scj/submission/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115424832242507777, '试卷分析', 2115254583073398785, 8, 'paper-analysis', 'scj/stats/paper/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115443455057149953, '主观题评阅', 2115254583073398785, 9, 'review', 'scj/review/index', NULL,
     1, 0, 'C', '0', '0', 'scj:grade:publish', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115443455250087937, '考试安排', 2115254583073398785, 10, 'exam', 'scj/exam/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115443455443025922, '监考台', 2115254583073398785, 11, 'proctor', 'scj/proctor/index', NULL,
     1, 0, 'C', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL),
    -- 学生端
    (2115261130260307969, '我的班级', 2115254583073398785, 2, 'my-course', 'scj/student/course/index', NULL,
     1, 0, 'C', '0', '0', '', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115261130579075074, '我的练习', 2115254583073398785, 3, 'my-activity', 'scj/student/activity/index', NULL,
     1, 0, 'C', '0', '0', '', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115261130834927617, '我的成绩', 2115254583073398785, 4, 'my-grade', 'scj/student/grade/index', NULL,
     1, 0, 'C', '0', '0', '', '',
     103, 1, NOW(), 1, NOW(), NULL),
    (2115298947459915778, '我的提交', 2115254583073398785, 5, 'my-submission', 'scj/student/submission/index', NULL,
     1, 0, 'C', '0', '0', '', '',
     103, 1, NOW(), 1, NOW(), NULL),
    -- 「作业考试」页内的查询按钮权限（列表接口用 scj:activity:list）
    (2115256407515947009, '活动查询', 2115255323464523777, 1, 'activityList', NULL, NULL,
     1, 0, 'F', '0', '0', 'scj:activity:list', '',
     103, 1, NOW(), 1, NOW(), NULL);

-- ---------- 授权 ----------
-- SCJ教师：课程/题库/作业考试/成绩 + 统计/提交/评阅/考试安排/监考（13 项）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115255325591035906, 2115254583073398785),
    (2115255325591035906, 2115254584017117186),
    (2115255325591035906, 2115255323053481985),
    (2115255325591035906, 2115255323464523777),
    (2115255325591035906, 2115255323837816833),
    (2115255325591035906, 2115256407515947009),
    (2115255325591035906, 2115298946004492289),
    (2115255325591035906, 2115298946361008130),
    (2115255325591035906, 2115298946742689794),
    (2115255325591035906, 2115424832242507777),
    (2115255325591035906, 2115443455057149953),
    (2115255325591035906, 2115443455250087937),
    (2115255325591035906, 2115443455443025922);

-- SCJ学生：我的班级/练习/成绩/提交（5 项，含根目录）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
    (2115255326501199874, 2115254583073398785),
    (2115255326501199874, 2115261130260307969),
    (2115255326501199874, 2115261130579075074),
    (2115255326501199874, 2115261130834927617),
    (2115255326501199874, 2115298947459915778);
