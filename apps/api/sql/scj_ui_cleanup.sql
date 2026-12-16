-- 智程云评（SCJ）：清理框架自带的演示菜单与公告
-- 目的：部署后侧边栏不应出现「租户管理/测试菜单/PLUS官网/工作流/我的任务/系统监控/系统工具」，
--       否则界面看起来像框架的多租户后台演示，而不是教学考试系统。
-- 做法：只置 visible='1'（隐藏），不删除行——路由与权限仍保留，管理员需要时可随时恢复。
--       本部署为单租户（DEC-05=A，租户插件已关闭），「租户管理」菜单本身即自相矛盾。
-- 回退：UPDATE `sys_menu` SET `visible`='0' WHERE `menu_id` IN (6,3,4,5,2,11616,11618);

UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 6;      -- 租户管理
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 3;      -- 系统工具
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 2;      -- 系统监控
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 4;      -- PLUS官网
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 5;      -- 测试菜单
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 11616;  -- 工作流
UPDATE `sys_menu` SET `visible` = '1' WHERE `menu_id` = 11618;  -- 我的任务

-- 框架自带的两条 2018 年演示公告改为本平台公告（原文见上方注释风格，仅覆盖标题与正文）
UPDATE `sys_notice` SET `notice_title` = '智程云评使用提示', `notice_content` = '在线编程、自动评测与考试成绩汇总。评测结果以测试点判定为准，成绩需教师发布后学生可见。'
 WHERE `notice_id` = 1;
UPDATE `sys_notice` SET `notice_title` = '考试须知', `notice_content` = '考试期间请勿刷新页面；到达截止时间系统自动交卷，以最后一次保存的答案为准。'
 WHERE `notice_id` = 2;
