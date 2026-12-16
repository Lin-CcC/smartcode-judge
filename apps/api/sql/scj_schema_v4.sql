-- 智程云评（SCJ）v4 迁移：考试安排、服务端计时、监考事件
-- 执行：mysql --default-character-set=utf8mb4 -D `ry-vue` < 本文件
-- 幂等：表用 IF NOT EXISTS；列存在则跳过。

DELIMITER $$

DROP PROCEDURE IF EXISTS scj_add_column$$
CREATE PROCEDURE scj_add_column(
    IN tbl VARCHAR(64) CHARACTER SET utf8mb4,
    IN col VARCHAR(64) CHARACTER SET utf8mb4,
    IN col_ddl VARCHAR(512) CHARACTER SET utf8mb4)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col) THEN
        SET @ddl = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN `', col, '` ', col_ddl);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CALL scj_add_column('scj_attempt', 'deadline_at', 'DATETIME NULL COMMENT ''服务端截止时间，超时自动交卷'' AFTER started_at')$$
CALL scj_add_column('scj_attempt', 'ip_first', 'VARCHAR(64) NULL AFTER deadline_at')$$
CALL scj_add_column('scj_attempt', 'ua_first', 'VARCHAR(512) NULL AFTER ip_first')$$
CALL scj_add_column('scj_attempt', 'last_autosave_at', 'DATETIME NULL COMMENT ''最后一次服务端自动保存'' AFTER ua_first')$$
CALL scj_add_column('scj_attempt', 'session_id', 'BIGINT NULL COMMENT ''所属考试场次'' AFTER last_autosave_at')$$

DROP PROCEDURE scj_add_column$$

DELIMITER ;

CREATE TABLE IF NOT EXISTS scj_exam_room (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    campus      VARCHAR(64)  NULL,
    building    VARCHAR(64)  NOT NULL,
    room_no     VARCHAR(32)  NOT NULL,
    capacity    INT          NOT NULL,
    equipment   VARCHAR(255) NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'active',
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_exam_room (tenant_id, building, room_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '考场';

CREATE TABLE IF NOT EXISTS scj_exam_session (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id    VARCHAR(20)  DEFAULT '000000',
    activity_id  BIGINT       NOT NULL,
    class_id     BIGINT       NULL,
    room_id      BIGINT       NOT NULL,
    start_at     DATETIME     NOT NULL,
    end_at       DATETIME     NOT NULL,
    duration_min INT          NOT NULL DEFAULT 120,
    capacity     INT          NOT NULL,
    status       VARCHAR(16)  NOT NULL DEFAULT 'draft' COMMENT 'draft/published/closed',
    published_at DATETIME     NULL,
    create_dept  BIGINT       NULL,
    create_by    BIGINT       NULL,
    create_time  DATETIME     NULL,
    update_by    BIGINT       NULL,
    update_time  DATETIME     NULL,
    del_flag     CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_session_activity (activity_id),
    KEY idx_scj_session_room_time (room_id, start_at, end_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '考试场次';

CREATE TABLE IF NOT EXISTS scj_exam_seat (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id     VARCHAR(20)  DEFAULT '000000',
    session_id    BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    seat_no       VARCHAR(16)  NOT NULL,
    ticket_no     VARCHAR(32)  NOT NULL,
    status        VARCHAR(16)  NOT NULL DEFAULT 'assigned' COMMENT 'assigned/checked_in/absent',
    checked_in_at DATETIME     NULL,
    create_dept   BIGINT       NULL,
    create_by     BIGINT       NULL,
    create_time   DATETIME     NULL,
    update_by     BIGINT       NULL,
    update_time   DATETIME     NULL,
    del_flag      CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_seat_session_no (session_id, seat_no),
    UNIQUE KEY uk_scj_seat_session_user (session_id, user_id),
    KEY idx_scj_seat_ticket (ticket_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '座位与准考证';

CREATE TABLE IF NOT EXISTS scj_exam_invigilator (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id  VARCHAR(20)  DEFAULT '000000',
    session_id BIGINT       NOT NULL,
    user_id    BIGINT       NOT NULL,
    role       VARCHAR(16)  NOT NULL DEFAULT 'chief' COMMENT 'chief/patrol/tech',
    status     VARCHAR(16)  NOT NULL DEFAULT 'assigned',
    checkin_at DATETIME     NULL,
    create_dept BIGINT      NULL,
    create_by   BIGINT      NULL,
    create_time DATETIME    NULL,
    update_by   BIGINT      NULL,
    update_time DATETIME    NULL,
    del_flag    CHAR(1)     DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_inv_session_user (session_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '监考安排';

CREATE TABLE IF NOT EXISTS scj_exam_incident (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id    VARCHAR(20)  DEFAULT '000000',
    session_id   BIGINT       NULL,
    activity_id  BIGINT       NOT NULL,
    user_id      BIGINT       NULL,
    type         VARCHAR(32)  NOT NULL COMMENT 'offline/reconnect/blur/paste/multi_tab/no_answer/late_checkin/force_submit',
    level        VARCHAR(16)  NOT NULL DEFAULT 'warn' COMMENT 'info/warn/critical',
    detail       VARCHAR(1000) NULL,
    status       VARCHAR(16)  NOT NULL DEFAULT 'open' COMMENT 'open/handled',
    handled_by   BIGINT       NULL,
    handled_at   DATETIME     NULL,
    create_dept  BIGINT       NULL,
    create_by    BIGINT       NULL,
    create_time  DATETIME     NULL,
    update_by    BIGINT       NULL,
    update_time  DATETIME     NULL,
    del_flag     CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_incident_session (session_id, status),
    KEY idx_scj_incident_activity (activity_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '监考事件';
