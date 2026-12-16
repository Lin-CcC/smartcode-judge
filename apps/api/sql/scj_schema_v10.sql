-- SCJ v10：活动支持多个教学班
-- scj_activity.class_id 保留为“主班”（排考默认值、统计默认口径），
-- 真实归属以 scj_activity_class 为准；脚本可重复执行（CREATE IF NOT EXISTS + INSERT IGNORE）。

CREATE TABLE IF NOT EXISTS scj_activity_class (
    id          BIGINT   NOT NULL AUTO_INCREMENT,
    activity_id BIGINT   NOT NULL,
    class_id    BIGINT   NOT NULL,
    create_time DATETIME NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_scj_activity_class (activity_id, class_id),
    KEY idx_scj_activity_class_class (class_id, activity_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '活动与教学班多对多';

INSERT IGNORE INTO scj_activity_class (activity_id, class_id, create_time)
SELECT id, class_id, create_time
FROM scj_activity
WHERE del_flag = '0';
