# 03 课题三 · LLM 虚拟考生的考试系统对抗式测试平台 软件设计说明书（SDD）

> 文档编号：SCJ-SDD-03
> 版本：v2.0（2026-12-16，功能增强与设计深化）
> 作者：学生 C（评审：指导教师）
> 对应 SRS：`03-课题三-LLM虚拟考生测试平台-需求规格说明书.md` v2.0
> 引用：`00-总体需求规格说明书`、EXT-05/06/07、`docs/02-设计/*`
> 范围：`org.dromara.scj.vexam` 子系统的详细设计（基线 P0 + v2.0 增强 P1/P2），不改变 SRS 目标与 P0。

---

## 0. 文档信息

| 项 | 内容 |
|---|---|
| 文档编号 | SCJ-SDD-03 |
| 版本 | v1.0 |
| 日期 | 2026-12-16 |
| 作者 | 学生 C |
| 对应 SRS | 03 SRS v2.0 |
| 设计范围 | 人格、场景、协议运行器、断言引擎、缺陷管理/最小化/回归、C8 |
| 变更记录 | v1.0（2026-12-16）首版，覆盖 SRS v2.0 的 P0 + §16 增强 |

---

## 1. 范围与引用

需求引用：FR-VEXAM-01~43（P0）、FR-VEXAM-44~48（P1/P2，SRS §16.2）；验收 AC-VEXAM-01~15；契约 C3（LLM）、C4（监考事件）、C5（画像）、C6、C8（缺陷报告）。

红线：不做摄像头/截屏/生物识别；不做压测（已有 load_test.py）；不自动改分/处罚；不采集真实学生数据；不伪造服务端事件；不直接塞队列、不绕过权限；只在测试课程/班级/场次。

---

## 2. 总体架构

### 2.1 系统上下文（C4）

```mermaid
flowchart LR
    AD["管理员（测试工程师）"] --> FE["前端 vexam/**（4~5页，管理端）"]
    TE["教师（只读缺陷）"] --> FE
    FE --> API["后端 scj/vexam Controller"]
    API --> SVC["VexamRunService / VexamFindingService / VexamPersonaService"]
    SVC --> DB[("MySQL scj_vexam_*")]
    RUN["运行器 tools/virtual-examinee（真实HTTP）"] -->|20端点真实调用| TGT["被测考试系统（平台）"]
    RUN --> ART["scj_vexam_artifact（轨迹）"]
    SVC -->|C5 GET profile| LN["课题二画像(只读)"]
    SVC -->|C3 call(generate/review)| GW["LlmGateway"]
    SVC -->|C4 /report 7类事件| PRO["监考事件(平台)"]
    A["课题一/二(只读)"] -->|C8 GET findings/{id}| API
```

### 2.2 容器职责

| 容器 | 职责 |
|---|---|
| 管理端页面 | 运行列表/缺陷看板、人格管理、场景管理、缺陷详情（回放） |
| `VexamPersonaService`/`VexamScenarioService` | 人格/场景 CRUD、schema 校验 |
| `VexamRunService` | 发起运行、状态机、env 记录、超时 abort |
| `VexamFindingService` | 缺陷去重、最小化、状态机、复跑、C8、聚类 |
| `InvariantOracle` | 五类不变量断言（纯函数，独立于 LLM） |

### 2.3 部署与框架复用

运行器为 Python 工具（真实 HTTP 驱动，`tools/virtual-examinee/**`）；后端管理端落库；只经 C3/C4/C5 复用能力；测试数据幂等准备/清理脚本。不自建队列/LLM 客户端。

---

## 3. 设计原则

1. **判定与 LLM 解耦**：缺陷判定由 **不变量断言（确定性 Oracle）** 决定，LLM 只驱动行为/辅助归因（DEC-VEXAM-02）。
2. **真实协议**：走 20 端点真实 HTTP，不塞队列、不绕权限（DEC-VEXAM-01）。
3. **最小化真实复跑**：裁剪后必须真实重跑确认仍失败（DEC-VEXAM-03）。
4. **fixed 只能复跑触发**（DEC-VEXAM-04）。
5. **合规**：只用 7 类客户端事件（C4）、元数据-only、只测试数据（DEC-VEXAM-05/06）。

---

## 4. 模块划分

### 4.1 模块清单

| 模块 | 职责 | 关键类/脚本 |
|---|---|---|
| 人格/场景 | CRUD、traits/steps/assertions schema 校验、4 人格 8 场景 | `VexamPersonaService`、`VexamScenarioService` |
| 运行器 | 真实协议、trace、断网重连、幂等数据、超时 | `ProtocolRunner`、`prepare_data.py`、`cleanup.py` |
| 断言引擎 | 五类不变量、纯函数可单测 | `InvariantOracle`、`AssertionLib`【增强】 |
| 缺陷管理 | 去重、最小化、状态机、复跑、C8 | `VexamFindingService`、`Minimizer`、`Dedup` |
| 增强 | 断言库、覆盖矩阵、根因聚类、轨迹回放 | `CoverageMatrix`、`RootCauseCluster`、`TraceReplay` |

### 4.2 依赖方向

`Controller → Service → (Oracle/Minimizer/Cluster 纯函数 | 运行器脚本) → C3/C4/C5 / Mapper(scj_vexam_*)`。断言与最小化为纯函数/确定性，不依赖 LLM。

---

## 5. 关键流程与算法

### 5.1 运行主流程

```mermaid
sequenceDiagram
    participant A as 管理员
    participant R as VexamRunService
    participant EX as ProtocolRunner
    participant T as 被测系统
    participant O as InvariantOracle
    A->>R: POST /scj/vexam/runs {scenarioId,personaId,env}
    R->>R: 校验(开关/权限/测试数据标识)
    R->>EX: 幂等准备测试数据 + 登录
    loop 按场景步骤(≤200)
        EX->>T: 真实HTTP(开始/保存/断网重连/提交/交卷/查成绩)
        T-->>EX: 响应
        EX->>O: 逐条断言(五类不变量)
    end
    O-->>R: 失败则生成 finding(去重)
    R->>R: 最小化(真实复跑) + 落库 + 看板
```

### 5.2 不变量断言（确定性 Oracle，示例）

| 类别 | 断言 |
|---|---|
| 时间 | 交卷后 remaining 不增；重连后 remaining≈before−offline(±2s)；deadline=min(start+duration,end) |
| 状态机 | submitted 不可逆；交卷后保存返回非 2xx；未开始不能提交 |
| 幂等 | 同 client_submit_id 只一条提交；重复交卷只一条成绩；重复回调不重复加分 |
| 权限 | 读他人 attempt 403/404；非本班 start 403 |
| 分数 | 总分=Σ题目得分；重算幂等；SE 不计入最高分 |

### 5.3 最小复现（delta debugging，真实复跑）

```
steps=失败步骤序列; assert fails(steps)
n=2
while len(steps)>=2:
  切 n 块; for 每块 c: candidate=去掉c; if fails(candidate){ steps=candidate; n=max(n-1,2); break }
  else { n=min(n*2,len(steps)); if n==len(steps) break }
return steps   // 目标 ≤8 步；每次裁剪真实复跑，计入预算
```

### 5.4 覆盖矩阵与根因聚类【增强，FR-VEXAM-45/46】

```
覆盖：covered[s][c]=∃ a∈s.assertions 且 a.invariant_class==c 且有执行；覆盖率=Σcovered/(|scenarios|×5)
聚类：sig=normalize(expected|actual|invariant_class)；cluster_id=现存同sig最早簇，否则新建；
      dedup_key=hash(scenario_id+assertion_code+root_cause_signature)；同 key 合并 occurrence+1，不改判定
确定性、非 LLM；字段缺失→sig 含 unknown，单独成簇
```

### 5.5 状态机

运行：`pending→running→finished|failed|aborted`；缺陷：`open→confirmed→fixed|wontfix`（fixed 只能复跑通过触发）；非法迁移（open→fixed、fixed→open）拒绝。

---

## 6. 数据结构与数据库设计

### 6.1 表清单

| 表 | 用途 | 来源 |
|---|---|---|
| `scj_vexam_persona` / `scj_vexam_scenario` | 人格 / 场景 | 基线 |
| `scj_vexam_run` / `scj_vexam_artifact` | 运行 / 轨迹 | 基线 |
| `scj_vexam_finding` | 缺陷 | 基线 |
| `scj_vexam_assertion_lib`【增强】 | 断言库 | EXT-07 §4.1 |

### 6.2 增强表/列

```sql
CREATE TABLE IF NOT EXISTS scj_vexam_assertion_lib (
  id BIGINT NOT NULL AUTO_INCREMENT, tenant_id VARCHAR(20) DEFAULT '000000',
  code VARCHAR(64) NOT NULL, invariant_class VARCHAR(16) NOT NULL, name VARCHAR(128) NOT NULL,
  expr_spec_json JSON NULL COMMENT '增强: 声明式断言(纯函数入参→bool)',
  enabled CHAR(1) NOT NULL DEFAULT 'Y',
  create_dept BIGINT NULL, create_by BIGINT NULL, create_time DATETIME NULL,
  update_by BIGINT NULL, update_time DATETIME NULL, del_flag CHAR(1) DEFAULT '0',
  PRIMARY KEY(id), UNIQUE KEY uk_vexam_assert_code(code), KEY idx_vexam_assert_class(invariant_class)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='增强: 不变量断言库';
CALL scj_add_column('scj_vexam_finding','root_cause_signature','VARCHAR(128) NULL COMMENT ''增强: 根因签名'' AFTER dedup_key');
CALL scj_add_column('scj_vexam_finding','cluster_id','BIGINT NULL COMMENT ''增强: 根因簇id'' AFTER root_cause_signature');
```

### 6.3 C8 JSON（`vexam_finding.v1`，摘要）

`{schemaVersion, findingId, runId, severity, title, expected, actual, steps[], traceRef, assignee, status}`。规则：traceRef 可回放；steps 为最小复现（≤8）；status 迁移合法；fixed 只能复跑触发。

---

## 7. 接口设计

### 7.1 端点清单（8~9 基线 + 3 增强）

| 方法 | 路径 | 权限 |
|---|---|---|
| GET/POST | `/scj/vexam/personas` | `scj:vexam:edit/list` ADMIN |
| GET/POST | `/scj/vexam/scenarios` | ADMIN |
| POST | `/scj/vexam/runs` | ADMIN |
| GET | `/scj/vexam/runs` / `/runs/{id}` | ADMIN |
| GET | `/scj/vexam/findings` / `/{id}` | ADMIN,TEACHER |
| POST | `/scj/vexam/findings/{id}/status` | ADMIN,TEACHER（指派给自己） |
| POST | `/scj/vexam/findings/{id}/repro` | P0 复跑 |
| GET【增强】 | `/scj/vexam/runs/{id}/trace` | ADMIN,TEACHER（脱敏回放） |
| GET【增强】 | `/scj/vexam/coverage/matrix` | ADMIN |
| GET【增强】 | `/scj/vexam/findings/clusters` | ADMIN,TEACHER |

### 7.2 关键响应（轨迹回放，脱敏）

```json
{"code":200,"data":{"runId":5,"stepNo":4,"method":"POST","path":"/scj/activity/7/start",
 "statusCode":200,"durationMs":42,"keyFields":{"attemptId":9001},"traceId":"run-5-step-4","masked":true}}
```

### 7.3 错误码

`disabled`、`forbidden`、`not_found`、`invalid_config`、`invalid_state`、`test_data_required`、`real_data_forbidden`、`timeout`、`worker_offline`、`trace_missing`、`llm_budget_exceeded`、`parse_failed`。

---

## 8. 异常处理与降级

| 情况 | 行为 | 标记 |
|---|---|---|
| LLM 不可用 | 规则人格+固定脚本 | `degraded=Y` |
| LLM 解析失败 | 丢弃该批，走规则 | `parse_failed` |
| C5 画像缺失 | 默认能力档位 | `profile_source=default` |
| Worker 离线 | 提交无法判定，run 标 failed 提示 | `worker_offline` |
| 运行超时 | abort，保留已有 trace | `timeout` |
| 指向真实数据 | 拒绝运行 | `real_data_forbidden` |
| trace 不可回放 | finding 不得 confirmed | `trace_missing` |

**幂等**：测试数据准备/清理幂等；重复回调不重复计数；最小化每次真实复跑计入预算。

---

## 9. 部署与运行环境

- 进程：后端 18080、MySQL 3307、Redis 6380、Worker、前端 5180；运行器为独立 Python 脚本（`tools/virtual-examinee/**`）。
- 配置：`scj.vexam.enabled`（默认关，开发开）；运行器 `SCJ_BASE_URL` 指向被测后端；测试账号与测试课程/班级/场次。
- 定时回归（P2）：复用框架调度，不自造定时器。
- 迁移：`scj_schema_v22x.sql` 幂等；`scj_vexam_assertion_lib` 为增强表。

---

## 10. 安全与隐私

- **威胁**：越权（学生不可见）、伪造服务端事件（仅 7 类客户端事件白名单）、数据污染（只测试数据）、trace 泄露（脱敏字段白名单）。
- **AI 护栏**：LLM 只驱动行为/辅助归因，判定由 Oracle；`@ScjPortal(ADMIN)`（缺陷只读可 TEACHER）。
- **合规**：只元数据（时间/类型/等级/会话场次 id/脱敏描述）；禁摄像头/截屏/生物特征/剪贴板/定位；同意版本 `2026-10-29-v1`，保留期 1 年；测试数据可清理可重建。

---

## 11. 非功能实现

| 维度 | 实现 | 目标 |
|---|---|---|
| 性能 | 运行/缺陷列表 P95<500ms，运行详情（含 trace）<1s | NFR-VEXAM-02 |
| 容量 | 单次步骤≤200、墙钟≤3min、LLM≤10、事件≤20/次 | NFR-VEXAM-01 |
| 可靠性 | 不影响正式评测与真实数据；只测试场次 | NFR-VEXAM-03 |
| 可测试 | 断言纯函数、可单测 | NFR-VEXAM-05 |
| 质量 | 最小复现率≥80%（≤8 步）、误报≤10% | NFR-VEXAM-07 |
| 可复现 | 场景/人格/注入缺陷/种子/脚本入库 | NFR-VEXAM-08 |

---

## 12. 测试策略

- 纯逻辑：`VexamInvariantTimeTest`、`VexamInvariantStateTest`、`VexamInvariantIdempotencyTest`、`VexamInvariantPermissionTest`、`VexamInvariantScoreTest`、`VexamMinimizerTest`、`VexamDedupTest`、`VexamCoverageMatrixTest`【增强】、`VexamRootCauseClusterTest`【增强】。
- Service：`VexamFindingStateMachineTest`、`VexamPersonaSchemaTest`、`VexamScenarioSchemaTest`、`VexamEventWhitelistTest`。
- 接口：11 端点各≥2（正常+越权）；轨迹回放脱敏字段白名单断言。
- 迁移：全新库两次。E2E：`.local/vexam_e2e.py` + 场景套件。
- 变异自检：±2s 改 ±9999→time 红；去交卷后保存拒绝→state 红；幂等改「≤2 也算过」→idempotency 红；允许 open→fixed→state 红；最小化静态裁剪不复跑→minimizer 红；事件白名单去检查→event 红。

---

## 13. 演进路径

- P0：人格/场景→运行器→断言→缺陷+最小化→看板→复跑→4 场景 4 人格 10 注入缺陷。
- P1：断言库、覆盖矩阵、根因聚类、轨迹回放、夜间定时回归（FR-VEXAM-44~47）。
- P2：混沌注入参数化、差分回归（FR-VEXAM-48、VX-E1/E4）。
- 号段：迁移 `v22x`、菜单 `2122xxx`、权限 `scj:vexam:*`；与 A/B 只读 C8。

> 附：本 SDD 与 03 SRS v2.0 一一可追踪；增强项标【增强】并注来源；量化目标以实跑为准。
---

## 14. v2.0 功能增强与设计深化

> 本章在 v1.0 的 0–13 章基础上，进一步丰富虚拟考生对抗测试平台的功能与设计细节。新增均为 P1/P2，**不改变 P0 目标与红线**；须走 Gitee `[决策]/[契约]` Issue 后方可立项。

### 14.1 功能增强清单

| 编号 | 增强功能 | 优先级 | 设计要点 | 数据/接口影响 |
|---|---|---|---|---|
| VX-F1 | 断言库与声明式 DSL | P1 | 断言可复用、可组合、按五类分组；声明式规格不执行任意代码 | `scj_vexam_assertion_lib.expr_spec_json` |
| VX-F2 | 场景组合编排 | P1 | 场景模板 + 数据驱动组合成套件，提升覆盖 | `scenario.compose_json` |
| VX-F3 | 缺陷根因聚类 | P1 | 归一化签名聚类、簇聚合与趋势 | `finding.root_cause_signature/cluster_id` |
| VX-F4 | 轨迹分步回放 | P1 | 脱敏回放、失败步骤高亮、字段白名单 | `GET /runs/{id}/trace` |
| VX-F5 | 差分回归（版本对比） | P2 | 同场景新旧 commit 双跑，输出行为差异 | `run.baseline_run_id` |
| VX-F6 | 混沌注入参数化 | P2 | 网络抖动/延迟/断线强度/时长可配 | `scenario.chaos_json` |
| VX-F7 | 夜间定时回归 + 趋势 | P2 | 复用框架调度夜间回归，输出通过率/新增缺陷趋势 | 复用调度，无新表 |
| VX-F8 | 缺陷严重度自动分级 | P1 | 按不变量类别+影响面（分数/状态/权限）自动定级 | `finding.severity_auto` |
| VX-F9 | 覆盖率驱动场景生成 | P2 | 识别未覆盖的「场景×不变量」盲区并提示补场景 | 复用覆盖矩阵 |
| VX-F10 | 与 A/B 缺陷回流闭环 | P1 | C8 缺陷自动关联 A/B 页面与知识点，形成修复指引 | C8 schema 扩展 |

### 14.2 组件与类设计（类图）

```mermaid
classDiagram
    class VexamRunService { +start(cmd) runId +abort(id) }
    class ProtocolRunner { +run(scenario, persona) trace }
    class InvariantOracle { +assertAll(step, trace) failures }
    class AssertionLib { +load(class) assertions }
    class Minimizer { +minimize(steps) minimalSteps }
    class VexamFindingService { +upsert(failures) findings }
    class RootCauseCluster { +cluster(findings) clusters }
    class CoverageMatrix { +compute(runs) matrix }
    class SeverityGrader { +grade(finding) severity }
    VexamRunService --> ProtocolRunner
    ProtocolRunner --> InvariantOracle
    InvariantOracle --> AssertionLib
    VexamFindingService --> Minimizer
    VexamFindingService --> RootCauseCluster
    VexamFindingService --> SeverityGrader
    VexamRunService --> CoverageMatrix
```

### 14.3 数据字典（增强列/新表）

| 表.列 | 类型 | 含义 | 约束 |
|---|---|---|---|
| `scj_vexam_assertion_lib`（新表） | — | 断言库（code/class/expr_spec/enabled） | code 唯一 |
| `scj_vexam_finding.root_cause_signature` | VARCHAR(128) | 根因签名 | 参与 dedup_key |
| `scj_vexam_finding.cluster_id` | BIGINT | 根因簇 id | 确定性聚类 |
| `scj_vexam_finding.severity_auto` | VARCHAR(8) | 自动严重度 | P0/P1/P2/P3 |
| `scj_vexam_scenario.compose_json` | JSON | 组合编排 | P1 |
| `scj_vexam_scenario.chaos_json` | JSON | 混沌注入参数 | P2 |
| `scj_vexam_run.baseline_run_id` | BIGINT | 差分基线运行 | P2 |

### 14.4 接口补充

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/vexam/assertions` | 断言库列表（按不变量类） |
| GET | `/scj/vexam/coverage/matrix` | 场景×不变量覆盖矩阵 |
| GET | `/scj/vexam/findings/clusters` | 根因簇聚合与趋势 |
| GET | `/scj/vexam/runs/{id}/trace` | 轨迹分步回放（脱敏） |
| GET | `/scj/vexam/coverage/gaps` | 覆盖盲区提示（P2） |

### 14.5 关键算法（确定性，非 LLM）

```
根因归一化与聚类：
  sig = lower(strip_digits(expected + "|" + actual + "|" + invariant_class))
  dedup_key = hash(scenario_id + assertion_code + sig)
  同 dedup_key → 合并 occurrence+1、更新 last_run_id、不回改判定
  字段缺失 → sig 含 "unknown"，单独簇并标 reason

严重度分级（规则，可复算）：
  score 类不变量失败 → P0（分数错误）
  permission/state 失败 → P1
  idempotency 失败 → P1
  time 失败（容差外）→ P2；容差内抖动→忽略
  影响面放大：涉及多考生/多场次 → 升级一级

覆盖盲区：
  gap[s][c] = ¬∃ 执行断言 ∈ (s,c)；输出未覆盖的 (场景,不变量类) 清单
复杂度：聚类 O(finding数)；覆盖 O(|场景|×5)
```

### 14.6 异常与降级补充

- 断言库 DSL 非法 → 拒绝加载 `invalid_assertion_spec`。
- 轨迹不可回放 → `trace_missing`，finding 不得 confirmed。
- 差分基线缺失 → 回退单跑 `baseline_unavailable`。
- 混沌注入致无法区分缺陷/网络 → 标 `flaky_suspected`，多次取多数。

### 14.7 性能估算（定性）

- 覆盖矩阵/聚类为离线聚合，O(finding 数)，不阻塞运行；回放分页返回，单步 <100ms。
- 差分/夜间回归为后台任务，不占主链。

### 14.8 验收与测试补充

- 新增测试类：`VexamAssertionLibTest`（DSL 校验/纯函数）、`VexamCoverageMatrixTest`（盲区）、`VexamRootCauseClusterTest`（归一化/合并）、`VexamSeverityGradeTest`（分级规则）、`VexamTraceReplayTest`（脱敏白名单）。
- 变异自检：去签名归一化→聚类重复红；去脱敏→回放含源码红；严重度规则反转→红。

### 14.9 优先级与演进

- P1（本期）：VX-F1/F2/F3/F4/F8/F10。
- P2（迭代）：VX-F5/F6/F7/F9。
- 号段：迁移 `v22x`、菜单 `2122xxx`、权限 `scj:vexam:*`；C8 扩展走 `[契约]`。

### 14.10 变更记录

| 版本 | 日期 | 作者 | 变更摘要 |
|---|---|---|---|
| v1.0 | 2026-12-16 | C | 首版（0–13 章） |
| v2.0 | 2026-12-16 | C（评审：教师） | 增 §14 功能增强（VX-F1~F10）+ 类图/数据字典/接口/算法/测试；不改 P0 |