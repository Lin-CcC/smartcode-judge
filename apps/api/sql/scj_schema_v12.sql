-- SCJ v12：教师注册申请 + 院系邀请码（R2）
-- 依据 spec: docs/superpowers/specs/2026-10-29-three-portal-roles-registration-design.md §5
--
-- 只加表与参数行，不动既有表；脚本可重复执行。
-- 菜单与角色分配另立 scj_menu_registration.sql，避免与界面回归依赖的共享数据混在一起。

CREATE TABLE IF NOT EXISTS scj_user_application (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id       VARCHAR(20)  DEFAULT '000000',
    apply_no        VARCHAR(32)  NOT NULL COMMENT '对外单号 RAyyyymmdd-nnnn',
    user_name       VARCHAR(30)  NOT NULL COMMENT '拟用登录名',
    nick_name       VARCHAR(30)  NOT NULL COMMENT '真实姓名',
    staff_no        VARCHAR(32)  NOT NULL COMMENT '工号',
    phonenumber     VARCHAR(20)  NULL COMMENT '手机号',
    email           VARCHAR(64)  NULL COMMENT '邮箱',
    dept_id         BIGINT       NULL COMMENT '院系（sys_dept.dept_id）',
    title_info      VARCHAR(120) NULL COMMENT '职称/授课课程',
    password_hash   VARCHAR(100) NOT NULL COMMENT '注册自设密码的 BCrypt 值，审核通过才建号',
    invite_code_id  BIGINT       NULL COMMENT '命中的邀请码，可空',
    status          VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'pending/approved/rejected/expired/activated',
    reviewer_id     BIGINT       NULL,
    review_time     DATETIME     NULL,
    review_note     VARCHAR(255) NULL COMMENT '驳回理由，rejected 时必填',
    user_id         BIGINT       NULL COMMENT '通过后回填 sys_user.user_id',
    ip              VARCHAR(64)  NULL,
    ua              VARCHAR(255) NULL,
    create_dept     BIGINT       NULL,
    create_by       BIGINT       NULL,
    create_time     DATETIME     NULL,
    update_by       BIGINT       NULL,
    update_time     DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_apply_no (apply_no),
    UNIQUE KEY uk_scj_apply_user_status (user_name, status),
    KEY idx_scj_apply_status_time (status, create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '教师注册申请';

-- user_name 不单独建唯一键：单列唯一会把「被驳回后换单号重提」永久锁死。
-- 这里按 (user_name, status) 唯一，既挡住并发提交出两条 pending，又允许驳回/过期后重提；
-- 已存在 sys_user 同名时由服务端预检拒绝。

CREATE TABLE IF NOT EXISTS scj_invite_code (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    code        VARCHAR(32)  NOT NULL COMMENT '邀请码',
    role_key    VARCHAR(32)  NOT NULL DEFAULT 'scj_teacher' COMMENT '命中后授予的角色',
    dept_id     BIGINT       NULL COMMENT '邀请码归属院系',
    max_uses    INT          NOT NULL DEFAULT 1 COMMENT '最大使用次数',
    used_count  INT          NOT NULL DEFAULT 0 COMMENT '已使用次数',
    valid_until DATETIME     NULL COMMENT '过期时间，NULL 表示不过期',
    status      VARCHAR(16)  NOT NULL DEFAULT 'active' COMMENT 'active/exhausted/expired/revoked',
    creator_id  BIGINT       NULL,
    remark      VARCHAR(255) NULL,
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_invite_code (code),
    KEY idx_scj_invite_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '院系邀请码';

-- 运行参数：sys_config.config_id 非自增，固定高位 id + WHERE NOT EXISTS 保证可重复执行。
INSERT INTO sys_config (config_id, config_name, config_key, config_value, config_type, remark, create_time)
SELECT 1930000000000000001, '教师注册开关', 'scj.register.enabled', 'true', 'N', '教师自助注册总开关；关闭后仅管理员建号', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'scj.register.enabled');

INSERT INTO sys_config (config_id, config_name, config_key, config_value, config_type, remark, create_time)
SELECT 1930000000000000002, '注册 IP 限流', 'scj.register.ip-apply-limit', '5', 'N', '同一 IP 每小时允许的注册申请次数', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'scj.register.ip-apply-limit');

INSERT INTO sys_config (config_id, config_name, config_key, config_value, config_type, remark, create_time)
SELECT 1930000000000000003, '申请有效期', 'scj.register.apply-valid-days', '30', 'N', '待审申请超过该天数视为过期', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'scj.register.apply-valid-days');

INSERT INTO sys_config (config_id, config_name, config_key, config_value, config_type, remark, create_time)
SELECT 1930000000000000004, '邀请码自动通过', 'scj.register.invite-auto-approve', 'true', 'N', '命中有效邀请码是否自动通过（仍走建号事务）', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'scj.register.invite-auto-approve');

INSERT INTO sys_config (config_id, config_name, config_key, config_value, config_type, remark, create_time)
SELECT 1930000000000000005, '学生登录名校验', 'scj.student.username-rule', '^\\d{6,20}$', 'N', '批量建学生号时的登录名（学号）格式', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'scj.student.username-rule');
