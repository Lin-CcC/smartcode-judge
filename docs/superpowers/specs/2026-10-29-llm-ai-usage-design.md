# LLM 使用能力设计（学生答疑 + 教师出题/评阅 + 模型目录与用量）

> 项目：智程云评（SmartCode Judge）
> 日期：2026-10-29　状态：已与需求方逐节确认，待评审定稿后进入实现计划
> 需求原文：（1）学生练习时可随时通过 AI 进行知识性询问，使用 LLM 需选择相关大模型并提供自己的 API-KEY；（2）教师出题与主观题评阅可用大模型，来源二选一——支付大模型使用费（调用系统给定的大模型）或自选模型并提供自己的 API-KEY。
> 本文只描述**要做成什么**；实现顺序见 §11，验证方式见 §12。

## 0. 已确认的决策

| 编号 | 决策 | 选定 |
|---|---|---|
| D-1 | "支付使用费"的含义 | 只做**配额与台账**：学校统一采购，系统按 `token × 目录单价` 折算金额并做额度拦截，不接支付通道 |
| D-2 | 学生 BYOK 与"数据不出校"共存 | 首次使用弹**告知 + 同意**并落库；教师可按课程关闭；考试期间**服务端硬禁** |
| D-3 | 模型目录归属 | **管理员后台维护**（端点、单价、是否允许学生用、开关），预置 OpenAI 兼容的国内主流端点 |
| D-4 | 学生答疑上下文 | 题面 + 学生当前代码 + 公开样例；system prompt 明令"讲思路，不给可直接提交的答案" |
| D-5 | 教师出题产出边界 | 只生成**草稿**，教师补测试用例/参考答案后手动发布（沿用现有 `publish` 校验） |
| D-6 | 本轮范围 | 一份 spec 覆盖，按 M1 基座+评阅双模式 → M2 学生答疑 → M3 教师出题 顺序实现 |
| D-7 | 平台模型对学生可用 | 可用，但因此 M1 必须同时交付按人/按月额度拦截与课程级开关 |
| D-8 | 考试期间 | 无论平台模型还是 BYOK，`scene=chat` 一律禁用 |
| D-9 | KEY 展示 | 只回显末 4 位；明文不进日志、不进 prompt、不进文档与截图 |
| D-10 | 实现路线 | **统一 LLM 网关**（路线 1），评阅/答疑/出题都只是不同 `scene` |
| D-11 | 自定义大模型 | 管理员端一等公民：`protocol` + `network_zone`（校内/公网分区）+ **上线前必须通过连通测试**；本地模型允许无 KEY、单价可为 0 |
| D-12 | 角色与端边界 | 以 [三端设计](2026-10-29-three-portal-roles-registration-design.md) 为准；本文件 §5.9 只列 LLM 相关权限点归属 |

## 1. 目标与非目标

**目标**

1. 学生练习时可在作答工作台内就当前题目向 AI 提问，AI 能看到题面、学生当前代码与公开样例。
2. 教师可在题库页用 AI 生成题目草稿，并在主观题评阅台让 AI 出建议分。
3. 模型来源二选一：平台模型（学校付费、走配额）或用户自带 API-KEY（自选目录内模型）。
4. 每一次 LLM 调用都可追溯到"谁、哪个场景、哪个模型、多少 token、折多少钱、成功还是失败"；用量台账本身**不保存 prompt 与回答正文**（正文只存在于答疑消息表与评阅建议结果表），KEY 任何情况下不保存明文。
5. 政策红线可验证：未同意不外发、考试不外发、课程未开不外发、超额度不外发。

**非目标（本轮明确不做）**

- 真实资金：充值、订单、支付回调、发票、对账、退款。
- 用户自填端点 URL（会打开 SSRF 面，见 §8 L-03）。
- 多模态（图片题目、截图提问）、语音。
- AI 直接给学生判分或直接影响成绩：评阅仍只出建议，终分必须人工 `decide`（沿用已验证的红线）。
- 教师出题的自动组卷（生成后仍需人工挑题入活动）。
- 流式输出（SSE）：M2 先同步返回，SSE 作为已标注的可选增强，见 §15。

## 2. 术语与口径

| 术语 | 口径 |
|---|---|
| 场景 `scene` | `review`（评阅建议）/ `chat`（学生答疑）/ `generate`（教师出题） |
| 来源 `source` | `platform`（平台模型，占配额、计金额）/ `byok`（用户自带 KEY，不占配额，金额只作参考折算） |
| 模型目录 | `scj_llm_model` 的一行，是**端点、模型名、单价的唯一来源** |
| 凭证 | 某用户对某模型的一条 API-KEY（`scj_llm_credential`） |
| 同意 | 用户对"某场景将把内容发往第三方"的确认记录，带政策版本 |
| 金额 | 一律以「分」为单位的整数（`BIGINT`），公式见 §6.3，禁止浮点 |
| 期 | 配额统计的自然月（服务器时区，`yyyy-MM`） |

## 3. 架构

```
前端（教师端/学生端）
   │  source + modelId + credentialId + scene 上下文
   ▼
LlmController 族 ──► LlmGateway ──► ①ConsentGate ②ExamGuard ③CourseSwitch
   （评审/答疑/出题各自入口）   │      ④QuotaGuard ⑤RateGuard(UserRateGuard)
                              ▼
                        ModelCatalog（端点/单价） + CredentialStore（解密 KEY）
                              ▼
                        OpenAiCompatibleClient（唯一出口 HTTP）
                              ▼
                        UsageLedger（scj_llm_usage，成功与失败都记）
```

**组件职责**（每个都能独立说明白）

| 组件 | 做什么 | 依赖 |
|---|---|---|
| `LlmGateway` | 唯一调用出口：解析来源→过闸门→调用→记账。任何新功能不得绕过它直连 HTTP | 下列全部 |
| `ModelCatalog` | 目录 CRUD 与查询，提供 `resolve(modelId)`；对外响应永远不含 KEY | `scj_llm_model` |
| `CredentialStore` | 保存/校验/删除用户 KEY，`test(credentialId)` 发一次极小请求判 `valid/invalid` | `scj_llm_credential`、加密工具 |
| `ConsentGate` | 按 `(user, scene, policyVersion)` 判是否已同意；未同意抛 `consent_required` | `scj_llm_consent` |
| `ExamGuard` | `scene=chat` 且该生存在进行中的考试作答 → 拒 | `scj_attempt`、`scj_activity` |
| `CourseSwitch` | 课程级 `ai_chat_enabled`（默认 `N`） | `scj_course` 新增列 |
| `QuotaGuard` | 本月 `platform` 折算金额是否超额度（全局额度 + 按人覆盖） | `scj_llm_usage`、`scj_llm_quota` |
| `OpenAiCompatibleClient` | 唯一的 HTTP 出口：超时、重试（只重试 429/5xx 一次）、错误归一化 | JDK HttpClient |
| `UsageLedger` | 写台账；提供按人/按场景/按模型/按月聚合 | `scj_llm_usage` |
| `LlmReviewer`（改造） | 变成网关之上的薄层：拼评阅 prompt、解析结构化建议分 | `LlmGateway` |
| `ChatService` | 答疑会话与消息、上下文拼装（题面+代码+样例）、历史裁剪 | `LlmGateway` |
| `ProblemDraftService` | 出题请求→草稿 JSON→教师采纳后建 `draft` 题 | `LlmGateway`、`ProblemService` |

**与现有代码的关系**

- `LlmProperties`（`scj.llm.*`）降级为**默认值与总开关**：`enabled`（总闸）、`timeoutMs`、`maxBatch`、`monthlyLimitFen`、`consentVersion`、`allowInsecureHosts`。`provider/baseUrl/apiKey/model/allowRemote` 四个字段作废，改由目录与凭证决定。
- `OpenAiCompatibleReviewer.endpointAllowed()`（当前只放行内网）逻辑迁入 `ModelCatalog` 的端点校验，规则改为 §8 L-03。
- `scj_llm_review` 表与"LLM 只出建议、人工终审才写分"的链路**保持不变**，只是调用改走网关并多记 `source/model_id/usage_id`。
- 新增包：`org.dromara.scj.llm.{gateway,catalog,credential,usage,chat,generate}`，评阅留在 `llm.service`。

## 4. 调用链（时序）

1. 前端提交：`{scene, source, modelId, credentialId?, 业务参数}`。
2. 网关按 `scene` 依次过闸：`ConsentGate` →（仅 `chat`）`ExamGuard` →（仅 `chat`）`CourseSwitch` → `RateGuard` →（仅 `source=platform`）`QuotaGuard`。
3. `ModelCatalog.resolve(modelId)` 取端点/模型名/单价；`source=byok` 时 `CredentialStore` 校验该凭证属于当前用户并解密 KEY。
4. 组装请求（业务 prompt 见 §7 各场景），调用 `OpenAiCompatibleClient`。
5. 无论成功失败写 `scj_llm_usage`（含 `prompt_tokens/completion_tokens/cost_fen/latency_ms/status/error_code`）。
6. 返回业务结果；`chat` 同时把问答写进 `scj_llm_chat_message`。

**失败即不可用**：任何一道闸门或调用失败都返回明确错误码，前端不得静默降级成"看起来能用"。

## 5. 数据模型

迁移脚本：`apps/api/sql/scj_schema_v5.sql`（幂等，沿用 v4 的 `scj_add_column` 存储过程写法，参数声明 `CHARACTER SET utf8mb4`）。所有表带 `create_dept/create_by/create_time/update_by/update_time/del_flag`（与既有 scj 表一致，下表省略）。

### 5.1 `scj_llm_model` 模型目录

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | 雪花 |
| `code` | VARCHAR(64) UNIQUE | 稳定标识，如 `qwen-plus`、`deepseek-chat`、`campus-vllm` |
| `display_name` | VARCHAR(128) | 给用户看 |
| `base_url` | VARCHAR(255) | OpenAI 兼容根，含 `/v1`，不含 `/chat/completions` |
| `protocol` | VARCHAR(32) | 当前只实现 `openai`；字段留扩展位，不假造多协议支持 |
| `network_zone` | VARCHAR(16) | `internet`（强制 https）/ `campus`（允许 http，主机须在白名单内），见 §8 L-03 |
| `probe_status` | VARCHAR(16) | `unprobed/passed/failed`，**未 `passed` 不能置 `enabled='Y'`** |
| `probe_at` / `probe_latency_ms` / `probe_error` | DATETIME/INT/VARCHAR(255) | 最近一次连通测试留痕（错误信息须过滤 KEY） |
| `default_for_scenes` | VARCHAR(64) | 逗号分隔的场景默认标记：`review,chat,generate`；用户未选模型时按此命中 |
| `model_name` | VARCHAR(128) | 请求体 `model` |
| `platform_key` | VARCHAR(512) | 平台侧 KEY，`@EncryptField(AES)` 密文；**可为空**（本地模型常无鉴权） |
| `price_in` | BIGINT | 每 1000 输入 token 的**分**，≥0 |
| `price_out` | BIGINT | 每 1000 输出 token 的**分**，≥0 |
| `supports_byok` | CHAR(1) | `Y/N`，是否允许用户自带 KEY |
| `allow_student` | CHAR(1) | `Y/N`，是否出现在学生可选列表 |
| `max_output_tokens` | INT | 该模型单次输出上限 |
| `enabled` | CHAR(1) | `Y/N` |
| `remark` | VARCHAR(255) | 供应商、备案/合规提示 |

索引：`uk(code)`、`idx(enabled, allow_student)`。

### 5.2 `scj_llm_credential` 用户自带 KEY

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | |
| `user_id` | BIGINT | 归属用户 |
| `model_id` | BIGINT | 只能绑目录里的模型（不允许自填端点） |
| `label` | VARCHAR(64) | 用户自取别名 |
| `api_key_enc` | VARCHAR(512) | `@EncryptField(AES)` 密文 |
| `key_tail` | VARCHAR(8) | 末 4 位明文，仅用于回显 |
| `status` | VARCHAR(16) | `unverified/valid/invalid` |
| `last_check_at` | DATETIME | 最近一次连通测试时间 |
| `last_error` | VARCHAR(255) | 最近失败原因（已过滤 KEY） |

索引：`uk(user_id, model_id)`。**删除即物理删**（不做逻辑删），避免失效 KEY 长期滞留。

### 5.3 `scj_llm_usage` 用量台账

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | |
| `user_id` | BIGINT | 发起人（学生或教师） |
| `scene` | VARCHAR(16) | `review/chat/generate` |
| `source` | VARCHAR(16) | `platform/byok` |
| `model_id` | BIGINT | 指向目录 |
| `model_code` | VARCHAR(64) | 快照（目录改名后历史不失真） |
| `prompt_tokens` / `completion_tokens` | INT | 取端点返回；缺失时按字符数/4 估算并在 `token_estimated` 标 `Y` |
| `cost_fen` | BIGINT | 见 §6.3 |
| `latency_ms` | INT | |
| `status` | VARCHAR(16) | `ok/error/blocked`（被闸门拦下也记，`error_code` 说明拦由） |
| `error_code` | VARCHAR(32) | 见 §9 |
| `ref_activity_id` / `ref_problem_id` / `ref_chat_id` | BIGINT | 业务回溯指针，可空 |

索引：`idx(user_id, create_time)`、`idx(scene, create_time)`、`idx(create_time)`。
**不存 prompt 正文与回答正文**（正文只存在于答疑消息表与评阅结果表，见 §8 L-06）。

### 5.4 `scj_llm_quota` 配额覆盖

`id, scope('user'), scope_id, period('yyyy-MM'|'*'表示长期), limit_fen`，`uk(scope, scope_id, period)`。只存**覆盖行**；默认额度取配置 `scj.llm.quota.monthly-limit-fen`（默认 `0` = 不限，供开发环境）。

### 5.5 `scj_llm_consent` 同意记录（只追加）

`id, user_id, scene, policy_version, ip, ua`，`uk(user_id, scene, policy_version)`。政策版本变更即视为未同意，需重新确认。

### 5.6 `scj_llm_chat_session` / `scj_llm_chat_message`

- session：`id, user_id, activity_id, problem_id, title, status('open/closed')`，`idx(user_id, activity_id)`。
- message：`id, session_id, role('user/assistant'), content(MEDIUMTEXT), tokens, usage_id`。同一 session 内按 `id` 升序即时间序。**调用失败只写 `scj_llm_usage`，不落 message 行**（避免历史里出现半截问答与"看起来回答过"的错觉）。

### 5.7 `scj_llm_generation` 出题草稿

`id, teacher_id, course_id, request_json, draft_json, status('draft/adopted/discarded'), problem_id(采纳后回填), usage_id`。`draft_json` 结构见 §7.3。

### 5.8 既有表变更

- `scj_course` 新增 `ai_chat_enabled CHAR(1) DEFAULT 'N'`（默认关）。
- `scj_llm_review` 新增 `source VARCHAR(16)`、`model_id BIGINT`、`usage_id BIGINT`。
- `scj_answer` 不动。

### 5.9 菜单与权限点

权限点与角色归属以 [三端设计 §3](2026-10-29-three-portal-roles-registration-design.md) 为唯一权威，本节只列 LLM 相关部分：

- `scj:llm:manage`（目录、平台 KEY、额度、全局报表）→ **仅 `superadmin` 与 `scj_org_admin`**。教师角色**不得**持有，避免任课教师自行改端点与单价。
- `scj:llm:use`（评阅与出题调用）→ `scj_teacher`。
- `scj:llm:chat`（答疑）→ `scj_student`。
- 页面菜单：「模型与额度」「额度与用量报表」挂平台管理端；「我的 AI 用量与 KEY」同时挂教学管理端与学习中心。
- 迁移脚本归属：LLM 表结构在 `scj_schema_v5.sql`；LLM 相关菜单与角色分配并入三端设计的 `scj_menu_v6.sql`，不在两处重复插菜单行。

模型可选性两个开关的组合语义：

- 学生能选该模型 = `enabled='Y' AND allow_student='Y'`；教师能选 = `enabled='Y'`。
- 某模型可走 BYOK = `supports_byok='Y'`；否则该模型只能 `source=platform`，前端不显示"我的 KEY"选项。
- 目录被下架（`enabled='N'`）后，历史台账靠 `model_code` 快照仍可读。

预置目录：以 `code`（`qwen-plus`、`deepseek-chat`、`glm-4-flash`、`kimi-k2`、`campus-vllm`）与显示名建条目，**`base_url` 一律留空并要求管理员按各供应商当前官方文档填入后才启用**（`enabled` 初始 `N`）。理由：端点地址随供应商变更，设计文档里写死具体 URL 会过期且可能误导实现与验收。本地 mock 与校内推理服务除外：`mock-local` 预置 `http://127.0.0.1:18123/v1`、`enabled='Y'`，仅用于测试。

## 6. 关键算法

### 6.1 端点解析与调用
`base_url` 与 `/chat/completions` 拼接前统一去尾斜杠；请求头 `Authorization: Bearer <key>`；`Content-Type: application/json`；超时 `scj.llm.timeout-ms`（默认 30000）。仅对 `429/5xx/网络异常` 重试一次，重试仍失败即 `error`。

### 6.2 token 缺失兜底
端点未返回 `usage` 时按 `ceil(字符数 / 4)` 估算并置 `token_estimated='Y'`。台账允许估算值，但报表须标注估算占比。

### 6.3 金额
```
cost_fen = ceil(prompt_tokens × price_in / 1000) + ceil(completion_tokens × price_out / 1000)
```
`price_*` 是"每 1000 token 的分"，全整数运算（`long` + `RoundingMode.CEILING` 语义）。`source=byok` 时同样折算，仅作参考成本，不计入配额。

### 6.4 配额判定
```
本月已用 = Σ cost_fen (source='platform' AND status<>'blocked' AND create_time ∈ 本自然月 [AND user_id=当前用户])
拦截条件 = 已用 + 本次预估 ≥ 有效额度
```
有效额度 = 该用户当期覆盖值，否则全局配置值。`0` 视为不限。本次预估按"输入字符/4 + `max_output_tokens`"保守估。

## 7. 接口契约

统一 RuoYi 信封 `R{code,msg,data}`；列表用 `TableDataInfo`。权限沿用既有 `scj:*` 权限点，新增 `scj:llm:manage`（管理员：目录/额度/全局报表）。

### 7.1 目录与凭证

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/scj/llm/model/list` | 登录 | 可选模型；教师见全部 `enabled`，学生只见 `allow_student='Y'`。**响应无 KEY** |
| POST/PUT/DELETE | `/scj/llm/model` | `scj:llm:manage` | 目录 CRUD；写入时校验端点（L-03）与单价≥0；`base_url`/`network_zone` 变更后 `probe_status` 自动回落 `unprobed` |
| POST | `/scj/llm/model/{id}/probe` | `scj:llm:manage` | 连通测试：发一次极小请求，回写 `probe_status/probe_latency_ms/probe_error`，返回可达性、实测延迟、是否要求鉴权 |
| POST | `/scj/llm/model/{id}/enable` | `scj:llm:manage` | 启用。**`probe_status<>'passed'` 时拒绝**（`msg=请先通过连通测试`），避免填错地址就放给全校用 |
| POST | `/scj/llm/model/{id}/key` | `scj:llm:manage` | 单独设置/更换平台 KEY（不与其它字段同请求，避免误回显） |
| GET | `/scj/llm/credential` | 登录 | 本人凭证列表，只回 `keyTail` + `status` |
| POST | `/scj/llm/credential` | 登录 | `{modelId, apiKey, label}`；模型须 `supports_byok='Y'`；入库前做一次连通测试 |
| DELETE | `/scj/llm/credential/{id}` | 登录 | 物理删，且只能删自己的 |
| POST | `/scj/llm/credential/{id}/test` | 登录 | 重测，更新 `status/last_check_at/last_error` |

### 7.2 同意与额度

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/llm/policy` | 返回当前政策文本版本、该用户该场景是否已同意 |
| POST | `/scj/llm/consent` | `{scene}` 记录同意（服务端取 IP/UA/版本） |
| GET | `/scj/llm/quota/mine` | 本人本月已用金额、token、额度、剩余 |
| GET | `/scj/llm/usage/summary` | `scj:llm:manage`；按月/场景/模型/人聚合 |

### 7.3 评阅（改造）与出题

- `POST /scj/llm/review`、`/scj/llm/review/batch`：请求体增加 `source`、`modelId`、`credentialId?`。其余语义不变（只出建议）。
- `POST /scj/llm/generate`：`{courseId, type, knowledgePoints[], difficulty, count, requirement}` → 返回 `generations[]`（每题含 `title/statementMd/inputSpec/outputSpec/options/answerJson/rubricJson/cases[]/confidence/warnings[]`），同时落 `scj_llm_generation(status='draft')`。
- `POST /scj/llm/generate/{id}/adopt`：教师确认（可先在前端编辑）后调用，转成 `scj_problem` 的 `draft` 题并回填 `problem_id`；**不自动发布**，发布仍走 `POST /scj/problem/{id}/publish` 的既有用例校验。
- `POST /scj/llm/generate/{id}/discard`。

### 7.4 学生答疑

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/llm/chat/sessions?activityId=&problemId=` | 历史会话 |
| POST | `/scj/llm/chat/ask` | `{sessionId?, activityId, problemId, question, source, modelId, credentialId?}` → 同步返回 `{sessionId, answer, usage}` |
| POST | `/scj/llm/chat/session/{id}/close` | 关闭会话 |

`ask` 的上下文拼装：system（角色与"不给可提交答案"约束 + 政策版本）→ 题面（`statementMd/inputSpec/outputSpec`）→ 公开样例（`sample_flag='Y'`）→ 学生当前代码（`scj_answer.payload` 里的 code，或本次提交草稿）→ 最近 N 轮对话（按 `max_output_tokens` 与 4k token 预算裁剪，超出从最旧丢弃）→ 本次问题。**绝不包含**：参考答案 `answer_json`、非样例用例的期望输出、他人代码。

## 8. 安全与合规红线（每条都有对应可测断言，见 §12）

| 编号 | 红线 |
|---|---|
| L-01 | KEY 只在服务端解密后用于当次请求；响应体永不回传明文（只 `keyTail`）；`toString()`/日志不输出该字段 |
| L-02 | 落库加密：`platform_key`、`api_key_enc` 标注 `@EncryptField(algorithm = AlgorithmType.AES, password = "${SCJ_LLM_ENCRYPT_KEY}")`（显式写算法，不依赖全局默认值）；密钥由环境变量注入，取不到即启动失败（fail-closed）。列宽 512 |
| L-03 | 端点校验：`network_zone='internet'` 必须 `https`；`'campus'` 允许 `http` 但主机必须命中 `scj.llm.allow-insecure-hosts`（默认 `127.0.0.1,localhost`，覆盖本地 mock 与校内 vLLM/Ollama）。两种 zone 一律拒绝 `0.0.0.0`、链路本地、`169.254.*`（云元数据地址）。**任何非管理员都不能提交 URL**——教师与学生的 BYOK 只能替换 KEY，端点永远来自管理员维护的目录 |
| L-04 | `scene=chat` 在考试时段硬禁：该生所在教学班存在 `kind='exam'` 且 `now ∈ [start_at, end_at]` 的已发布考试 → `exam_lock`。**判据不看是否已开考**——否则学生可以"人坐在考场、问的是练习卷"，把考题带进答疑通道。代价：该班在考试时段内连练习也不能问 AI，这是有意的取舍 |
| L-05 | 课程未开 `ai_chat_enabled='Y'` → `course_disabled`；默认 `N` |
| L-06 | 台账不存 prompt/回答正文；异常信息写库前过滤 `sk-`、`Bearer`、KEY 明文片段 |
| L-07 | 未同意（`consent_required`）不发任何网络请求 |
| L-08 | 配额耗尽（`quota_exceeded`）只拦 `platform`，BYOK 不受学校配额影响但仍限流 |
| L-09 | 按用户限流（`UserRateGuard`）：`chat` 20 次/小时、`generate` 10 次/小时、`credential/test` 10 次/小时 |
| L-10 | 越权：学生不可调用 `review/generate/管理接口`；教师不可读写他人凭证与会话；凭证只能本人增删 |
| L-11 | 总闸 `scj.llm.enabled=false` 时一切外发关闭，评阅退回 `local` 启发式并如实标注 |

## 9. 错误码与降级

| `error_code` | 含义 | 前端表现 |
|---|---|---|
| `consent_required` | 未同意该场景外发 | 弹告知窗，同意后可重试 |
| `exam_lock` | 考试期间禁用答疑 | 提示"考试期间不可使用 AI 答疑"，不重试 |
| `course_disabled` | 课程未开启 | 提示联系任课教师 |
| `quota_exceeded` | 平台额度用尽 | 提示切换"我的 API-KEY"或联系管理员 |
| `no_credential` | 选了 BYOK 但没配 KEY | 跳到凭证录入 |
| `key_invalid` | 端点鉴权失败 | 标记凭证 `invalid`，提示重测 |
| `endpoint_blocked` | 端点不符合 L-03 | 管理员侧报错，不入库 |
| `rate_limited` | 触发 L-09 | 提示稍后再试 |
| `timeout` / `upstream_error` | 30s 超时 / 端点 5xx | 显示"模型暂不可用"，台账留痕 |
| `disabled` | 总闸关闭 | 评阅走 local 启发式 |

降级原则：**宁可显式失败，不可静默换模型**——除总闸关闭时评阅按设计走 `local` 之外，任何场景都不自动改用其他模型或另一来源。

## 10. 前端

| 页面 | 变化 |
|---|---|
| 学生工作台 `views/scj/student/activity/index.vue` | 右侧新增「问 AI」抽屉：来源与模型选择、问题输入、回答展示（Markdown）、历史会话。考试态（`kind==='exam'` 或倒计时进行中）整块禁用并说明原因 |
| 评阅台 `views/scj/review/index.vue` | 顶部加"来源/模型"选择器；结果区显示实际用的 `model` 与本次折算成本。横幅文案必须随来源如实切换，三档固定为：`local` → 「本地启发式（不联网，不判断正确性）」；`platform` → 「云端模型 <code>（学校付费额度，内容将发送至第三方）」；`byok` → 「云端模型 <code>（使用您本人的 API-KEY，内容将发送至第三方）」。任何一档都保留「LLM 只出建议，最终分数必须由教师终审」 |
| 题库 `views/scj/problem/index.vue` | 新增「AI 出题」抽屉：知识点/难度/题型/数量 → 候选卡片（可编辑）→「存为草稿题」 |
| 新增 `views/scj/llm-model/index.vue` | 管理员目录 CRUD + 平台 KEY 单独设置 + 额度 + 全局用量报表 |
| 新增 `views/scj/llm-credential/index.vue` | 教师与学生共用：我的 KEY（列表/新增/测试/删除，只显示末 4 位）+ 我的本月用量 |
| 全局 | 首次触发外发时的「数据外发告知与同意」弹窗（含政策版本、将发送哪些内容、不发送哪些内容） |

## 11. 里程碑与验收标准

**M1 基座 + 评阅双模式（约 3 人日）**
- 目录/凭证/同意/额度/台账/网关/菜单权限全部落地；评阅台可选来源与模型。
- 验收：L-01～L-03、L-06～L-08、L-10～L-11 与 L-09 中 `credential/test` 限流对应断言全绿；用本地 mock 模型完成一次真实评阅建议 + 人工终审，台账逐条与合计对账一致；`scj.llm.enabled=false` 时评阅仍可用（走 local）。

**M2 学生答疑（约 3 人日）**
- 会话/消息/上下文拼装/工作台抽屉/课程开关/考试硬禁。
- 验收：L-04、L-05 与 L-09 中 `chat` 限流断言全绿；练习场景提问能得到与题面相关的回答（mock 端点回显断言上下文里含题面且**不含** `answer_json`）；考试时段内提问被服务端拒且前端无绕过路径。

**M3 教师出题（约 2.5 人日）**
- 生成/采纳/丢弃 + 题库抽屉。
- 验收：L-09 中 `generate` 限流断言全绿；未经 `adopt` 不产生题目；`adopt` 只产生 `draft` 题；缺测试用例时 `publish` 仍被拒（复用既有校验）；生成失败不写脏草稿。

## 12. 测试策略

1. **离线 mock 端点**：`.local/mock_llm.py` 在 `127.0.0.1:18123` 起一个假 OpenAI 兼容服务（可配置返回固定 JSON、401、500、慢响应、缺 `usage`）。CI 与本机验证都不依赖真 KEY、不出网。
2. **API 链式断言**（并入 `.local/chain_e2e.py`，当前 158 条）新增不少于 22 条，逐条覆盖 L-01～L-11 与 §9 错误码；每条红线都要**双向验证**：既验证正确路径通过，也用变异注入验证断言真能变红（例如临时把 `ExamGuard` 短路，考试提问必须成功 → 断言必须失败）。只加不减：不得为了让套件通过而放宽既有断言。
3. **对账断言**：`Σ scj_llm_usage.cost_fen` 必须等于"逐条按目录单价重算之和"；估算 token 占比要打印；**恒 0 视为失败**（说明记账没接上）。
4. **UI 断言**（并入 `.local/ui_e2e.mjs`，当前 34 条）：学生工作台抽屉在练习态可用、考试态禁用并显示原因；KEY 列表只显示末 4 位；同意弹窗首次出现且同意后不再出现；评阅台如实显示实际使用的模型名。
5. **回归**：每轮改动后复跑 158 条 API + 34 条 UI + 现场考试走查脚本，读数写进 `docs/03-计划/实现进度与验证记录.md`。

## 13. 工作量、风险与回滚

- 合计约 **8.5 人日**（M1 3 / M2 3 / M3 2.5）。
- 风险 1：**框架加密开关**。`mybatis-encryptor.enable` 当前为 `false` 且默认算法 `BASE64`（不是加密）。全仓仅 `ruoyi-demo` 的 `TestDemoEncrypt` 使用 `@EncryptField`，且它显式写了算法与密钥，不依赖全局默认，故打开开关影响面可控；但 `test_demo` 表存量明文行在解密时会出错。**处置**：实现时先实测；若有干扰，改为 scj 模块内自研 AES-GCM 工具类（+0.3 人日），不碰框架开关。两种做法对上层接口完全一致。
- 风险 2：**同步等待体验**。答疑 5～20 秒无流式，用户可能重复点击。处置：按钮置灰 + 幂等（同一 session 同一问题 30 秒内去重）+ 明确"正在思考"。
- 风险 3：**学生滥用平台额度**。处置：默认 `ai_chat_enabled='N'`（不主动开）、`allow_student` 逐模型控制、按人月额度、报表可查异常高频用户。
- 回滚：三张核心表（目录/凭证/台账）互相独立；关闭 `scj.llm.enabled` 即回到"只有本地启发式评阅"的当前已验证状态，不需要回滚数据。

## 14. 需回写的既有文档

- `docs/00-知识库/04-LLM评阅方案.md` 与 `docs/01-需求/软件需求规格说明书.md` 中"学生代码与考试数据不出校"的表述：改为"**默认不出校**；开启 AI 答疑/云端模型须经用户同意且课程开启，考试期间一律不外发"。
- `docs/03-计划/决策清单.md`：新增 DEC-12（模型来源与计费：D-1 配额台账制）、DEC-13（BYOK 只换 KEY 不换端点）、DEC-14（答疑默认关 + 考试硬禁）。
- `docs/02-设计/API接口规范.md`、`数据库设计.md`：补 §5、§7 全部接口与表。

## 15. 已定参数（不阻塞实现，运营期可调）

| 参数 | 默认 | 依据 |
|---|---|---|
| `scj.llm.timeout-ms` | 30000 | 国内端点常见 P95 |
| `scj.llm.chat.rate-per-hour` | 20 | 一节课提问次数上限的合理量级 |
| `scj.llm.generate.rate-per-hour` | 10 | 出题是低频动作 |
| `scj.llm.quota.monthly-limit-fen` | 0（不限） | 开发环境不限；生产由管理员设值 |
| `scj.llm.allow-insecure-hosts` | `127.0.0.1,localhost` | 本地 mock 与校内推理服务 |
| `scj.llm.consent.version` | `v1` | 政策文本变更时递增 |
| SSE 流式 | 不做 | 需先验证框架 SSE 与网关超时配合；作为 M2 之后的独立增强评审 |
