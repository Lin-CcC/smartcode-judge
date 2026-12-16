# 课题三 需求规格说明书：LLM 虚拟考生的考试系统对抗式测试平台的设计与实现

> 学生：C
> 版本：v2.0（2026-12-16，AI / AI Agent 增强修订）
> 状态：待评审
> 上位文档：[总体需求规格说明书](00-总体需求规格说明书.md)（FR-EXT / NFR-EXT / DEC-EXT 对本文全部生效）
> 平台基线：[软件需求规格说明书](../../01-需求/软件需求规格说明书.md)（尤其 FR-SUB / FR-JUD / FR-EXM / FR-PRC）
> 契约原文：[学生协作开发指南 §3](../学生协作开发指南.md)（C1 / C4 / C5 / C6 / C8）
> 任务书原文：[学生协作开发指南 §5.3](../学生协作开发指南.md)
> 分工与仓库操作：[合作分工与 Gitee 协作方案](04-合作分工与Gitee协作方案.md)

---

## 1. 引言

### 1.1 问题陈述

在线考试系统的缺陷往往只在「真实的人 + 真实的时间 + 真实的网络」组合下出现：断线重连后剩余时间没扣、交卷后还能保存答案、重复交卷产生两条成绩、非本班学生拿到活动 id 就能开始作答。平台的单元测试覆盖纯逻辑，四套 HTTP E2E 覆盖正常路径，**这些组合靠人工走查**，结果是：

- 缺陷在真实考场才暴露，影响真实学生；
- 事后无法复现，教师只能凭描述猜；
- 修复后没有回归保障，同类缺陷反复出现。

本课题用 **LLM 驱动的人格化虚拟考生**，按**真实考试协议**跑完整场考试，把「应该发生什么」显式建模为**不变量**，自动比对「实际发生了什么」，产出带**最小复现**与可回放 trace 的缺陷报告；修复后复跑同一场景形成回归。

### 1.2 与同类工作的差异

| 维度 | 同类「UI 自动化 / 脚本压测」 | 本课题 |
|---|---|---|
| 行为来源 | 固定脚本 | **人格 + 策略**，按响应自适应选择下一步 |
| 判定依据 | 截图 / 响应码 | **显式不变量**（时间、状态机、幂等、权限、分数） |
| 缺陷产物 | 一张截图 | 期望/实际/步骤/**最小复现**/可回放 trace |
| 回归 | 人工重跑 | 同一 finding 一键复跑，通过才置 fixed |
| 与压测的区别 | 并发量 | 本课题**不做压测**（已有 `.local/load_test.py`），做协议与状态机正确性 |

### 1.3 创新点

1. 人格化虚拟考生 + 真实协议驱动（不绕过权限校验，不直接塞队列）。
2. 预期不变量显式建模、自动判定，五类覆盖考试系统的关键正确性。
3. 缺陷最小化：从一条长 trace 自动裁剪到最短复现步骤（目标 ≤ 8 步）。

### 1.4 术语

沿用总体 SRS §1.5：人格、场景、不变量、最小复现、缺陷报告（finding）、降级。本文补充：

- **步骤（Step）**：一次真实 HTTP 调用或一次等待/断网动作，带请求、响应码、关键字段、时间戳、trace id。
- **断言（Assertion）**：对步骤结果或跨步骤关系的判定，绑定一条不变量。
- **trace**：一次运行的完整步骤序列与响应摘要，落 `scj_vexam_artifact`，不含个人信息。
- **注入缺陷（Injected Defect）**：为验证捕获率而人为引入的已知错误（如改错剩余时间计算、去掉幂等键），必须在独立分支/环境，验完还原。
- **非平凡缺陷**：不是文案/样式问题，而是时间、状态机、幂等、权限、分数五类不变量之一的违反。

### 1.5 编号与优先级

`US-VEXAM-NN` / `FR-VEXAM-NN` / `NFR-VEXAM-NN` / `AC-VEXAM-NN` / `DEC-VEXAM-NN` / `Q-VEXAM-NN`。P0/P1/P2 同总体 SRS。

---

## 2. 总体描述

### 2.1 定位与角色

| 角色 | 能做什么 |
|---|---|
| 管理员（测试工程师） | 管理人格/场景、发起运行、看缺陷看板、更新缺陷状态 |
| 教师 | 只读缺陷看板（与自己模块相关）、确认/修复指派给自己的缺陷 |
| 学生 | **完全不可见** |
| 虚拟考生 | 无头测试主体，用测试账号走真实协议；不是真实用户，不新增角色 |
| 课题一/二 | 作为缺陷修复方消费 C8；A/B 的页面也是 C 的被测对象 |

### 2.2 被测协议清单（真实端点，已核对代码）

| 阶段 | 方法与路径 | 端 | 说明 |
|---|---|---|---|
| 登录 | `POST /auth/login` | — | 测试账号 + clientId |
| 活动列表 | `GET /scj/activity/my` | STUDENT | 学生可见活动 |
| 活动详情 | `GET /scj/activity/{id}` | TEACHER, STUDENT | 可见性红线 |
| 题目列表 | `GET /scj/activity/{id}/problems` | STUDENT | 活动内题目 |
| 语言集合 | `GET /scj/activity/{id}/problems/{problemId}/languages` | STUDENT | 允许语言 |
| 开始作答 | `POST /scj/activity/{id}/start` | STUDENT | 创建 attempt，返回服务端截止时间 |
| 我的作答 | `GET /scj/activity/{id}/my-attempt` | STUDENT | 恢复作答 |
| 作答详情 | `GET /scj/activity/attempt/{attemptId}` | TEACHER, STUDENT | 剩余时间、状态 |
| 保存答案 | `POST /scj/answer` | STUDENT | 自动保存 |
| 读答案 | `GET /scj/answer/my` | STUDENT | 断线恢复 |
| 提交代码 | `POST /scj/submission` | STUDENT | 计分提交，幂等键 `client_submit_id` |
| 提交详情 | `GET /scj/submission/{id}`、`/{id}/cases`、`/{id}/detail` | STUDENT | 判定与逐用例 |
| 我的提交 | `GET /scj/submission/my` | STUDENT | 列表 |
| 运行样例 | `POST /scj/submission/sample`、`GET /scj/submission/sample/{runId}` | STUDENT | 非计分自测 |
| 交卷 | `POST /scj/activity/attempt/{attemptId}/submit` | STUDENT | 状态迁移不可逆 |
| 我的成绩 | `GET /scj/grade/my` | STUDENT | 分数一致性 |
| 客户端入场 | `POST /scj/proctor/client/entry/start`、`GET /scj/proctor/client/entry/status` | STUDENT | 场次与规则 |
| 心跳 | `POST /scj/proctor/client/heartbeat` | STUDENT | 在线状态 |
| 事件上报 | `POST /scj/proctor/client/report` | STUDENT | ≤20 条/次，7 种类型 |
| 客户端结束 | `POST /scj/proctor/client/end` | STUDENT | 离场 |

> 协议覆盖率的分母 = 上表关键端点 + 状态迁移清单（W2 前与教师确认并冻结清单，入库为 `tools/virtual-examinee/protocol_inventory.json`）。

### 2.3 接缝

| 用途 | 接缝 | 说明 |
|---|---|---|
| 被测系统 | 真实 HTTP 协议（§2.2） | **不绕过权限校验、不直接塞队列** |
| 监考事件 | C4 `POST /scj/proctor/client/report` | 只用 7 种客户端类型 |
| 能力档位 | C5 `GET /scj/learn/profile/{userId}` | B 未上线用默认值并标注 |
| 造一次真实提交 | 与普通学生相同的接口 | 需要时才调用 |
| 执行证据（如需） | C1 `startForAgent` | 一般不需要；虚拟考生走真实提交链路 |
| LLM | C3 `LlmGateway.call`，`scene="generate"`（人格/探针生成）与 `review`（缺陷归因） | ≤10 次/任务 |
| 对外输出 | C8 `GET /scj/vexam/findings/{id}` → `vexam_finding.v1` | A/B/教师消费 |
| 权限与端边界 | C6 `@ScjPortal({Portal.ADMIN})`（缺陷只读可加 TEACHER） | 学生端不可见 |

### 2.4 约束与假设

- 不做摄像头/截屏/生物识别；不采集真实学生数据；不做压测；不自动改分/处罚；不替代人工监考。
- 只在测试课程/测试班级/测试场次制造事件；事后清理或独立测试库。
- `apps/exam-client` 默认只读，改动需 Issue 获批（Q-EXT-05）。
- 假设教师提供测试账号与测试活动种子脚本（可复用 `.local/seed_scj.py`、`.local/setup_accounts.py`）。
- 假设注入缺陷只在独立分支/环境进行，验完必须还原并复跑回归。

---

## 3. 用户故事

| ID | 作为 | 我想要 | 以便 | 验证断言 |
|---|---|---|---|---|
| US-VEXAM-01 | 测试工程师 | 定义人格（能力、速度、错误率、网络行为、多标签） | 覆盖不同考生行为 | 4 种人格行为可区分；traits 落库 |
| US-VEXAM-02 | 测试工程师 | 定义场景（步骤 + 断言） | 覆盖关键协议与状态迁移 | 8 个场景可运行；断言绑定不变量 |
| US-VEXAM-03 | 测试工程师 | 一键发起运行 | 考前自动体检 | run 落库，trace 完整，状态机正确 |
| US-VEXAM-04 | 测试工程师 | 看到每步请求/响应/时间戳 | 定位问题 | trace 可回放；无个人信息 |
| US-VEXAM-05 | 测试工程师 | 自动判定不变量 | 不靠人眼找缺陷 | 五类不变量各有断言；违反即 finding |
| US-VEXAM-06 | 测试工程师 | 得到带最小复现的缺陷报告 | 快速修复 | ≤8 步复现率 ≥80%；期望/实际/步骤/traceRef 齐全 |
| US-VEXAM-07 | 测试工程师 | 缺陷去重 | 不被同一根因刷屏 | 同场景同断言同根因合并 |
| US-VEXAM-08 | 教师 | 在看板确认/指派/关闭缺陷 | 责任到人 | 状态机 open→confirmed→fixed/wontfix 合法 |
| US-VEXAM-09 | 教师（A/B） | 修复后复跑同一 finding | 确认修好了 | 复跑通过才置 fixed；不通过保持 confirmed |
| US-VEXAM-10 | 测试工程师 | 注入已知缺陷验证捕获率 | 证明平台有效 | 10 个注入缺陷捕获 ≥80% |
| US-VEXAM-11 | 测试工程师 | 按画像生成人格能力档位 | 让虚拟考生像真实学生 | 读 C5；缺失用默认并标 `profile_source=default` |
| US-VEXAM-12 | 测试工程师 | 测试数据可清理可重建 | 不污染真实数据 | 幂等准备脚本；env_json 记录账号与活动 id |
| US-VEXAM-13 | 测试工程师 | LLM 不可用时仍能跑 | 不因模型故障停摆 | 规则人格 + 固定脚本，标 degraded |
| US-VEXAM-14 | 学生 | 不被虚拟考生影响 | 真实考试不受干扰 | 只在测试场次；正式活动无虚拟考生数据 |

---

## 4. 功能需求

### 4.1 人格与场景管理

| ID | 优先级 | 需求 |
|---|---|---|
| FR-VEXAM-01 | P0 | 系统必须提供人格管理（增删改查、启用/停用），traits 至少含：`ability_level`（能力档位）、`answer_speed`、`error_rate`、`network_behavior`（稳定/抖动/断线）、`multi_tab`（是否多标签）。 |
| FR-VEXAM-02 | P0 | P0 必须实现 4 种人格：快而错、慢而稳、边界党、网络抖动（多标签作为第 5 种 P1 或并入网络抖动）。 |
| FR-VEXAM-03 | P0 | 系统必须提供场景管理，场景含 `steps_json`（步骤序列）与 `assertions_json`（断言集合），提供模板与校验。 |
| FR-VEXAM-04 | P0 | P0 必须实现 ≥8 个场景：正常完考、断线重连、迟到入场、超时自动交卷、重复交卷、多标签/重复登录、非本班越权、提交幂等。 |
| FR-VEXAM-05 | P0 | 人格/场景必须做 schema 校验；非法配置拒绝保存并指出字段。 |
| FR-VEXAM-06 | P1 | 系统应当支持 LLM 生成人格变体与探针步骤（`scene=generate`，批量，≤10 次/任务），生成结果必须过 schema 校验。 |
| FR-VEXAM-07 | P1 | 系统应当支持按 C5 画像生成能力档位；画像缺失时用默认值并在 `env_json` 标 `profile_source=default`。 |

### 4.2 运行器（真实协议）

| ID | 优先级 | 需求 |
|---|---|---|
| FR-VEXAM-08 | P0 | 运行器必须通过**真实 HTTP** 调用 §2.2 的端点，携带真实登录令牌；禁止直接往 Redis 队列塞任务、禁止绕过权限校验。 |
| FR-VEXAM-09 | P0 | 运行前必须幂等准备测试数据：测试课程/班级/活动/题目/测试账号；重复运行不产生重复数据。 |
| FR-VEXAM-10 | P0 | 每步必须记录：请求方法与路径、请求摘要（脱敏）、响应码、关键响应字段、时间戳、trace id；落 `scj_vexam_artifact`。 |
| FR-VEXAM-11 | P0 | 运行必须有状态机：`pending → running → finished / failed / aborted`；单次运行步骤 ≤200。 |
| FR-VEXAM-12 | P0 | 运行必须支持断网/重连模拟（暂停心跳 + 等待 + 恢复），等待时长按场景配置；时间断言允许 2 秒误差。 |
| FR-VEXAM-13 | P0 | 运行必须记录环境：后端地址、Worker 状态、测试账号 id、活动 id、场次 id、commit/分支、人格与场景 id、`profile_source`。 |
| FR-VEXAM-14 | P0 | 单次完整考试场景墙钟 ≤3 分钟；超时自动 abort 并记录原因。 |
| FR-VEXAM-15 | P0 | 运行不得影响正式计分评测与真实学生数据；只在测试场次活动。 |
| FR-VEXAM-16 | P1 | 系统应当支持夜间定时触发与手动触发；定时任务复用框架调度，不自造定时器。 |

### 4.3 断言引擎与不变量

| ID | 优先级 | 需求 |
|---|---|---|
| FR-VEXAM-17 | P0 | 断言引擎必须支持五类不变量，每类至少 2 条断言：时间、状态机、幂等、权限、分数。 |
| FR-VEXAM-18 | P0 | **时间**：交卷后剩余时间不得增加；重连后剩余时间 = 原剩余 − 断线时长（±2s）；`deadline_at = min(started_at + duration, activity.end_at)`；到点后拒绝新提交。 |
| FR-VEXAM-19 | P0 | **状态机**：`in_progress → submitted` 不可逆；交卷后不能再保存答案；未开始不能提交；活动结束后不能开始。 |
| FR-VEXAM-20 | P0 | **幂等**：同一 `attempt + problem + client_submit_id` 只产生一条提交；重复交卷只产生一条成绩；重复回调不重复加分。 |
| FR-VEXAM-21 | P0 | **权限**：学生不能读他人 attempt/成绩；非本班学生不能开始活动；学生不能访问教师/管理端接口。 |
| FR-VEXAM-22 | P0 | **分数**：总分 = 题目得分之和（按活动计分策略）；重算幂等；SE 不计入最高分比较。 |
| FR-VEXAM-23 | P0 | 断言必须可单测：纯函数输入（步骤序列 + 响应摘要）→ 输出（pass/fail + 期望 + 实际）；不依赖网络。 |
| FR-VEXAM-24 | P0 | 断言失败必须生成 finding，含期望、实际、步骤、traceRef、严重度、不变量类别。 |
| FR-VEXAM-25 | P1 | 系统应当支持自定义断言（SPJ 式），但必须过 schema 校验且不得执行任意代码。 |

### 4.4 缺陷报告、最小化与回归

| ID | 优先级 | 需求 |
|---|---|---|
| FR-VEXAM-26 | P0 | finding 必须去重：同场景 + 同断言 + 同根因合并为一条，记录出现次数与最近运行 id。 |
| FR-VEXAM-27 | P0 | 系统必须做**最小复现**：从步骤序列中逐步删除非必要步骤，直到缺陷不再复现；保留最短序列，目标 ≤8 步。 |
| FR-VEXAM-28 | P0 | 最小化必须真实复跑验证（不是静态裁剪）；每次裁剪后重跑断言，确认仍失败才保留裁剪。 |
| FR-VEXAM-29 | P0 | finding 必须符合 C8 `vexam_finding.v1`：`findingId`、`runId`、`severity`、`title`、`expected`、`actual`、`steps[]`、`traceRef`、`assignee`、`status`。 |
| FR-VEXAM-30 | P0 | `traceRef` 必须指向可回放的 artifact（`scj_vexam_artifact:<id>`）；无法回放的 finding 不得标记为已确认。 |
| FR-VEXAM-31 | P0 | 状态机：`open → confirmed → fixed / wontfix`；`fixed` 必须由**复跑通过**触发，不得手工直接置 fixed。 |
| FR-VEXAM-32 | P0 | 系统必须支持「复跑同一 finding」：用原场景 + 原人格 + 最小步骤重跑，通过则置 fixed，不通过保持 confirmed 并记录新 runId。 |
| FR-VEXAM-33 | P0 | 严重度分级：`critical`（分数/权限/数据丢失）、`major`（时间/状态机/幂等）、`minor`（文案/体验）；非平凡缺陷指 critical/major。 |
| FR-VEXAM-34 | P0 | 缺陷必须可指派给 A/B/教师/平台；指派与状态变更留审计。 |
| FR-VEXAM-35 | P0 | 系统必须支持注入缺陷实验：在独立分支/环境引入 10 个已知缺陷，跑场景测捕获率；验完还原并复跑回归。 |
| FR-VEXAM-36 | P1 | 系统应当支持缺陷导出（JSON/CSV）与按场次/模块归档。 |

### 4.5 合规、权限与开关

| ID | 优先级 | 需求 |
|---|---|---|
| FR-VEXAM-37 | P0 | 只能上报 C4 白名单的 7 种客户端事件：`client_app / client_remote / client_vm / client_tamper / client_focus / client_multi_display / client_offline`；每次 ≤20 条；**禁止伪造服务端事件**（`offline / reconnect / blur / paste / multi_tab / no_answer / late_checkin / force_submit` 由服务端产生）。 |
| FR-VEXAM-38 | P0 | 只允许元数据：时间、类型、等级、会话/场次 id、脱敏描述；禁止摄像头、截屏、录屏、生物特征、剪贴板内容、定位。 |
| FR-VEXAM-39 | P0 | 只在测试课程/班级/场次制造事件；禁止真实学生数据；事件不得自动改分/处罚；同意版本 `2026-10-29-v1`，保留期 1 年。 |
| FR-VEXAM-40 | P0 | trace 与 finding 不得含学生姓名/学号/IP/源码全文（测试账号源码可存，但必须是测试程序，不是真实学生提交）。 |
| FR-VEXAM-41 | P0 | `scj.vexam.enabled=false` 或未配置时：管理端不显示入口，接口返回 `disabled`，不产生运行与事件。 |
| FR-VEXAM-42 | P0 | 控制器必须标 `@ScjPortal({Portal.ADMIN})`（缺陷只读可加 `Portal.TEACHER`）；`PortalAnnotationCoverageTest` 必须通过；学生端完全不可见。 |
| FR-VEXAM-43 | P0 | 测试数据必须可清理、可重建；提供幂等清理脚本，清理前打印将删除的条数并需教师确认。 |

---

## 5. 数据需求

### 5.1 表结构（字段级）

> 标准审计字段同总体 SRS §6.2。迁移脚本：`apps/api/sql/scj_schema_v221.sql`（人格 + 场景 + 运行），`v222`（缺陷 + artifact）。

**`scj_vexam_persona`**：`name VARCHAR(64)`、`traits_json JSON`、`ability_level VARCHAR(16)`、`behavior_script VARCHAR(64)`、`enabled CHAR(1)`、`profile_source VARCHAR(16)`（`default/c5`）。索引：`uk_name`、`idx_enabled`。

**`scj_vexam_scenario`**：`name VARCHAR(128)`、`steps_json JSON`、`assertions_json JSON`、`invariant_classes VARCHAR(128)`、`enabled CHAR(1)`、`timeout_seconds INT DEFAULT 180`。索引：`uk_name`、`idx_enabled`。

**`scj_vexam_run`**：`scenario_id BIGINT`、`persona_id BIGINT`、`status VARCHAR(16)`（`pending/running/finished/failed/aborted`）、`started_at DATETIME`、`finished_at DATETIME`、`result_json JSON`（断言通过/失败计数）、`env_json JSON`（后端地址、commit、测试账号、活动/场次 id、Worker 状态、profile_source）、`step_count INT`、`finding_count INT`、`degraded CHAR(1)`、`error_code VARCHAR(64)`。索引：`idx_scenario_time (scenario_id, started_at)`、`idx_status`。

**`scj_vexam_finding`**：`run_id BIGINT`、`scenario_id BIGINT`、`severity VARCHAR(16)`（`critical/major/minor`）、`invariant_class VARCHAR(16)`（`time/state/idempotency/permission/score`）、`title VARCHAR(255)`、`expected VARCHAR(1024)`、`actual VARCHAR(1024)`、`steps_json JSON`（最小复现）、`step_count INT`、`trace_ref VARCHAR(128)`、`status VARCHAR(16)`（`open/confirmed/fixed/wontfix`）、`assignee VARCHAR(32)`（`A/B/teacher/platform`）、`dedup_key VARCHAR(128)`、`occurrence_count INT DEFAULT 1`、`last_run_id BIGINT`、`repro_run_id BIGINT`、`review_note VARCHAR(512)`。索引：`uk_dedup (dedup_key)`、`idx_status_severity (status, severity)`、`idx_assignee`。

**`scj_vexam_artifact`**：`run_id BIGINT`、`kind VARCHAR(16)`（`trace/log/request/response`）、`content MEDIUMTEXT`、`step_no INT`、`created_at DATETIME`。索引：`idx_run_kind (run_id, kind)`。

### 5.2 C8 缺陷 JSON（`vexam_finding.v1`，契约原文）

```json
{
  "schemaVersion": "vexam_finding.v1",
  "findingId": 12,
  "runId": 5,
  "severity": "major",
  "title": "断线重连后服务端剩余时间未扣减",
  "expected": "重连后剩余时间 = 原剩余时间 - 断线时长",
  "actual": "剩余时间未变化",
  "steps": ["login", "start activity", "kill network 30s", "reconnect", "read attempt"],
  "traceRef": "scj_vexam_artifact:88",
  "assignee": "B",
  "status": "open|confirmed|fixed|wontfix"
}
```

规则：

1. `traceRef` 必须可回放；无法回放的 finding 不得置 confirmed。
2. `steps` 是最小复现序列，目标 ≤8 步。
3. `status` 迁移必须合法；`fixed` 只能由复跑通过触发。
4. 消费者遇到未知 `schemaVersion` 必须拒绝。
5. C 在 Gitee 建 Issue 时使用同一份字段（正文模板见协作方案 §7.8）。

### 5.3 状态机

**运行**：`pending → running → finished`；异常 `failed`；超时/人工 `aborted`。

**缺陷**：

```
open ──教师确认──► confirmed ──复跑通过──► fixed
                      └──判定不成立/不修──► wontfix
```

非法迁移（必须拒绝）：`open → fixed`（跳过确认与复跑）、`fixed → open`（应新建 finding 或 reopen 走教师审批）、`wontfix → fixed`。

### 5.4 数据质量规则

1. `step_count` 必须等于 `steps_json` 长度。
2. `dedup_key` = hash(scenario_id + assertion_id + 根因签名)；同 key 合并，`occurrence_count` 递增。
3. `trace_ref` 必须能在 `scj_vexam_artifact` 查到。
4. `env_json` 必须含测试账号与活动 id，便于清理。
5. artifact 内容必须脱敏；不得含真实学生个人信息。
6. 迁移幂等，全新库两次通过。

---

## 6. 接口需求

### 6.1 端点清单（8 个）

| 方法 | 路径 | 权限码 | 端 | 说明 |
|---|---|---|---|---|
| GET/POST | `/scj/vexam/personas` | `scj:vexam:edit`（读 `list`） | ADMIN | 人格管理 |
| GET/POST | `/scj/vexam/scenarios` | `scj:vexam:edit`（读 `list`） | ADMIN | 场景管理 |
| POST | `/scj/vexam/runs` | `scj:vexam:edit` | ADMIN | 发起运行 |
| GET | `/scj/vexam/runs` | `scj:vexam:list` | ADMIN | 运行列表 |
| GET | `/scj/vexam/runs/{id}` | `scj:vexam:list` | ADMIN | 运行详情 + trace |
| GET | `/scj/vexam/findings` | `scj:vexam:list` | ADMIN, TEACHER | 缺陷列表 |
| GET | `/scj/vexam/findings/{id}` | `scj:vexam:list` | ADMIN, TEACHER | C8 详情 |
| POST | `/scj/vexam/findings/{id}/status` | `scj:vexam:edit` | ADMIN, TEACHER（仅指派给自己） | 更新状态 |

> 复跑入口：`POST /scj/vexam/findings/{id}/repro`（P0 必需，作为第 9 个端点登记；若合并到 status 接口则必须在 API 规范写明 `action=repro`）。

### 6.2 请求/响应示例

**发起运行**

```http
POST /scj/vexam/runs
{ "scenarioId": 3, "personaId": 2, "env": {"baseUrl": "http://127.0.0.1:18080", "activityId": 7001, "sessionId": 9001} }
```

```json
{ "code": 200, "data": { "runId": 5, "status": "pending", "timeoutSeconds": 180 } }
```

**更新缺陷状态（复跑触发 fixed）**

```http
POST /scj/vexam/findings/12/status
{ "action": "repro" }
```

```json
{ "code": 200, "data": { "findingId": 12, "status": "fixed", "reproRunId": 9, "assertionPassed": true } }
```

### 6.3 错误码

| 错误码 | 含义 |
|---|---|
| `disabled` | 开关关闭 |
| `forbidden` | 越权（学生访问、教师改不属于自己的缺陷） |
| `not_found` | 对象不存在 |
| `invalid_config` | 人格/场景 schema 校验失败 |
| `invalid_state` | 状态机非法（open→fixed、重复确认） |
| `test_data_required` | 未指定测试课程/班级/场次 |
| `real_data_forbidden` | 检测到指向真实学生/正式活动 |
| `timeout` | 运行超 3 分钟 |
| `worker_offline` | 评测节点离线，提交无法判定 |
| `trace_missing` | traceRef 不可回放 |
| `llm_budget_exceeded` | LLM 超预算，降级规则人格 |
| `parse_failed` | LLM 输出解析/校验失败 |

---

## 7. 页面与交互需求

| 页面 | 路径 | 端 | 关键元素 |
|---|---|---|---|
| 运行列表 + 缺陷看板 | `views/scj/vexam/index.vue` | ADMIN | 运行表格（场景/人格/状态/耗时/缺陷数）、缺陷看板（按严重度/状态/指派人筛选） |
| 人格管理 | `views/scj/vexam/personas.vue` | ADMIN | 表单（能力/速度/错误率/网络/多标签）、预览、启用开关 |
| 场景管理 | `views/scj/vexam/scenarios.vue` | ADMIN | 步骤 JSON + 断言 JSON 编辑器、模板、校验提示 |
| 缺陷详情 | `views/scj/vexam/finding.vue` | ADMIN, TEACHER | 期望/实际、最小复现步骤、trace 回放、复跑按钮、状态流转、指派 |

交互要求：

1. 菜单种子 `scj_menu_vexam.sql`，ID 号段 `2122xxx`；只在管理端出现。
2. 发起运行二次确认，展示「将在测试课程/班级/场次产生数据与事件」。
3. 复跑按钮显示原场景与人格；复跑中禁用重复点击。
4. trace 回放按步骤展开，显示请求/响应码/关键字段/时间戳；默认脱敏。
5. 1366×768 与 1920×1080 正常显示；JSON 编辑器横向滚动。
6. 学生端与教师端（除缺陷只读）无入口。

---

## 8. 非功能需求

| ID | 要求 |
|---|---|
| NFR-VEXAM-01 | 单次运行步骤 ≤200、墙钟 ≤3 分钟；LLM ≤10 次/任务；事件上报 ≤20 条/次 |
| NFR-VEXAM-02 | 运行列表/缺陷列表 P95 < 500ms；运行详情（含 trace）P95 < 1s |
| NFR-VEXAM-03 | 不得影响正式计分评测与真实学生数据；只在测试场次 |
| NFR-VEXAM-04 | 测试数据准备与清理幂等；清理前打印条数并需教师确认 |
| NFR-VEXAM-05 | 断言引擎纯函数、可单测；不依赖网络与 DB |
| NFR-VEXAM-06 | trace/finding 无个人信息；事件只留元数据；同意版本与保留期合规 |
| NFR-VEXAM-07 | 最小复现率 ≥80%（≤8 步）；误报率 ≤10% |
| NFR-VEXAM-08 | 实验可复现：场景/人格/注入缺陷清单/种子/脚本入库 |
| NFR-VEXAM-09 | 开关关闭后四套 E2E 与全量单测全绿 |
| NFR-VEXAM-10 | 不破坏既有基线（252 单测 / 47 类、四套 E2E、端边界覆盖测试） |

---

## 9. 核心流程与算法

### 9.1 运行主流程

```
选择场景 + 人格
  → 校验开关 / 权限 / 测试数据标识
  → 创建 run（pending → running）
  → 幂等准备测试数据（课程/班级/活动/题目/账号/场次）
  → 虚拟考生登录（真实 POST /auth/login）
  → 按场景执行步骤：进入活动 → 开始作答 → 答题/保存 → 断网/重连 → 提交 → 交卷 → 查成绩
  → 每步记录请求/响应码/关键字段/时间戳/trace id → artifact
  → 断言引擎逐条判定（五类不变量）
  → 失败 → 生成 finding（去重合并）
  → 最小化：逐步删除非必要步骤，每次真实复跑确认仍失败
  → 落库 + 看板展示
  → 修复后：复跑同一 finding → 通过则 fixed
```

### 9.2 最小复现算法（delta debugging 简化版）

```
steps = 原始失败步骤序列
assert fails(steps) 为真
n = 2
while len(steps) >= 2:
    把 steps 切成 n 块
    for 每一块 c:
        candidate = steps 去掉 c
        if fails(candidate):        # 真实复跑
            steps = candidate; n = max(n - 1, 2); break
    else:
        n = min(n * 2, len(steps))
        if n == len(steps): break
return steps   # 目标 ≤8 步
```

要求：每次裁剪必须**真实复跑**断言，不得静态推断；复跑次数计入运行预算；最小化过程本身落 trace。

### 9.3 不变量断言示例

| 类别 | 断言 | 判定输入 |
|---|---|---|
| 时间 | 交卷后 `remaining` 不增加 | 交卷前后两次 attempt 读取 |
| 时间 | 重连后 `remaining ≈ before − offline_seconds`（±2s） | 断网前/重连后 attempt |
| 时间 | `deadline_at == min(started_at + duration, activity.end_at)` | start 响应 + 活动详情 |
| 状态机 | 交卷后保存答案返回非 2xx | submit 后 POST /scj/answer |
| 状态机 | `submitted` 不可回到 `in_progress` | 多次 attempt 读取 |
| 幂等 | 同 `client_submit_id` 重复提交只有一条 | 两次 POST /scj/submission + 列表 |
| 幂等 | 重复交卷只有一条成绩 | 两次 submit + GET /scj/grade/my |
| 权限 | 读他人 attempt 返回 403/404 | 换账号 GET attempt |
| 权限 | 非本班学生 start 返回 403 | 换账号 POST start |
| 分数 | 总分 == Σ 题目得分（按策略） | grade/my + submission 列表 |
| 分数 | 重算幂等 | 两次成绩读取/重算 |

### 9.4 失败与降级矩阵

| 情况 | 行为 | 标记 |
|---|---|---|
| LLM 不可用 | 规则人格 + 固定脚本 | `degraded=Y` |
| LLM 解析失败 | 丢弃该批，走规则 | `parse_failed` |
| C5 画像缺失 | 默认能力档位 | `profile_source=default` |
| Worker 离线 | 提交无法判定，运行标 failed 并提示 | `worker_offline` |
| 运行超时 | abort，保留已有 trace | `timeout` |
| 指向真实数据 | 拒绝运行 | `real_data_forbidden` |
| trace 不可回放 | finding 不得 confirmed | `trace_missing` |
| 注入缺陷验完 | 必须还原并复跑回归 | 实验记录还原 commit |

---

## 10. 验收场景与测试决策

### 10.1 验收场景

| ID | 场景 | 通过标准 |
|---|---|---|
| AC-VEXAM-01 | 正常完考场景 | 登录→开始→答题→提交→交卷→成绩全通；trace 完整 |
| AC-VEXAM-02 | 断线重连场景 | 时间断言生效；注入「剩余时间未扣」缺陷时被捕获 |
| AC-VEXAM-03 | 重复交卷场景 | 幂等断言生效；注入「去掉幂等」缺陷时被捕获 |
| AC-VEXAM-04 | 非本班越权场景 | 权限断言生效；start 返回 403 |
| AC-VEXAM-05 | 交卷后保存答案 | 状态机断言生效；返回非 2xx |
| AC-VEXAM-06 | 4 种人格跑同一场景 | 行为可区分（步数/错误率/断网次数不同） |
| AC-VEXAM-07 | 8 个场景全跑 | 协议覆盖率 ≥80%（按冻结清单计算） |
| AC-VEXAM-08 | 生成 finding | C8 schema 校验通过；traceRef 可回放；≤8 步 |
| AC-VEXAM-09 | 缺陷去重 | 同根因合并，occurrence_count 递增 |
| AC-VEXAM-10 | 复跑置 fixed | 复跑通过才 fixed；不通过保持 confirmed |
| AC-VEXAM-11 | 注入 10 个已知缺陷 | 捕获 ≥8 个；验完还原并回归全绿 |
| AC-VEXAM-12 | 学生访问 `/scj/vexam/**` | 403，无入口 |
| AC-VEXAM-13 | 关闭 `scj.vexam.enabled` | 入口消失、接口 disabled、四套 E2E 与全量单测全绿 |
| AC-VEXAM-14 | 测试数据清理 | 幂等；清理前打印条数；清理后真实数据不受影响 |
| AC-VEXAM-15 | 事件上报合规 | 只用 7 种客户端类型；≤20 条/次；无服务端伪造 |

### 10.2 测试清单（最小集）

| 测试类 | 覆盖 |
|---|---|
| `VexamInvariantTimeTest` | 剩余时间不增、重连扣减±2s、deadline 公式、到点拒交 |
| `VexamInvariantStateTest` | 状态迁移合法/非法、交卷后保存拒绝 |
| `VexamInvariantIdempotencyTest` | 重复提交/交卷/回调 |
| `VexamInvariantPermissionTest` | 他人 attempt、非本班 start、端边界 |
| `VexamInvariantScoreTest` | 总分求和、重算幂等、SE 不计入 |
| `VexamMinimizerTest` | 裁剪后仍失败才保留、≤8 步、空序列边界 |
| `VexamDedupTest` | 同根因合并、不同根因不合并 |
| `VexamFindingStateMachineTest` | open→confirmed→fixed/wontfix、非法迁移 |
| `VexamPersonaSchemaTest` | traits 校验、4 种人格可区分 |
| `VexamScenarioSchemaTest` | steps/assertions 校验、模板 |
| `VexamEventWhitelistTest` | 7 种类型通过、服务端类型拒绝、>20 条拒绝 |
| `VexamControllerTest` | 9 个接口各 ≥2 条（正常 + 越权/非法） |
| `VexamMigrationTest` | 全新库执行两次 |

### 10.3 变异自检

| 变异 | 期望变红 |
|---|---|
| 把重连时间断言的 ±2s 改成 ±9999s | `VexamInvariantTimeTest` |
| 去掉交卷后保存的拒绝断言 | `VexamInvariantStateTest` |
| 幂等断言改成「≤2 条也算通过」 | `VexamInvariantIdempotencyTest` |
| 允许 open→fixed | `VexamFindingStateMachineTest` |
| 最小化改成静态裁剪不复跑 | `VexamMinimizerTest` |
| 事件白名单去掉类型检查 | `VexamEventWhitelistTest` |
| 去掉 `@ScjPortal` | `PortalAnnotationCoverageTest` |

### 10.4 E2E 与场景套件

- 新增 `.local/vexam_e2e.py`：管理端接口 + 一次真实运行 + finding 生成 + 复跑，打印 `SUMMARY: x/y PASS`。
- 场景套件 `tools/virtual-examinee/scenarios/`：8 个场景 JSON + 运行脚本，可一条命令全跑。
- 既有四套 E2E 必须继续全绿。

---

## 11. 量化指标与实验设计

| 指标 | 定义 | 目标 |
|---|---|---|
| 协议覆盖率 | 被场景覆盖的关键端点/状态迁移 / 冻结清单总数 | ≥ 80% |
| 缺陷检出数 | 有效 finding 数 | ≥ 10（其中 ≥3 个非平凡） |
| 最小复现率 | 带 ≤8 步复现的 finding / 总 finding | ≥ 80% |
| 回归捕获率 | 注入的已知缺陷被场景捕获 / 注入总数 | ≥ 80% |
| 误报率 | 教师判定不成立的 finding / 总 finding | ≤ 10% |
| 单场耗时 | 一次完整考试场景墙钟 | ≤ 3 分钟 |

实验设计：

- **场景与人格**：≥8 场景、4 人格；清单入库。
- **注入缺陷**：10 个已知缺陷（如改错剩余时间、去掉幂等键、放开交卷后保存、去掉归属校验、总分求和错、deadline 公式错、重复回调加分、非本班可 start、交卷可逆、SE 计入最高分）。每个缺陷记录：注入 commit、预期断言、实际捕获情况、还原 commit。
- **误报分析**：逐条 finding 由教师判定成立/不成立，记录原因分类（断言过严、环境噪声、真实缺陷）。
- **最小化改进**：对比裁剪前后步数分布，给出 ≤8 步比例。
- **可复现**：`tools/virtual-examinee/experiment.py` 入库，固定种子与环境记录。
- **诚实报告**：注入缺陷是人为引入，必须写明「捕获率针对注入缺陷，不代表真实缺陷检出率」；不得把注入实验结果写成系统真实缺陷数。

---

## 12. 明确不做

- 不做摄像头/截屏/录屏/生物识别/剪贴板/定位。
- 不做并发压测（已有 `load_test.py`）。
- 不自动改分、不自动处罚、不替代人工监考。
- 不采集真实学生数据、不在正式活动运行。
- 不伪造服务端事件类型。
- 不直接塞判题队列、不绕过权限校验。
- 不改 `apps/exam-client`（除非 Issue 获批）。
- 不做学生端任何入口。

---

## 13. 里程碑与交付物（16 周）

| 周 | 交付 | 验收 | 依赖 |
|---|---|---|---|
| W1 | 环境跑通；读 C1/C4/C5 与考试协议；手动跑完一场考试 | 协议清单初稿 | 基线仓库 |
| W2 | 迁移 + 人格/场景表 + 骨架接口；冻结协议清单 | 全新库两次成功 | 号段登记 |
| W3 | 运行器最小闭环（登录→开始→交卷） | 真实接口跑通，trace 落库 | 测试账号/活动 |
| W4 | 断言引擎 + 首个场景 | ≥3 条不变量 | — |
| W5 | 断线/重连/超时场景 | 复现一个时间类缺陷（可注入） | — |
| W6 | 缺陷落库 + 最小化 | 复现步骤 ≤8 步 | — |
| W7 | 缺陷看板 + 状态流转 | 教师可确认/关闭 | — |
| W8 | 人格系统（4 种）+ 场景库（8 个） | 不同人格行为可区分 | — |
| W9 | 与 B 联调 C5 人格 | 按画像生成能力档位 | B 的画像接口 |
| W10 | 与 A 联调：质检页面场景 | 提 3 条 A 的缺陷并关闭 | A 的页面 |
| W11 | 与 B 联调：学习页面场景 | 提 3 条 B 的缺陷并关闭 | B 的页面 |
| W12 | 注入 10 个已知缺陷，测捕获率 | 捕获率初稿 | 独立分支 |
| W13 | 误报分析 + 最小化改进 | 精确率与复现率 | — |
| W14 | 论文实验章 | 数据可复现 | — |
| W15 | 论文全文 + 演示 | 教师审阅 | — |
| W16 | 答辩 + 修复 | 全量回归绿 | — |

交付物：迁移脚本、`scj/vexam/**`、四个页面、`tools/virtual-examinee/**`（运行器/断言/最小化/场景库/实验脚本）、`Vexam*Test`、`.local/vexam_e2e.py`、C8 契约文档、协议清单、注入缺陷清单、API/数据库/进度文档更新、论文与答辩材料。

---

## 14. 已定决策与开放问题

### 14.1 已定决策

| 编号 | 决策 | 理由 |
|---|---|---|
| DEC-VEXAM-01 | 走真实 HTTP 协议，不塞队列 | 才能测到权限、状态机、计时 |
| DEC-VEXAM-02 | 五类不变量显式建模 | 可单测、可复算、可证伪 |
| DEC-VEXAM-03 | 最小化必须真实复跑 | 静态裁剪会产生不可复现的假报告 |
| DEC-VEXAM-04 | fixed 只能由复跑通过触发 | 防止「口头修复」 |
| DEC-VEXAM-05 | 只用 7 种客户端事件 | C4 契约与合规 |
| DEC-VEXAM-06 | 只在测试课程/班级/场次 | 不污染真实数据 |
| DEC-VEXAM-07 | 不做压测 | 与既有工具分工，避免重复 |
| DEC-VEXAM-08 | 注入缺陷实验必须还原并回归 | 不留人为错误在主干 |
| DEC-VEXAM-09 | 捕获率只针对注入缺陷表述 | 诚实报告，不夸大 |

### 14.2 开放问题

| 编号 | 问题 | 建议 | 期限 |
|---|---|---|---|
| Q-VEXAM-01 | 协议清单分母如何冻结？ | W2 与教师确认 §2.2 表 + 状态迁移清单，入库 JSON | W2 |
| Q-VEXAM-02 | 测试账号与场次由谁准备？ | 复用 `.local/setup_accounts.py` / `seed_scj.py`，C 写幂等准备脚本 | W3 |
| Q-VEXAM-03 | 是否允许改 exam-client？ | 默认只读；需要改先提 Issue（Q-EXT-05） | W5 |
| Q-VEXAM-04 | 注入缺陷在哪做？ | 独立分支 + 独立测试库；严禁在 master 注入 | W12 |
| Q-VEXAM-05 | C 读 B 画像的授权？ | 测试课程教师角色或管理员只读通道（Q-LEARN-06） | W9 |
| Q-VEXAM-06 | 断网模拟用暂停心跳还是真断网？ | P0 暂停心跳 + 等待；真断网 P1（需要网络命名空间，成本高） | W5 |
| Q-VEXAM-07 | 复跑是独立端点还是 status 的 action？ | 建议独立 `POST …/repro`，API 规范登记 | W7 |

---

## 15. 需求追踪矩阵

| 需求 | 用户故事 | 表 | 接口 | 验收 | 契约 | 上位需求 |
|---|---|---|---|---|---|---|
| FR-VEXAM-01/02 | US-VEXAM-01 | `scj_vexam_persona` | `/personas` | AC-VEXAM-06 | C6 | FR-EXT-04 |
| FR-VEXAM-03/04 | US-VEXAM-02 | `scj_vexam_scenario` | `/scenarios` | AC-VEXAM-07 | C6 | FR-EXT-04 |
| FR-VEXAM-08/09/10 | US-VEXAM-03/04 | `scj_vexam_run`、`artifact` | `/runs` | AC-VEXAM-01 | 考试协议 | FR-EXT-30 |
| FR-VEXAM-17/18 | US-VEXAM-05 | `scj_vexam_finding` | 断言引擎 | AC-VEXAM-02 | — | FR-EXT-21 |
| FR-VEXAM-19/20/21/22 | US-VEXAM-05 | 同上 | 断言引擎 | AC-VEXAM-03/04/05 | — | FR-EXT-21 |
| FR-VEXAM-26/27/28 | US-VEXAM-06/07 | `scj_vexam_finding` | `/findings` | AC-VEXAM-08/09 | C8 | FR-EXT-21 |
| FR-VEXAM-29/30 | US-VEXAM-06 | 同上 | GET `/findings/{id}` | AC-VEXAM-08 | C8 | FR-EXT-28 |
| FR-VEXAM-31/32 | US-VEXAM-08/09 | 同上 | POST `…/status`、`…/repro` | AC-VEXAM-10 | C8 | FR-EXT-33 |
| FR-VEXAM-35 | US-VEXAM-10 | 实验记录 | 场景套件 | AC-VEXAM-11 | — | FR-EXT-22 |
| FR-VEXAM-37/38/39 | US-VEXAM-14 | `scj_exam_incident` | C4 `/report` | AC-VEXAM-15 | C4 | FR-EXT-30/31/32 |
| FR-VEXAM-07 | US-VEXAM-11 | `scj_vexam_persona` | C5 | AC-VEXAM-06 | C5 | FR-EXT-28 |
| FR-VEXAM-41/42 | — | `sys_config` | 全部 | AC-VEXAM-12/13 | C6 | FR-EXT-01/02 |
| FR-VEXAM-43 | US-VEXAM-12 | `env_json` | 清理脚本 | AC-VEXAM-14 | — | FR-EXT-35 |
---

## 16. v2.0 增强修订（AI / AI Agent 视角）

> 本章为 v2.0 增补（2026-12-16），**不改变第 1–15 章既有 P0 条款与项目目标**。以下【增强】项均标 P1/P2，须经 Gitee `[决策]/[契约]` Issue 审批后立项。依据：EXT-05 / EXT-06 / EXT-07。

### 16.1 修订说明

在不改变「人格化虚拟考生 + 真实协议 + 五类不变量断言 + 最小复现回归」核心目标的前提下，增强**测试工程深度**（断言库、覆盖矩阵、根因聚类、轨迹回放），并补充**混沌注入与夜间回归**等持续质量能力（P1/P2）。

### 16.2 新增功能需求【增强】（续号，P1/P2）

| ID | 优先级 | 需求 | 依据 |
|---|---|---|---|
| FR-VEXAM-44 | P1 | 提供不变量断言库（按五类分组、声明式、纯函数、可复用），不执行任意代码 | EXT-05 VX-E2 |
| FR-VEXAM-45 | P1 | 提供「场景 × 不变量」覆盖矩阵 | EXT-05 VX-E2 |
| FR-VEXAM-46 | P1 | 缺陷按根因签名聚类，并支持簇聚合与趋势 | EXT-05 VX-E3 |
| FR-VEXAM-47 | P1 | 轨迹分步回放（脱敏、字段白名单、不可回放报 `trace_missing`） | EXT-05 VX-E6 |
| FR-VEXAM-48 | P2 | 网络抖动/延迟/断线混沌注入参数化；夜间定时回归（复用框架调度） | EXT-05 VX-E5/E7 |

### 16.3 数据与接口增量【增强】

- 数据：新表 `scj_vexam_assertion_lib`；`scj_vexam_finding` 增 `root_cause_signature`、`cluster_id`（EXT-07 §4.1）；`root_cause_signature` 参与 `dedup_key`。
- 接口：`GET /scj/vexam/runs/{id}/trace`、`GET /scj/vexam/coverage/matrix`、`GET /scj/vexam/findings/clusters`（EXT-07 §4.2）。
- 安全：回放只含元数据/关键字段，不含源码全文/姓名/学号/IP；仍只用 7 类客户端事件。

### 16.4 非功能与指标补充【增强】

- 断言纯函数、可单测；根因聚类确定性（非 LLM）；覆盖度、簇聚合可复算；轨迹可回放率 100%。

### 16.5 与 SDD 的对应

详见《03-课题三-LLM虚拟考生测试平台-软件设计说明书》第 5/6/7/8/9 章。

### 16.6 变更记录

| 版本 | 日期 | 作者 | 变更摘要 | 关联 EXT |
|---|---|---|---|---|
| v1.0 | 2026-11-11 | C | 初版基线 | — |
| v2.0 | 2026-12-16 | C（评审：教师） | 增补 §16：断言库/覆盖矩阵/根因聚类/回放 + 混沌与夜间回归；不改 P0 | EXT-05/06/07 |