-- 院系管理员角色。幂等：已存在则不重复插入。
INSERT INTO sys_role (role_id, tenant_id, dept_id, role_name, role_key, role_sort, data_scope,
                      menu_check_strictly, dept_check_strictly, status, del_flag, create_dept, create_by, create_time)
SELECT 2115500000000000010, '000000', 103, '院系管理员', 'scj_org_admin', 4, 5, 1, 1, '0', '0', 103, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_key = 'scj_org_admin' AND del_flag = '0');
