# packages/contracts — 跨端契约

> 状态：**待生成**（随 M1 接口实现落地）

## 内容

| 目录 | 用途 |
|---|---|
| `openapi/scj-api.yaml` | 对外 API 的 OpenAPI 3.0 定义 |
| `schemas/llm-review.schema.json` | LLM 评阅输出契约 |
| `schemas/judge-result.schema.json` | 评测回传契约 |
| `schemas/problem-package.schema.json` | 题目导入/导出包（P1） |
| `events/events.md` | 领域事件清单与载荷 |
| `errors/error-codes.yaml` | 错误码单一来源 |

## 规则

1. 后端 DTO、前端类型、Worker 回传格式都以本目录为准。
2. 变更需版本化，并同步更新 `docs/02-设计/API接口规范.md`。
3. 前端类型由 OpenAPI 生成，禁止手写重复定义。
4. 事件载荷只增字段，不改语义；破坏性变更新建事件版本。

## 生成命令（M1）

```bash
./scripts/gen-types.sh
```
