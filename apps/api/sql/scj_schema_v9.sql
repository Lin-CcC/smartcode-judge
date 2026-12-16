-- SCJ v9：编程语言限定（课程默认 + 活动要求）
-- 依据 spec: docs/superpowers/specs/2026-10-30-language-restriction-design.md §4
--
-- 注意：MySQL 8 没有 ADD COLUMN IF NOT EXISTS，本文件不可重复执行（第二次报 Duplicate column name）。
-- 执行前先跑 spec §4 的 information_schema 探测；已有列时把对应语句注释掉再跑。

ALTER TABLE scj_course   ADD COLUMN languages VARCHAR(64) NULL COMMENT '课程默认要求语言，空为不限';
ALTER TABLE scj_activity ADD COLUMN languages VARCHAR(64) NULL COMMENT '本题目集要求语言，发布时固化，空为不限';
