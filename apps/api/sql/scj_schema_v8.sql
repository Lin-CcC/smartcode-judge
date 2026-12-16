-- SCJ v8：题目参考解 + 非计分自测通道
-- 依据 spec: docs/superpowers/specs/2026-10-29-problem-set-naming-and-selftest-design.md §3
--
-- 菜单文案改名不放本文件：sys_menu 是并行会话界面回归正在依赖的共享数据，
-- 改名另立 scj_menu_rename_problemset.sql，等接缝协调后单独执行。

CREATE TABLE IF NOT EXISTS scj_problem_solution (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    problem_id  BIGINT       NOT NULL COMMENT '题号',
    language    VARCHAR(16)  NOT NULL COMMENT 'c/cpp/java/python，一题一语言最多一份有效记录',
    source_code MEDIUMTEXT   NOT NULL COMMENT '教师参考解',
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_solution_problem (problem_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '题目参考解';

-- 不建 (problem_id, language) 唯一键：逻辑删除下唯一键会在反复删除后互相冲突，
-- 一题一语言一份由 ProblemService.saveSolution 的"先查后写"保证。

CREATE TABLE IF NOT EXISTS scj_selftest_run (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    problem_id     BIGINT       NOT NULL COMMENT '题号',
    user_id        BIGINT       NOT NULL COMMENT '发起人（教师或学生）',
    actor_role     VARCHAR(16)  NOT NULL COMMENT 'teacher|student',
    case_scope     VARCHAR(8)   NOT NULL COMMENT 'sample|all',
    language       VARCHAR(16)  NOT NULL,
    source_code    MEDIUMTEXT   NOT NULL,
    case_total     INT          NOT NULL DEFAULT 0 COMMENT '本次实际跑了几个用例',
    status         VARCHAR(16)  NOT NULL DEFAULT 'queued' COMMENT 'queued|running|finished|failed',
    verdict        VARCHAR(8)   NULL,
    compile_output TEXT         NULL,
    finish_at      DATETIME     NULL,
    fail_reason    VARCHAR(200) NULL,
    create_dept    BIGINT       NULL,
    create_by      BIGINT       NULL,
    create_time    DATETIME     NULL,
    update_by      BIGINT       NULL,
    update_time    DATETIME     NULL,
    del_flag       CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_problem (problem_id, create_time),
    KEY idx_scj_selftest_user (user_id, create_time),
    KEY idx_scj_selftest_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '非计分自测执行记录';

CREATE TABLE IF NOT EXISTS scj_selftest_run_case (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    run_id         BIGINT       NOT NULL COMMENT '所属自测',
    case_id        BIGINT       NOT NULL,
    sort_no        INT          NOT NULL DEFAULT 1,
    sample_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT 'Y 样例 / N 隐藏（执行时快照）',
    verdict        VARCHAR(8)   NOT NULL,
    time_ms        INT          NULL,
    memory_kb      INT          NULL,
    output_excerpt VARCHAR(500) NULL,
    create_dept    BIGINT       NULL,
    create_by      BIGINT       NULL,
    create_time    DATETIME     NULL,
    update_by      BIGINT       NULL,
    update_time    DATETIME     NULL,
    del_flag       CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_case_run (run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '自测逐用例结果';
