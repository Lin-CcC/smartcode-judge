# apps/api — 后端（RuoYi-Vue-Plus 多模块）

> 状态：**未实现**（M0 设计基线）  
> 技术：Java 17 + RuoYi-Vue-Plus 5.x + Spring Boot 3.x + Sa-Token + MyBatis-Plus + Redis + MySQL 8 + MinIO

## 职责

- 复用框架：登录/会话、用户/角色/菜单/部门、字典/参数、OSS、操作日志、Excel、定时任务、代码生成。
- 自建业务：课程班级、题库版本、活动组卷、考试安排、作答提交、评测编排、成绩投影、LLM 编排、监考、统计。
- **不执行**学生代码；评测交给 `services/judge`。

## 模块

- 框架：`ruoyi-admin`、`ruoyi-common-*`、`ruoyi-modules/ruoyi-system`、`ruoyi-job`、`ruoyi-generator`。
- 业务：`ruoyi-modules/scj-crs`、`scj-qb`、`scj-act`、`scj-sub`、`scj-jud`、`scj-grd`、`scj-llm`、`scj-ana`、`scj-exm`（排考）、`scj-prc`（监考）。
- 接口暴露：`ruoyi-api`；SQL：`sql/`（`scj_schema.sql` 业务表 + `scj_menu.sql` 菜单/角色 + `scj_config.sql` 运行参数；老库按 `scj_schema_v2~v4.sql` 升级）。

依赖规则见 [SDD](../../docs/02-设计/软件详细设计说明书.md) 第 4 章与 [目录结构](../../docs/02-设计/项目目录结构.md)。

## 目标命令（M1）

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
./mvnw test
./mvnw verify
```

## 约束

- **不修改框架核心源码**；扩展走新增模块、AOP 或事件监听。
- `scj-*` 只依赖 `ruoyi-common-*`，不依赖 `ruoyi-system` 内部 Mapper。
- 业务表一律 `scj_` 前缀；不向 `sys_user` 添加教学业务字段。
- 所有 DDL 通过 Flyway（`scj_*`）；禁止 `ddl-auto=update`。
- 所有按 ID 访问的接口必须同时通过 `@SaCheckPermission` 与 `ScjAccessGuard`。
- 写操作写 `sys_oper_log`（`@Log`）；关键业务明细写 `scj_*` 并记录 `request_id`。
- 框架 tag 锁定；升级走独立分支并跑框架冒烟 + 主链路 E2E。

## 关联文档

- [SDD](../../docs/02-设计/软件详细设计说明书.md)
- [数据库设计](../../docs/02-设计/数据库设计.md)
- [API 规范](../../docs/02-设计/API接口规范.md)
- [技术选型与 ADR](../../docs/00-知识库/05-技术选型与ADR.md)
