# 题目集对齐与自测通道设计（改名 · 学生活跃视图 · 非计分编译运行 · 教师出题自测）

> 项目：智程云评（SmartCode Judge）
> 日期：2026-10-29　状态：已与需求方逐题确认（Q1–Q4 全选 A），待用户复核本文后进入实现计划
> 需求原文：「教师可以从题库选题构建题目集、发布题目集（定开始/截止时间）、按班级选学习对象；教师可自建题目加入题库，并**在线编译测试题目的准确性**。学生登录后查看老师发布的**活跃题目集**，在线答题，编程题可**在线编译、提交、测试**。这是核心功能，但目前还没有实现。」
> 经逐条核查，上述诉求中"发布并计时""按班级授权""自建题入题库""提交即真编译真评测"**已经实现**；本文件只覆盖核实为**真缺或半缺**的部分。核查证据见 §1。
> 关联 spec：[三端角色与权限边界设计](2026-10-29-three-portal-roles-registration-design.md)（端守卫与角色→端映射的唯一权威）。

## 0. 已确认的决策

| 编号 | 决策 | 选定 |
|---|---|---|
| S-1 | 自测结果是否落库 | **落库**：新增 `scj_selftest_run` + `scj_selftest_run_case`，可回看、可做徽章 |
| S-2 | 参考解是否存储 | **存**：新增 `scj_problem_solution`，按语言一份 |
| S-3 | 学生自测的用例范围 | **只跑样例用例**（`sample_flag='Y'`），`case_scope` 由服务端硬编码，不接受前端传参 |
| S-4 | "题目集"改名的落地层级 | **只改界面文案与菜单名**；表名 `scj_activity`、Java 类名保持 `Activity*` 不变 |
| S-5 | 正式考试期间学生能否自测 | **禁止**：`kind='exam'` 且当前落在 `start_at..end_at` 内时拒绝，提示"考试期间请直接提交" |
| S-6 | 自测能否复用 `scj_submission` | **不能**（详见 §1.6 的硬约束），另立两张表 |
| S-7 | 自测丢失是否补偿重投 | **不补偿**：超过 60 秒未被领取直接标 `failed`。提交补偿（2 分钟重投）保持不变 |
| S-8 | 自测是否计入成绩/答题/提交额度 | **都不计**：不写 `scj_answer`、不进监考台 `answered`、不占 `submit` 的 30 次/分钟额度 |
| S-9 | 评测通道的扩展方式 | 复用同一条 Redis 队列与同一个回调地址，payload 加 `kind`+`refId`，**缺省 `kind='submit'` 保证在飞任务兼容** |
| S-10 | 活跃分区的时钟来源 | **服务端时钟权威**，`phase` 由后端算，前端不参与判定 |
| S-11 | `myActivities` 返回体 | 由返回整个 `ScjActivity` 实体改为 `MyActivityVo`（含 `phase`/题数/我的作答状态） |
| S-12 | 自测的可见性边界 | 与学生"查看题目详情"同一条规则（题目 `status='published'`），不新增可见性模型 |
| S-13 | 参考解的唯一性约束放哪 | **服务层**，不建数据库唯一键（逻辑删除会让 `(problem_id, language, del_flag)` 唯一键在反复删除时互相冲突），沿用既有 `replaceCases` 的"先查后写"范式 |

**S-6 的否决理由（不是偏好，是硬约束）**：`scj_submission.attempt_id` 与 `activity_id` 均为 `NOT NULL`（`apps/api/sql/scj_schema.sql`），而"教师对一道尚未进入任何活动的题自测"既没有 attempt 也没有 activity；且回调入口 `SubmissionService.java:381-400` 一进来就按 `activity_id` 查 `ScjActivityProblem` 取分值做加权折算。要复用就得把两列改可空，再在提交列表、成绩归并（`GradeService.java:60-67`）、排名、统计四处查询全部补 `kind='submit'` 过滤——漏一处即把自测记录混进成绩。

**S-7 的不对称是有意的**：提交丢失＝成绩丢失，必须补偿；自测丢失＝重点一次按钮，补偿只会放大丢失队列的重复执行。

## 1. 现状与问题（已核实）

1. **题目集概念已存在，只是叫"活动"**。`scj_activity`（`scj_schema.sql:112`）含 `class_id / kind(practice|homework|exam) / start_at / end_at / duration_min / status(draft|published|closed)`；题目经 `scj_activity_problem`（`:135`，UK `activity_id+problem_id`，带 `score`、`sort_no`）关联。创建/编辑/发布三条链路前后端齐备（`ActivityController.java:64/71/79`、`V/activity/index.vue:21/44/62-138`），发布校验"题目非空且每题已发布"（`ActivityService.java:182/187`），草稿对学生不可见。**故本批不动这套模型，只做 §4–§6 的增量。**
2. **学生侧列表完全不按时间过滤**。`ActivityService.myActivities:84-99` 的谓词是"班级命中 + `status != 'draft'`"，**没有 `start_at`/`end_at` 条件**，已关闭的活动照样返回；返回体是整个实体，前端 `V/student/activity/index.vue:372` 也只在 closed 时禁用按钮，没有"未开始/进行中/已结束"分区。
3. **教师出题自测：不存在**。以 `selfTest / self_test / tryRun / dryRun / debugRun / preflight / verifyProblem / referenceSolution / reference_solution / 试跑 / 自测 / 参考解` 扫描 `apps/`、`services/`、`*.sql`，业务代码零命中（仅 `node_modules` 噪音）。根因：`scj_problem` **没有参考解字段**，`reference_solution` 只存在于 `docs/02-设计/数据库设计.md:237` 与 `API接口规范.md:349` 这类设计文档中，从未落成表。
4. **评测入队点只有学生提交与教师重测**。`SubmissionService.java:168/172/220` 三处 `leftPush`，全部以一条已存在的 `scj_submission` 为前提，`rejudge`（`:131`）还要求该提交属于某活动的某 attempt（`:132-135`）。
5. **学生答题界面没有"非计分执行"动作，且编辑器是裸文本框**。`V/student/activity/index.vue:106/601` 只有"提交评测"，`:113` 用 `el-input type=textarea`；`apps/web` 内搜 `monaco/codemirror/ace` 零命中。学生想验证思路只能占一次真提交。
6. **题型 6 种，PTA 12 种**；`ProblemService.java:143/157` 只认 `programming / subjective / judgement / single / multiple / blank`。缺的 6 种（函数题、程序填空题、多文件编程题、SQL编程题、图形化编程题、完型题）**不在本批**，登记在 §11。

## 2. 目标与非目标

**目标**

1. 教师在出题阶段就能验证"题目的测试数据 + 期望输出"是否自洽：给一份参考解，一键跑全部用例（含隐藏），逐点看到 AC/WA/CE 与实际输出。
2. 学生在练习/作业中能"编译运行"而不留提交记录、不计分、不占提交额度，只跑样例用例。
3. 学生首页能看到"未开始 / 进行中 / 已结束"三档题目集，判定以服务端时钟为准。
4. 界面上"活动"统一改称"题目集"，与需求方的心智一致。
5. 题目列表显示"自检通过"徽章，让老师一眼看出哪道题从没被验证过。
6. 既有回归基线不倒：链式 173/173、三端 97/99、界面 34/34，且本批新增断言全部通过双向变异验证。

**非目标（本批明确不做）**

- 函数题及其"评测代码 + `@@@` 占位拼接"机制。
- 一次发布多个班级 / 引入"用户组"作为学习对象。
- 跨教师题库共享（公共题库、单位题库、引用数统计）。
- 代码编辑器（高亮、行号、多语言）——需要新增前端依赖，另行授权。
- 判题沙箱隔离、真实内存测量、PE 判定。
- 多文件编程题、SQL 编程题、图形化编程题、完型题。

## 3. 数据模型

新增 `apps/api/sql/scj_schema_v8.sql`（若与并行会话撞版本号则顺延，并在进度文档记录实际用的文件名）。审计列沿用项目既有五件套 `create_dept / create_by / create_time / update_by / update_time / del_flag`。

### 3.1 `scj_problem_solution`（参考解）

```sql
CREATE TABLE IF NOT EXISTS scj_problem_solution (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20) DEFAULT '000000',
    problem_id  BIGINT      NOT NULL COMMENT '题号',
    language    VARCHAR(16) NOT NULL COMMENT 'c/cpp/java/python，一题一语言最多一份',
    source_code MEDIUMTEXT  NOT NULL COMMENT '教师参考解',
    PRIMARY KEY (id),
    KEY idx_scj_solution_problem (problem_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '题目参考解';
```

- 不建唯一键的理由见 S-13。服务层 `saveSolution(problemId, language, code)` 先按 `(problem_id, language, del_flag='0')` 查，存在则更新 `source_code`，不存在且 `code` 非空则插入；`code` 传空串视为删除。
- `language` 必须属于该题 `scj_problem.languages`，否则抛"该题目不支持的语言"。这是为了防止"给一道只支持 Java 的题存一份 C 参考解"这种无法解释的数据。

### 3.2 `scj_selftest_run`（自测执行记录）

```sql
CREATE TABLE IF NOT EXISTS scj_selftest_run (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    problem_id     BIGINT       NOT NULL COMMENT '题号',
    user_id        BIGINT       NOT NULL COMMENT '发起人（教师或学生）',
    actor_role     VARCHAR(16)  NOT NULL COMMENT 'teacher|student',
    case_scope     VARCHAR(8)   NOT NULL COMMENT 'sample|all',
    language       VARCHAR(16)  NOT NULL,
    source_code    MEDIUMTEXT   NOT NULL,
    case_total     INT          NOT NULL DEFAULT 0 COMMENT '本次实际跑了几个用例',
    status         VARCHAR(16)  NOT NULL DEFAULT 'queued' COMMENT 'queued|running|finished|failed',
    verdict        VARCHAR(8)   NULL COMMENT '汇总判定，取最差用例',
    compile_output TEXT         NULL,
    finish_at      DATETIME     NULL,
    fail_reason    VARCHAR(200) NULL COMMENT '失败原因（如超时未被领取）',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_problem (problem_id, create_time),
    KEY idx_scj_selftest_user (user_id, create_time),
    KEY idx_scj_selftest_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '非计分自测执行记录';
```

- **不含 `attempt_id` / `activity_id`**：自测与活动无关，这正是它区别于提交的全部理由。
- `actor_role` 与 `case_scope` 是一对必然绑定的值（teacher↔all，student↔sample），仍然分列存储，因为审计要能直接回答"学生有没有跑过隐藏用例"——答案必须能从表里查出来，而不是靠推理。

### 3.3 `scj_selftest_run_case`（逐用例结果）

```sql
CREATE TABLE IF NOT EXISTS scj_selftest_run_case (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    run_id         BIGINT       NOT NULL COMMENT '所属自测',
    case_id        BIGINT       NOT NULL COMMENT '测试用例 id',
    sort_no        INT          NOT NULL DEFAULT 1 COMMENT '题内用例序号',
    sample_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT 'Y 样例 / N 隐藏（执行时的快照）',
    verdict        VARCHAR(8)   NOT NULL,
    time_ms        INT          NULL,
    memory_kb      INT          NULL,
    output_excerpt VARCHAR(500) NULL COMMENT '实际输出节选',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_case_run (run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '自测逐用例结果';
```

- `sample_flag` 是执行时刻的快照，避免老师后来把样例改成隐藏后历史结果的解释发生漂移。
- `memory_kb` 直接落 Worker 回报值。当前 Worker 恒回报 0（`services/judge/worker.py:182,192,194,196,198,199` 六个 `return` 的第 3 项写死 `0`），本批**不改**这个行为，也**不在界面上显示内存列**——显示"0 KB"的假数据比不显示更糟。真实内存测量登记在 §11。

## 4. 后端接口与评测契约

### 4.1 新增接口

| 方法 | 路径 | 端 | 说明 |
|---|---|---|---|
| `POST` | `/scj/problem/{id}/solution` | TEACHER | 保存/更新参考解，body `{language, sourceCode}`；空 `sourceCode` 表示删除该语言 |
| `GET` | `/scj/problem/{id}/solution` | TEACHER | 取该题全部参考解，`[{language, sourceCode}]` |
| `POST` | `/scj/problem/{id}/selftest` | TEACHER | 发起教师自测，body `{language, sourceCode?}`；缺省取该语言参考解；`case_scope` 服务端置 `all` |
| `POST` | `/scj/problem/{id}/selftest/run` | STUDENT | 发起学生自测，body `{language, sourceCode}` 必填；`case_scope` 服务端置 `sample` |
| `GET` | `/scj/selftest/{runId}` | 本人 | 轮询取结果；教师可读自己名下 run，学生只读自己 run |
| `GET` | `/scj/problem/{id}/selftest/latest` | TEACHER | 该题**最近一次 `actor_role='teacher'` 的 run**（出题页回看用）；返回体为 `{ run, passed }`，其中 `passed` 按 §8 的口径算，不是一个简单的"有没有 AC 过" |

**六个接口的映射方法都必须打 `@ScjPortal`**，否则本仓库既有的端归属门禁测试 `PortalAnnotationCoverageTest` 会直接判红——那是 R1c 立下的规矩，本批继承。

### 4.2 教师自测的授权链

`requireTeacherOwns(problemId)`：题目 `owner_id` 必须等于当前用户，超管例外。与 `ProblemService.checkOwner` 同一条规则，不另造判据。理由：参考解和测试数据是教师的私有资产，同租户内的其他教师不应借自测接口把别人题目的隐藏用例期望输出试出来。

学生自测的授权链：题目 `status='published'`（S-12）+ S-5 的考试时段禁令 + 语言在该题 `languages` 内 + 该题至少有一个样例用例。

**S-5 的实现口径**：学生自测的入参只有 `problemId`，没有 attempt。因此"是否处于考试中"不能靠 attempt 状态判断，只能通过题面反查——查 `scj_activity_problem` 找出包含该题、`kind='exam'`、`status='published'`、且 `start_at <= now <= end_at` 的活动；只要存在一个，就拒绝学生自测，msg=`考试期间不可使用编译运行，请直接提交`。已知副作用：某学生并不在那个考试里时也会被拒。本批接受这个粗化，理由是不为一次自测引入"逐人排他"的复杂度；若后续做"练习模式"再细化。

### 4.3 评测 payload 与回调扩展

payload 在现有形状（`SubmissionService.buildPayload:177-194`）上增加两个键：

```json
{ "kind": "submit" | "selftest", "refId": <scj_selftest_run.id，仅 selftest> , "submissionId": <仅 submit> , ... 其余不变 }
```

Worker 改动**限于回显**：`execute()` 的两个 `return`（CE 早退 `worker.py:220-228` 与正常汇总 `:249`）都带上 `"kind": payload.get("kind", "submit")` 和 `"refId": payload.get("refId")`。Worker 不需要理解自测语义，仍然是无状态的"进 payload、出结果"。

回调 `JudgeCallbackController.callback` 改为分流器：`kind == "selftest"` → `SelftestService.handleCallback(body)`；其余（含 `kind` 缺失）→ 现有 `submissionService.handleCallback`。令牌校验留在各自服务内部（与现状一致，`SubmissionService.java:381-384`），不在控制器里做半成品校验。

自测回调的幂等与状态推进：与提交同样用"原子认领"——先 `UPDATE ... SET status='running' WHERE id=? AND status='queued'`，`affected==0` 即视为重复回调直接返回；写完逐用例结果后 `SET status='finished', verdict=?, finish_at=now WHERE id=? AND status='running'`。状态机是 `queued → running → finished`，异常路径 `queued → failed`（§4.4 的超时扫描）；**不存在绕过 `running` 的跳变**，否则重复回调会把逐用例结果插两遍。

### 4.4 丢失扫描

**新建独立类** `submission/job/SelftestSweepTask`，不挂到既有的 `exam/job/ExamTimingTask`。原因是协作性的而非技术性的：`ExamTimingTask.java` 当前正被并行会话修改（`git status` 显示为已修改未提交），把新任务塞进同一个文件会造成无谓冲突；两者只是恰好都是 `@Scheduled`，没有共享逻辑。写法照 `ExamTimingTask.requeueStaleJudging:70-82` 的既有范式：Redis 抢占锁防多实例重复执行，把 `status='queued'` 且 `create_time` 早于 60 秒的 run 标为 `failed`，`fail_reason='评测节点未在 60 秒内领取任务'`（S-7）。

### 4.5 限流

复用 `UserRateGuard.require(scope, limit, windowSeconds)`（`common/UserRateGuard.java:20-26`）。

- 学生自测：`require("selftest", 20, 60)`，**与提交额度完全独立**（提交是 `require("submit", 30, 60)`，`SubmissionService.java:84`）。
- 教师自测：`require("selftest-teacher", 10, 60)`。教师一次改期望输出要连跑几轮，但 10 次/分钟足够，且教师侧真编译跑的是全量隐藏用例，成本高于学生侧的样例跑。

源码长度：提交侧**已有**上限——`MAX_SOURCE_BYTES = 64 * 1024`（`SubmissionService.java:46`，校验在 `:74-76`，超限抛"代码超过 64KB 限制"）。自测沿用同一个 64KB 上限，两侧一致，不出现"能提交却不能自测"或反之。该常量提取到 `common` 下共用（`SelftestService` 与 `SubmissionService` 同引用），避免两处数值漂移。

## 5. 学生活跃题目集视图

### 5.1 `phase` 计算（纯函数，便于单测）

新增 `ActivityPhase.of(Date startAt, Date endAt, String status, Date now)` → `upcoming | active | closed`，规则如下（顺序即优先级）：

| 条件 | 结果 | 依据 |
|---|---|---|
| `status == 'closed'` | `closed` | 教师手动关闭优先于时间窗 |
| `startAt != null && now.before(startAt)` | `upcoming` | 未开始 |
| `endAt != null && now.after(endAt)` | `closed` | 已过结束时间 |
| 其余 | `active` | 含 `startAt` 为空（发布即开始）与 `endAt` 为空（不设结束） |

边界口径明说：`now == startAt` 判 `active`，`now == endAt` 判 `active`（用 `after` 而非 `>=`），与既有 `submit` 的 `now.after(activity.getEndAt())`（`SubmissionService.java:91`）保持同一套比较符，避免出现"列表说进行中、提交说已结束"。

### 5.2 `MyActivityVo`

替换 `myActivities` 的返回体（S-11）。字段：`id, title, kind, courseId, courseName, classId, className, startAt, endAt, durationMin, status, phase, problemCount, myAttemptStatus`。

- `problemCount`：对本页出现的 activityId 集合做一次 `select activity_id, count(*) ... group by activity_id`，**不允许逐条查询**（N+1）。
- `myAttemptStatus`：同样用一次 `IN (activityIds)` 批量查 `scj_attempt` 得到 `not_started | in_progress | submitted | graded`（后四个取值是 `scj_attempt.status` 的既有实际值，见 `ActivityService.java:291/331/334`；无 attempt 行时为 `not_started`），供前端显示"已交卷/已评分"。**不得自造 `finished` 这类库里不存在的值**。
- 不再返回实体：现状把整个 `ScjActivity`（含 `ownerId`、`delFlag`、`createDept` 等）吐给学生，属于无谓暴露。

### 5.3 排序

`phase` 升序（`active` → `upcoming` → `closed`）再按 `startAt` 降序。`closed` 沉底，因为它对学生已经没有行动价值。

## 6. 前端改动

1. **文案改名（S-4）**：只改**显示名**，不改路由 path、不改组件路径、不改表名、不改 Java 类名、不改 REST 路径 `/scj/activity/**`。`apps/api/sql/scj_menu.sql` 里实际涉及的三行菜单（已核实行号）：

   | menu_id | 现名 | 改为 | 出处 |
   |---|---|---|---|
   | `2115298946004492289` | 活动概览 | 题目集概览 | `scj_menu.sql:51`（path `activity-overview` 保持） |
   | `2115261130579075074` | 我的练习 | 我的题目集 | `scj_menu.sql:76`（path `my-activity` 保持） |
   | `2115256407515947009` | 活动查询 | 题目集查询 | `scj_menu.sql:86`（path `activityList` 保持） |

   页面内文案（`apps/web/src/views/scj/activity/**`、`scj/student/activity/**`）中的"活动"→"题目集"。已部署库需要一条 `UPDATE sys_menu SET menu_name=... WHERE menu_id IN (...)` 迁移，写在 `scj_schema_v8.sql` 尾部，避免新库与旧库文案分叉。
2. **学生首页三分区**：`V/student/activity/index.vue` 用后端 `phase` 分三组展示，组标题"进行中 / 未开始 / 已结束"，每组显示计数。每组卡片列出：标题、类型（`kind` 的 practice/homework/exam 分别显示"练习/作业/考试"）、题数、起止时间、我的作答状态；`upcoming` 组按钮文案"未开始"并禁用，`closed` 组禁用。
3. **学生答题页新增「编译运行」**：与「提交评测」并列，点击后调 `/selftest/run`，拿 `runId` 复用现有轮询机制（`pollSubmission:622-636` 的形状，改为通用轮询 `pollRun`）；结果面板逐样例显示"样例 1 / AC / 32ms"与"实际输出"。**学生的结果面板不显示 `sort_no`、不显示隐藏用例、不显示分值**，只按样例集合内部重编号为"样例 1..n"，避免通过序号反推隐藏用例数量。
4. **教师出题页新增「参考解 + 编译运行」**：`V/problem/index.vue` 在测试用例区下方加"参考解"区（语言下拉 + 代码框 + 保存 + 编译运行 + 最近一次结果表）。结果表显示 `sort_no / 是否样例 / 结果 / 用时 / 实际输出节选`，全 AC 时顶部给绿色"自检通过"。
5. **教师题目列表加徽章**：`V/problem/index.vue` 列表列显示"已自检 / 未自检"，数据源为 §4.1 的 `latest` 接口，列表查询不逐行请求——本批做法是列表接口不带徽章字段，前端只对**当前打开的题目**拉一次 `latest`。列表页徽章留到后续与题型扩展一起做，避免为一个徽章引入批量子查询。

## 7. 错误处理与边界

| 场景 | 行为 |
|---|---|
| 题目无样例用例时学生自测 | 拒绝，msg=`该题没有公开样例，无法编译运行` |
| 题目无用例时教师自测 | 拒绝，msg=`题目没有测试用例，暂不能自测`（与提交同口径） |
| 教师自测未传 `sourceCode` 且该语言无参考解 | 拒绝，msg=`请先保存该语言的参考解` |
| 参考解语言不在 `problem.languages` 内 | 拒绝，msg=`该题目不支持 {language}` |
| 自测期间题目被删除/用例被清空 | 回调时按 `runId` 仍能落库（结果快照独立于题目当前状态）；后续查询该 run 时用例已被删，则逐用例行的 `case_id` 仍在、`sample_flag` 用快照值显示 |
| Worker 从未领取 | 60 秒后标 `failed`（§4.4），前端轮询到 `failed` 显示 `fail_reason`，不自动重试 |
| 回调令牌错 | 401 语义由 `ServiceException` 承担，与提交回调一致 |
| 重复回调 | 原子认领挡掉第二次（§4.3） |
| 轮询超时 | 前端轮询上限 30 次 ×2 秒，超时后提示"评测未完成，可稍后在自测记录中查看"，不做静默吞掉 |

## 8. 「自检通过」徽章口径

定义为：**该题存在一次 `actor_role='teacher' AND case_scope='all' AND status='finished' AND verdict='AC'` 的 run，且该 run 的 `create_time` 晚于该题最近一次"题面或用例变更"的时间**。

后半句是关键：如果只查"历史上有没有 AC 过"，老师改完期望输出后徽章仍然绿着，那就是在**用过期证据为当前状态背书**。变更时间取 `scj_problem.update_time` 与 `max(scj_problem_case.update_time)` 两者的较大值；若两者皆为 `NULL`（历史数据），徽章按"未自检"处理并在实现时用单测锁住这个方向。

## 9. 测试策略与验收门

按既有纪律：每条门都要**双向变异**——注入 bug 时测试必须由绿转红，修好后必须由红转绿；恒不开火的门等于没有门。

### 9.1 JUnit（`@Tag("dev")`，否则 surefire 静默跳过）

1. `ActivityPhaseTest`：上表四行规则 + 两个等号边界（`now==startAt`、`now==endAt`）+ `status='closed'` 覆盖时间窗 + `startAt` 为 `NULL`。至少 8 个用例。
2. `SelftestServiceTest`（Mockito）：payload 含 `kind='selftest'` 与 `refId`；学生路径 `case_scope` 恒为 `sample`（**即使请求体试图传 `caseScope:all` 也不生效**——这是变异点）；教师路径无参考解且未传码时的异常；限流被调用参数正确。
3. `SelftestCallbackTest`：原子认领使重复回调只落一次；`failed` 扫描只动 `queued` 且超过 60 秒的行。
4. `ProblemSolutionTest`：upsert 语义（两次保存不产生两行）、空码删除、语言不支持拒绝。
5. `PortalAnnotationCoverageTest` 复跑：六个新接口全部有 `@ScjPortal`。

### 9.2 HTTP 链式夹具（`.local/chain_e2e.py`、`.local/portal_e2e.py`）

1. 学生自测**不产生** `scj_submission` 行、不改 `scj_answer`、不改成绩——用"自测前后分别查提交列表与成绩，必须逐字段相同"来断言，而不是查接口返回。
2. 学生自测结果里**不出现**隐藏用例的 verdict（断言返回行数 == 该题样例数）。
3. 考试进行中（`kind='exam'` 且在时间窗内）学生自测被拒；同一题在作业窗口内被允许。
4. 教师自测能拿到全量用例结果，含隐藏用例。
5. 越权矩阵：`student1` 调 `POST /scj/problem/{id}/selftest`（教师口）→ 端守卫 403；`teacher2` 调 `teacher1` 题目的自测 → 所有权拒绝；`student2`（外班）读学生自测结果 `GET /scj/selftest/{runId}` → 拒绝。
6. 徽章过期方向：AC 之后改期望输出 → 徽章必须变"未自检"。**这一条是本批最容易被写成恒真断言的门**，必须变异验证：把"变更时间"判据摘掉后测试要变红。
7. 既有基线复跑：173 / 97 / 34 三项不回退。

### 9.3 端到端真实执行

本批评测器真跑 `gcc/javac/python`（`worker.py:90-113`），因此验收必须包含一次**真编译真运行**：用 `student1` 在浏览器里对一道 A+B 题点「编译运行」，确认样例返回 AC 且提交列表条数不变；用 `teacher1` 存一份故意写错的参考解，确认自测返回 WA 并显示实际输出。截图归档到 `.local/shots/`，**不上传任何外部服务**。

## 10. 环境事实与执行命令

| 项 | 值 |
|---|---|
| 后端 | `18080`（并行会话可能占用，跑测试前先看 `git status` 与端口归属） |
| 前端 | `5180` |
| MySQL | 本机 `3307`，库 `ry-vue`（手工实例，datadir 在 AppData） |
| Redis | `6380`（项目专用） |
| Judge Worker | `services/judge/worker.py`，环境变量 `SCJ_JUDGE_CALLBACK` 默认 `http://127.0.0.1:18080/scj/judge/callback`（`:30`） |
| 跑单测 | `cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=A,B test -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false` |
| 陷阱 | `apps/api/pom.xml:60` `<skipTests>true</skipTests>`；`pom.xml:419` `<groups>${profiles.active}</groups>` ⇒ 无 `@Tag("dev")` 的测试静默不跑；`-Dtest="A+B"` 的 `+` 不被识别，必须用逗号 |
| Worker 契约变更影响 | 改 `worker.py` 后**必须重启 Worker**，否则新 payload 的 `kind` 不会被回显，自测回调会被误路由到提交分支——这是本批最容易踩的实现坑 |

## 11. 已登记但本批不做

| 项 | 为何推迟 |
|---|---|
| 函数题（评测代码 + `@@@` 拼接） | PTA 题量占比最大的题型，但改动深入 Worker 编译流程，需独立设计。排在下一批（原选项 F） |
| 多班发布 / 用户组 | 需要新数据模型与可见性重写（原选项 B） |
| 跨教师题库共享 + 引用数 | 放开 `ownerId` 过滤会连带影响"题目可见性"整套判断（原选项 H） |
| 真实内存测量、PE 判定、`memory_kb` 恒 0 | 属判题可信度批次（原选项 I）；本批选择不显示内存列，避免假数据上桌 |
| 沙箱隔离 | 需装系统级依赖、需单独授权（原选项 J） |
| 代码编辑器 | 需新增前端依赖（原选项 E） |
| `sample_json` 死列（`ScjProblem.java:43`、`ProblemSaveBo.java:29` 声明但全项目不读取） | 与本批无关的清理项 |
| 端标识与三端首页（R1d `/scj/portal/my`） | 用户已确认挤到本批之后 |
| 隔离环境（schema `ry-vue-b` + 18081 + 5181） | 用户已确认挤到本批之后 |

## 12. 变更影响清单（对既有代码是破坏性的）

1. `GET /scj/activity/my` 返回体从 `ScjActivity[]` 变为 `MyActivityVo[]` ⇒ 必须同步改 `V/student/activity/index.vue`（消费字段 `title/kind/startAt/endAt` 名字不变，新增 `phase/problemCount/myAttemptStatus`）与所有读该接口的夹具脚本。
2. `services/judge/worker.py` 回显 `kind`/`refId` ⇒ Worker 与后端**必须同批重启**，不能只热更后端。
3. `scj_menu.sql` 菜单改名 ⇒ 已部署库需要一条 `UPDATE sys_menu SET menu_name=...` 的迁移，写进 `scj_schema_v8.sql` 尾部，避免新库与旧库文案不一致。
4. `JudgeCallbackController` 变成分流器 ⇒ 任何未带 `kind` 的旧 payload 仍走提交分支，这是兼容性底线，须有单测钉住。
