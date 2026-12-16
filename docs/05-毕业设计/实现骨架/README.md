# 三课题 §14 增强落地实现骨架 · 说明

> 版本：v1.0（2026-12-16）
> 依据：01/02/03 SDD v2.0 §14（功能增强与设计深化）、EXT-05/06/07
> 状态：**设计骨架（Deliverable Skeleton），非自动执行、非最终代码**

本目录将三课题 SDD v2.0 §14 的功能增强落为三类可交付工件，供开发与评审使用。

## 1. 目录与文件

```
实现骨架/
├── README.md                         # 本文件
├── 类与包结构清单.md                  # 三课题包树 + 关键类职责
├── sql/
│   ├── scj_schema_v205_qa_enhance.sql     # 课题一 增强迁移骨架
│   ├── scj_schema_v215_learn_enhance.sql  # 课题二 增强迁移骨架
│   └── scj_schema_v225_vexam_enhance.sql  # 课题三 增强迁移骨架
└── api/
    ├── qa-api-contract.yaml          # 课题一 增强接口契约（OpenAPI 3.0）
    ├── learn-api-contract.yaml       # 课题二 增强接口契约
    └── vexam-api-contract.yaml       # 课题三 增强接口契约
```

## 2. 工件内容

| 工件 | 内容 | 对应 SDD |
|---|---|---|
| SQL 迁移骨架 | `scj_add_column` 幂等加列 + 新表（错题本/断言库） | §14.3 数据字典 |
| 接口契约 | 仅列 v2.0 增强接口（OpenAPI 3.0.3），含 schema | §14.4 接口补充 |
| 类与包结构清单 | 分层包树 + 关键类职责 + 隔离约束 | §14.2 类图 / EXT-07 模块 |

## 3. 状态与红线（务必遵守）

- **非执行脚本**：SQL 为设计骨架，**不得直接在生产库执行**；须经教师评审后并入 `apps/api/sql/`，并在**全新库执行两次**验证幂等。
- **不改既定迁移**：不修改 `apps/api/sql/` 下已执行脚本；不擅自新增正式迁移号（见 U-01）。
- **号段待定**：v205/v215/v225 为建议号，最终以 04 号段表登记为准（后提交者改号）。
- **契约变更**：接口契约与 C5/C7/C8 扩展须走 `[契约]` Issue，先合契约后合代码。
- **红线不变**：不新建判题队列、不改判题 Worker/沙箱、不直连 LLM、不自动改分/发布、学生源码不出公网。

## 4. 使用流程

1. 评审三类工件（SQL 字段/契约端点/类职责）。
2. SQL：教师并入 `apps/api/sql/` 并全新库两次实跑；契约：纳入 `docs/02-设计/API接口规范` 或独立 yaml 并由前端/后端联调。
3. 类结构：按清单建包与类，`calculator` 纯函数先行 + 单测（DoD）。
4. 开关：`scj.qa/learn/vexam.enabled` 默认关，开发开。

## 5. 验证要求

- SQL：全新库执行两次无错、无重复列/表（幂等）。
- 契约：YAML 可解析（`python -c "import yaml; yaml.safe_load(open(...))"`）；端点与 SDD §14.4 一致。
- 类结构：`calculator` 无 IO 依赖；`adapter` 为唯一出站口；无跨模块读表。

## 6. 开放问题（UNKNOWN）

| 编号 | 问题 | 建议 |
|---|---|---|
| U-01 | 迁移号 v205/v215/v225 是否与既有号段冲突 | 按 04 号段表由教师 W2 登记，后提交者改号 |
| U-02 | `scj_learn_error_book`/`scj_vexam_assertion_lib` 是否本期建 | 数据量大则建，否则 P2 |
| U-03 | 断言库 `expr_spec_json` DSL 语法定稿 | C 学生 W4 前提草案，教师评审 |
| U-04 | `scj_llm_usage` 补 prompt_id/version（GAP-01） | 教师 T5 W4 前完成 |

> 所有工件以 SDD v2.0 §14 与 EXT-07 为唯一事实来源，不臆造；最终以实跑/评审为准。