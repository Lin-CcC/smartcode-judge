# 三端（学生 / 教师 / 管理员）角色、注册审核与权限边界设计

> 项目：智程云评（SmartCode Judge）
> 日期：2026-10-29　状态：已与需求方逐节确认，待评审定稿后进入实现计划
> 需求原文：登录端没有区分学生与教师角色；是否需要管理员端做注册教师审核、权限分配、LLM 使用权限；参考 PTA 设计三端系统。
> 关联 spec：[LLM 使用能力设计](2026-10-29-llm-ai-usage-design.md)。本文件是角色与端边界的**唯一权威**，LLM spec 的权限节改为引用本文件。

## 0. 已确认的决策

| 编号 | 决策 | 选定 |
|---|---|---|
| P-1 | 三端落地方式 | **不做 URL 前缀物理隔离**：拆菜单根 + 三套首页 + 服务端端守卫。业务路径 `/scj/**` 保持不变 |
| P-2 | 账号来源 | 三通道：管理员后台建号（保留）、教师自助注册 + 审核、学生由教师建号/批量导入。**学生不开放自助注册** |
| P-3 | 教师身份核验 | 人工审核 + 可选院系邀请码（命中自动通过、待激活）；申请表必填工号/院系/联系方式 |
| P-4 | 管理员分级 | 两级：平台超管（**复用框架 `superadmin`**）+ 院系管理员（新增 `scj_org_admin`） |
| P-5 | 院系管理员数据可见性 | 只看统计与用量，**看不到**题目正文、学生源码、答卷正文；明细必须由任课教师操作 |
| P-6 | LLM 权限粒度 | 三层串联（全局总闸 / 模型目录与额度 / 课程开关），并新增"自定义大模型"作为管理员端一等公民操作 |
| P-7 | 统一身份认证（CAS/OAuth） | 本轮不做，记为 DEC 待评审项（需学校开接口与联调窗口，本机无法验证） |

**P-4 的纠正说明**：设计讨论阶段曾提出新建 `scj_super` 角色。框架中 `LoginHelper.isSuperAdmin()` 对 `role_key=superadmin` 有硬编码特权（多处绕过部门与数据权限判断），再造一个等价角色会出现"两套超管、特权只认一套"的隐患。因此平台超管直接复用 `superadmin`，本轮只新增 `scj_org_admin` 一个角色。

## 1. 现状与问题（已核实）

1. 登录页不区分角色；登录后靠 `roleKey` 判端，且判断**硬编码**在 `apps/web/src/views/index.vue` 的 `['scj_teacher','superadmin','admin']`。
2. 教师端与学生端菜单同挂在单根「SCJ教学」（`menu_id=2115254583073398785`）下，仅靠 `sys_role_menu` 分配区分，管理员端根本不存在。
3. 框架自带注册**不可用于本校场景**：`sys_config.sys.account.registerUser=false`；且 `SysUserServiceImpl.registerUser()` 只插入用户、**不调用 `insertUserRole`**，自助注册出来的是零角色空壳账号。
4. 角色表只有 `superadmin`、`scj_teacher`、`scj_student`（外加框架演示 `test1`/`test2`）。
5. 越权防护目前依赖**权限点**（`scj:course:edit` 等）与业务层 `requireTeacher()`，没有"端"这一层粗边界；`/scj/activity/list` 只按权限放行，同租户内教师互相可见活动列表（已记在验证记录 §6.10）。

## 2. 目标与非目标

**目标**

1. 三端各有独立首页、侧栏与端标识；用户一眼知道自己在哪一端。
2. 端边界由**服务端**强制，前端隐藏菜单不作为防护手段。
3. 教师可自助申请账号，院系管理员在队列中审核、驳回需写理由，全过程留痕。
4. 院系管理员可管账号、额度与报表，但看不到题目正文与学生代码。
5. LLM 使用权限三层可控，管理员可自助接入自定义（本地/校内）大模型并先测后上。
6. 改造后既有 158 条 API 断言与 34 条 UI 断言全绿，越权断言双向可验证。

**非目标**

- 多租户、多校区独立部署、独立域名。
- 对接学校统一身份认证（P-7）。
- 细粒度到"单个学生/单个活动"的授权（ABAC/RBAC 扩展），本轮角色 + 任课关系已覆盖需求。
- 学生自助注册与学生改院系归属自助流程。

## 3. 角色与权限矩阵

| 角色 `role_key` | 谁 | 端 | 关键权限点 |
|---|---|---|---|
| `superadmin`（框架既有） | 信息中心/平台超管 | 平台管理 | 全量；角色与菜单、系统参数、评测节点与回调令牌、`scj:llm:manage`、`scj:user:audit` |
| `scj_org_admin`（新增） | 院系教务管理员 | 平台管理 | `scj:user:audit`、`scj:user:manage`、`scj:invite:manage`、`scj:llm:catalog`、`scj:llm:quota`、`scj:report:view` |
| `scj_teacher`（既有） | 任课教师 | 教学管理 | 既有 `scj:course/problem/activity/grade/submission`；新增 `scj:user:student`、`scj:course:ai-switch`、`scj:llm:use` |
| `scj_student`（既有） | 学生 | 学习中心 | 学习中心只读与作答；新增 `scj:llm:chat` |

**端守卫（粗边界）与权限点（细动作）双层并存**：

- 新增注解 `@ScjPortal(Portal.STUDENT | TEACHER | ADMIN)`，打在控制器类或方法上；一个 Sa-Token 前置拦截器解析当前用户角色集合，不在该端允许的角色内直接返回 403（`msg=无权访问该端`）。
- 角色→端映射：`superadmin`/`scj_org_admin`→ADMIN（`superadmin` 额外允许进 TEACHER 便于排障）；`scj_teacher`→TEACHER；`scj_student`→STUDENT。
- 权限点继续做细粒度动作控制（谁能发布、谁能改分）。**端守卫不能替代权限点**，两者缺一即视为缺陷。

**禁止的提权路径**（每条都要有断言）：

1. 教师调用 `scj:user:audit`/目录/额度接口 → 403。
2. 院系管理员调用题目/提交/答卷详情接口 → 403（P-5）。
3. 任何人通过 `/system/user` 或 `/system/role` 接口给自己或他人授予 `superadmin`/`scj_org_admin` → 拒绝，且这些框架接口在生产配置里只对 `superadmin` 开放。
4. 教师建学生号时指定其他角色 → 服务端强制覆写为 `scj_student` 并记审计。
5. 非管理员提交模型 `base_url`（含教师/学生的 BYOK 流程） → 拒绝，BYOK 只允许替换 KEY。

## 4. 三端前端结构

### 4.1 菜单三棵根（替换单根「SCJ教学」）

| 端 | 根菜单 | 子菜单 |
|---|---|---|
| 学习中心 | `SCJ学习中心` | 我的班级、我的练习、我的成绩、我的提交、我的 AI 与 KEY |
| 教学管理 | `SCJ教学管理` | 课程管理、题库管理、作业考试、成绩管理、活动概览、排名、提交记录、试卷分析、主观题评阅、考试安排、监考台、学生账号、我的 AI 与 KEY |
| 平台管理 | `SCJ平台管理` | 用户审核、教师账号、院系与部门、邀请码、模型目录、额度与用量、评测资源、平台参数 |

迁移方式：`scj_menu_v6.sql` 用 `UPDATE sys_menu SET parent_id=...` 把既有子菜单重挂到新根（**路径与组件不动**），清理并重插 `sys_role_menu`。框架演示角色 `test1`/`test2` 的菜单分配一并清理，避免残留可见项。

### 4.2 首页与端标识

- 三个首页组件：`views/scj/portal/student.vue`、`teacher.vue`、`admin.vue`；`/index` 变为按角色分流（多角色时给「切换端」卡片，列出可进入的端与待办数）。
- 移除 `index.vue:95` 的硬编码角色数组，改由 `userStore` 提供 `portals`（后端 `/getInfo` 已返回 `roles`，新增返回 `portals` 派生字段）。
- 端标识：侧栏顶部显示端名 + 主题色条（学生蓝绿、教师青、管理员紫），品牌仍是「智程云评」，不出现框架名。
- 登录页**不加**"我是学生/教师"选择器（P-1 已否决该方案）。

> **实现偏离（2026-10-30，R1d 落地时回写）**
>
> - §4.1 三棵根**未做**：把子菜单重挂到新根会让完整 URL 从 `/scj/my-activity` 变成 `/scj-s/my-activity`，站内跳转、书签与既有 UI 断言全断，而端边界用服务端守卫同样成立。现状：单根 `SCJ教学` 保留，端边界由 `@ScjPortal` + `ScjPortalInterceptor` 强制，越权返回 `403 无权访问该端`；按端分组的侧栏渲染等管理端菜单真正出现后再补。
> - §4.2 组件落地为 `views/scj/portal/StudentHome.vue`、`TeacherHome.vue`、`AdminHome.vue`（PascalCase，与工程内其他组件一致）；`/index` 只做壳（端标识、问候、多端切换），端信息来自新增的 `GET /scj/portal/my`，不改框架 `/getInfo` 的返回结构。
> - 端标识落在首页头部（`el-tag` + 问候语），侧栏顶部主题色条未做。

### 4.3 多角色用户

教师兼院系管理员是常态。规则：登录后默认落地端 = 角色优先级 `ADMIN > TEACHER > STUDENT` 中该用户拥有的最高一项；首页给切换卡片；侧栏只渲染当前端的树（不取并集，避免"在教师端看到管理菜单"的边界错觉）。

## 5. 注册与审核

### 5.1 表

**`scj_user_application` 教师注册申请**（含审计基线列）

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT PK | 雪花 |
| `apply_no` | VARCHAR(32) UNIQUE | 对外可读单号，如 `RA20261029-0007`，用于查询进度 |
| `user_name` | VARCHAR(30) | 拟用登录名（工号或拼音），唯一预检 |
| `nick_name` | VARCHAR(30) | 真实姓名 |
| `staff_no` | VARCHAR(32) | 工号，必填 |
| `phone` / `email` | VARCHAR(20)/(64) | 至少一项必填 |
| `dept_id` | BIGINT | 院系（框架部门树） |
| `title_info` | VARCHAR(120) | 职称/授课课程，供审核判断 |
| `password_hash` | VARCHAR(100) | 注册时自设密码的 BCrypt 值，审核通过才建号 |
| `invite_code_id` | BIGINT | 命中的邀请码，可空 |
| `status` | VARCHAR(16) | `pending/approved/rejected/expired/activated` |
| `reviewer_id` / `review_time` / `review_note` | | 审核留痕，`rejected` 时 `review_note` 必填且 ≥4 字 |
| `user_id` | BIGINT | 通过后回填新建的 `sys_user.user_id` |
| `ip` / `ua` | VARCHAR(64)/(255) | 申请来源 |

索引：`uk(user_name)`、`idx(status, create_time)`、`uk(apply_no)`。

**`scj_invite_code` 院系邀请码**：`id, code(唯一), role_key(默认 scj_teacher), dept_id, max_uses, used_count, valid_until, status('active/exhausted/expired/revoked'), creator_id, remark`。

不建邀请码使用明细表——申请单上的 `invite_code_id` 即凭证，`used_count` 在通过时原子递增。

### 5.2 状态机

```
pending ──approve──▶ approved（同一事务内建 sys_user 并直接启用 status='0'）──用户首次登录改密──▶ activated
   ├──reject（必填理由）──▶ rejected
   └──超过 scj.register.apply-valid-days（默认 30）──▶ expired
```

- `approve` 用 `UPDATE ... WHERE status='pending'` 做乐观锁，重复审核返回「该申请已处理」，不产生第二个账号。
- 建号 + 分配角色 + 回填 `user_id` + `used_count++` 在同一事务内完成；账号建出即为可用状态，不存在"建了但停用"的中间态（避免申请人登录后看到停用提示）。
- `activated` 由首次登录时把密码从注册自设值改掉触发；若学校要求首登强制改密，由 `sys.account.userInitPassword` 策略决定，本轮不新增机制。

### 5.3 接口

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| POST | `/scj/register/teacher` | `@SaIgnore` 公开 | 提交申请。**强制验证码**（不受 `captchaProperties.enable` 关，注册场景恒开）、按 IP 限流 5 次/小时、用户名/工号唯一预检；返回 `applyNo` |
| GET | `/scj/register/status` | 公开（需 `applyNo` + 工号后 4 位） | 查进度，避免"提交了石沉大海" |
| GET | `/scj/application/list` | `scj:user:audit` | 分页 + 按状态/院系筛选 |
| POST | `/scj/application/{id}/approve` | `scj:user:audit` | 建号并启用 |
| POST | `/scj/application/{id}/reject` | `scj:user:audit` | 必须带理由 |
| POST | `/scj/application/batch` | `scj:user:audit` | `{ids[], action:'approve'|'reject', note}`，**单事务逐条处理**，返回每条结果；已处理/已过期的条目失败但不回滚整批 |
| POST/PUT/DELETE | `/scj/invite-code` | `scj:invite:manage` | 邀请码 CRUD 与吊销 |
| POST | `/scj/student/batch-import` | `scj:user:student` | 教师批量建学生号：`{classId, students:[{userName,nickName,password?}]}`，服务端强制 `scj_student` 角色、只能落到本人任课班级、用户名按学号规则校验，逐行返回结果 |

**待审核期间的登录体验**：账号在 `approved` 前不存在，故不会出现"登进去是空壳"。申请人若用同名尝试登录，会得到框架的"用户不存在/密码错误"——为避免泄露与困惑，登录失败提示保持通用文案，进度查询走 `/scj/register/status`。

**通知**：审核结果不新建通知表。申请人登录后由端首页横幅提示「您的申请已于 X 日通过，请修改初始密码」；可选开启邮件通知（依赖已在工程内的 `ruoyi-common-mail`），默认关。

### 5.4 管理员直接建号（保留现状）

`superadmin` 与 `scj_org_admin` 继续可用框架 `/system/user` 建号；差异是本轮把该接口的**角色授予范围**收紧：`scj_org_admin` 只能授予 `scj_teacher`/`scj_student`，授予任何管理角色即拒绝（防越级）。

## 6. 管理员端功能

| 模块 | 内容 | 数据来源 |
|---|---|---|
| 用户审核 | 队列（侧栏待办徽标）、详情、批量通过/驳回、驳回理由 | `scj_user_application` |
| 教师账号 | 列表、停用/启用、重置密码、院系归属、是否已激活 | `sys_user` + 申请单 |
| 院系与部门 | 复用框架部门树，不重做 | `sys_dept` |
| 邀请码 | 生成、有效期、最大使用数、吊销 | `scj_invite_code` |
| 模型目录 | 模型 CRUD、**自定义大模型接入与连通测试**、平台 KEY | `scj_llm_model`（见 LLM spec §5.1） |
| 额度与用量 | 全局月额度、按人覆盖、按人/场景/模型/月聚合报表、估算 token 占比 | `scj_llm_quota`、`scj_llm_usage` |
| 评测资源 | 队列深度、超时补偿重投按钮、Worker 在线状态 | Redis `scj:judge:queue` + 新增 worker 心跳键 |
| 平台参数 | 注册开关、申请有效期、考试时段 AI 禁用（默认恒开，管理员只能决定教师可否覆盖） | `sys_config` |

**Worker 在线状态诚实化**：当前评测 Worker 不向 Redis 注册心跳。R3 里给 `services/judge/worker.py` 增加 `scj:judge:worker:{id}`（TTL 30s）写入，管理页据此显示在线数；**在实现之前，该页显示「未上报」而不是 0**，避免把"没接"读成"没有节点"。

## 7. LLM 三层开关与自定义大模型

三层归属：全局总闸（`superadmin`）→ 模型目录 + 额度（`scj_org_admin`）→ 课程 `ai_chat_enabled`（任课教师，默认 `N`）→ 学生只在 `allow_student='Y'` 的模型里选来源。

自定义大模型是目录里的一类条目，表单字段与校验（**端点安全规则以 [LLM spec §8 L-03](2026-10-29-llm-ai-usage-design.md) 为准**，本表只列管理员要填什么）：

| 字段 | 规则 |
|---|---|
| `protocol` | 当前只实现 `openai`（Ollama/vLLM/LM Studio 均提供 OpenAI 兼容端点）；字段留扩展位，不假造多协议支持 |
| `network_zone` | `internet` 强制 `https`；`campus` 允许 `http`，但主机必须命中 `scj.llm.allow-insecure-hosts`（默认 `127.0.0.1,localhost`）。两种 zone 都拒绝 `169.254.*`、`0.0.0.0`、链路本地与云元数据地址 |
| `platform_key` | 可为空（本地模型常无鉴权）；非空时按 LLM spec L-02 加密存储，只回显末 4 位 |
| `price_in` / `price_out` | 可为 0（自部署无按量成本），token 仍记账；报表须区分「学校付费 / 自部署零成本 / 学生自带 KEY」 |
| 连通测试 | `POST /scj/llm/model/{id}/probe` 发一次极小请求，返回可达性、实测延迟、是否要求鉴权、错误摘要。**未通过测试的条目不能置 `enabled='Y'`**，防止填错地址就放出去 |
| 场景默认 | 评阅 / 答疑 / 出题各可指定默认模型与备选顺序，用户未选时使用 |

## 8. 数据可见边界（P-5 落地）

| 数据 | 任课教师 | 院系管理员 | 平台超管 |
|---|---|---|---|
| 题目正文、参考答案、测试用例 | 本人课程可读写 | **不可读** | 可读（排障） |
| 学生源码、答卷正文、提交详情 | 本人课程可读 | **不可读** | 可读（排障） |
| 成绩明细 | 本人课程读写 | **只读统计列**（均分/及格率/分布/排名分值） | 可读 |
| 账号、申请单、额度、用量 | 仅本人 | 读写 | 读写 |

实现口径：管理端**只提供聚合统计接口**（复用 `StatsService.overview/ranking/paperAnalysis` 的统计列，剥掉 `detailJson` 与逐题正文），详情类接口维持既有 `requireTeacher()`。这意味着院系管理员即使拿到 `submissionId` 也读不到源码——不是前端不给点，是服务端 403。

**落地（2026-10-30，R3 首块）**：

- 独立接口 `/scj/admin/stats`（类级 `@ScjPortal({ADMIN})`）：`activities`（最近 N 条聚合行）、`activity/{id}/overview|ranking|paper`。教师端 `/scj/stats/**` 与其 CSV 导出**不放宽**，院系管理员调用仍 403。
- 排名行经 `RankingPrivacy.withoutSubmissionIds` 复制，`submissionId` 在服务端置空；题面、参考答案、测试用例、学生源码、答卷正文、提交详情均不下发。
- 端守卫是唯一门（端点无 `@SaCheckPermission`），`admin` 端内含平台超管与 `scj_org_admin`。
- 保留题目集**标题**（标签而非题面正文）与教师昵称（学院侧需要知道是谁）。
- **尚未实现**（R3 其余）：按院系过滤活动、列表分页 total、管理端报表导出。当前列表为全校最近 N 条，N 默认 20、上限 100。
- 验证：矩阵 111/111、0 GAP（新增 8 条含"排名无提交句柄""教师/学生 403""院系管理员调教师统计仍 403"）；摘掉注解与剥字段的变异构建恰好红这 2 条。

## 9. 迁移与兼容

1. 既有账号（`teacher1`、`student1/2`、`load*`、`absent01`）与数据全部保留，不改角色归属。
2. `scj_menu_v6.sql`：建三棵新根、重挂子菜单、重建 `sys_role_menu`、清理 `test1/test2` 的分配。幂等（先按 `menu_name+path` 查再插）。
3. `scj_schema_v6.sql`：新增 `scj_user_application`、`scj_invite_code`。`scj_course.ai_chat_enabled` **归 LLM spec 的 `scj_schema_v5.sql` 所有**，本迁移不重复 ALTER（避免两处改同一列导致先后执行时冲突）。
4. 后端 `/getInfo` 增加 `portals` 派生字段；前端 `index.vue` 去掉硬编码角色数组。
5. 回归底线：158 条 API + 34 条 UI 断言必须全绿；**只加不减**，不得为了让套件通过而放宽既有断言。

## 10. 里程碑与工作量

| 里程碑 | 内容 | 人日 | 验收 |
|---|---|---|---|
| R1 | 端守卫与角色矩阵、三棵菜单根、三套首页、`/getInfo.portals` | 2 | 跨端访问一律 403；`index.vue` 无硬编码角色；既有断言全绿 |
| R2 | 注册与审核：两张表、公开注册接口（验证码+限流）、审核队列、批量建学生号 | 2.5 | §5 全部状态迁移与 §3 提权路径断言通过 |
| R3 | 管理员端页面：审核、教师账号、邀请码、额度与用量报表、评测资源（含 Worker 心跳） | 3 | 管理端可读统计不可读正文（§8 断言）；Worker 未上报时显示「未上报」 |
| R4 | LLM 三层开关与自定义大模型接入（**是 LLM spec M1 的子集**：目录/额度/probe/zone 那部分，不含评阅改造） | 2 | 未通过 probe 的模型不能启用；campus zone 仍拒元数据地址 |

净增约 **7.5 人日**：R1+R2+R3 = 7.5，R4 的 2 人日已包含在 LLM spec M1 的 3 人日内，不重复累加。建议顺序：**R1 → R2 → R3 → LLM M1(含 R4) → LLM M2 → LLM M3**——R1 的端守卫是后续所有越权断言的地基。

## 11. 测试策略

1. **端守卫双向断言**（≥10 条）：学生/教师/管理员各自能进自己端、进不了别的端；正例通过 + 变异注入（临时摘掉拦截器，越权必须成功 → 断言必须变红）。
2. **提权路径断言**（§3 五条，逐条）：教师调审核 403；院系管理员读题目正文 403；院系管理员读提交源码 403；`scj_org_admin` 通过 `/system/user` 授予管理角色被拒；教师建学生号指定其他角色被强制覆写。
3. **注册审核状态机断言**（≥6 条）：重复 approve 不产生第二个账号；驳回缺理由被拒；过期申请不能通过；邀请码用满后不再自动通过；无验证码的注册请求被拒；同 IP 超频被限流。
4. **LLM 权限断言**：并入 LLM spec §12，新增"未通过 probe 不能启用模型"与"非管理员提交 base_url 被拒"。
5. **UI 断言**（在 34 条基础上新增 ≥6 条）：三端首页分别落地正确、侧栏只含本端菜单、待审核徽标计数正确、管理端页面无题目正文字段、模型目录 probe 失败时启用按钮禁用、`/index` 对多角色用户显示切换卡片。
6. **回归**：每轮改动复跑 `.local/chain_e2e.py`、`.local/ui_e2e.mjs`、`.local/live_demo.py`，读数写进 `docs/03-计划/实现进度与验证记录.md`。

## 12. 风险与回滚

| 风险 | 处置 |
|---|---|
| 菜单重挂导致某角色看不到任何菜单 | 迁移脚本执行前先导出 `sys_role_menu` 快照；提供 `scj_menu_v6_rollback.sql`；断言里加"每个 scj 角色至少有一个可见菜单" |
| 端守卫误伤既有接口（如学生要读题目详情） | 守卫按"端"而非"路径前缀"标注，逐控制器显式声明；回归套件必须全绿才算完成 |
| 注册接口被脚本灌水 | 恒开验证码 + IP 限流 + 工号唯一预检 + 待审队列不自动建号 |
| 院系管理员权限被误授予教师 | 授予 `scj_org_admin`/`superadmin` 仅 `superadmin` 可操作，且该动作有 `@Log` 审计 |
| 与 LLM spec 的迁移脚本撞列 | 已定归属：`ai_chat_enabled` 由 LLM spec 的 `scj_schema_v5.sql` 唯一持有，本设计 v6 不碰；LLM 菜单与角色分配并入 v6 一处插行 |

## 13. 需回写的既有文档

- `docs/01-需求/软件需求规格说明书.md`：新增 FR-USR（三端与角色）、FR-REG（教师注册与审核）、FR-ADM（院系管理员职责与可见边界），并把"管理员"从隐含角色改为显式需求。
- `docs/03-计划/决策清单.md`：新增 DEC-15（三端不做 URL 物理隔离，靠服务端端守卫）、DEC-16（学生不开放自助注册）、DEC-17（平台超管复用 `superadmin`，只新增 `scj_org_admin`）、DEC-18（院系管理员不可读题目正文与学生代码）、DEC-19（统一身份认证待评审）。
- `docs/02-设计/{API接口规范,数据库设计,软件详细设计说明书}.md`：补 §3～§7 的接口、两张新表与端守卫说明。
- `docs/superpowers/specs/2026-10-29-llm-ai-usage-design.md`：§5.9 与 §8 改为引用本文件的角色矩阵；§5.1 补 `protocol/network_zone/probe/场景默认` 字段。
- `docs/00-知识库/01-竞品分析-PTA.md`：补记 PTA 的机构管理端职责划分作为本设计依据（仅记录公开可见的功能结构，不复制其内容与素材）。

## 14. 已定参数（运营期可调，不阻塞实现）

| 参数 | 默认 | 存放 | 说明 |
|---|---|---|---|
| `scj.register.enabled` | `true` | `sys_config`（管理员可运行时改） | 教师自助注册总开关；关闭后仅管理员建号 |
| `scj.register.ip-apply-limit` | 5 次/小时 | `sys_config` | 注册接口限流 |
| `scj.register.apply-valid-days` | 30 | `sys_config` | 申请有效期 |
| `scj.register.invite-auto-approve` | `true` | `sys_config` | 命中有效邀请码是否自动通过 |
| `scj.student.username-rule` | `^\d{6,20}$` | `sys_config` | 学生登录名（学号）格式 |
| 默认落地端优先级 | `ADMIN > TEACHER > STUDENT` | 代码常量 | 多角色用户 |

`scj.llm.*` 参数（含 `allow-insecure-hosts`）由 [LLM spec §15](2026-10-29-llm-ai-usage-design.md) 单一持有，本文件不复述默认值——两处写死同一个默认值迟早会漂移。

区分原则：**业务运营参数进 `sys_config`**（管理员可改、有审计），**安全边界参数进配置文件**（改它应该是发版动作，不给运行时篡改入口）。
