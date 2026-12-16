# 编程语言限定（题目 / 课程 / 活动三层）设计

> 项目：智程云评（SmartCode Judge）
> 日期：2026-10-30　状态：已与需求方逐题确认（Q1/Q2/Q3 均选 A），待评审定稿后进入实现计划
> 需求原文：「老师发布题目时应该对编程语言有限定或要求（学生必须按老师指定的编程语言实现）。例如 C 语言课程必须规定用 C 语言编写；如果是数据结构，可以对编程语言不限定。」
> 关联 spec：[题目集对齐与自测通道设计](2026-10-29-problem-set-naming-and-selftest-design.md)（自测通道的校验点与本设计共用同一个语言权威）。

## 0. 已确认的决策

| 编号 | 决策 | 选定 |
|---|---|---|
| L-1 | 限定落在哪一层 | **三层**：题目＝技术上限，课程＝默认要求，活动＝本次要求 |
| L-2 | 有效语言集 | `要求层 ∩ 题目 languages`；要求层取"活动非空否则课程非空否则不限" |
| L-3 | 生效范围 | **只对 `type='programming'` 生效**，客观题/主观题不受语言规则约束 |
| L-4 | 交集为空时 | **发布时拒绝**，并列出是哪道题无解；不允许发布一个"学生一道题都交不了"的活动 |
| L-5 | 开考后能否改语言限定 | **不能**（Q1=A）：活动一旦存在任何 attempt，`activity.languages` 冻结 |
| L-6 | 课程默认怎么落地 | **发布时固化**（见 L-7），课程页只影响之后新建的活动（Q2=A） |
| L-7 | 继承与追溯 | `publish` 时把解析出的要求**快照写进 `scj_activity.languages`**；此后该列是唯一权威。改课程**不追溯**已发布活动 |
| L-8 | 已存草稿语言不匹配 | **保留草稿**，学生端明确提示，服务端提交时照常拒绝（Q3=A） |
| L-9 | 题目级默认值 | **保持不动**：`ProblemService.java:133` 空值仍填 `python,java,c,cpp`（不破坏既有数据与 66 条单测、173 条断言的前提） |
| L-10 | 校验实现方式 | 抽成纯函数 `LanguagePolicy` + 薄取数层 `LanguagePolicyService`，**三个强制点全部改走它** |
| L-11 | 学生端默认语言 | 去掉"硬编码偏好 python"，改为**有效集的第一个**（Q2 附带修复，见 §1 缺陷 3） |

**L-7 是本轮最关键的一条，它不是省事的决定而是防事故的决定**：如果"课程默认"是运行时动态解析的，那么教师在期中把「数据结构」课程从"不限"改成"只能用 Python"，会**当场追溯改动所有进行中考试的合法语言集**——学生已经写了 C 的代码瞬间变成非法，而且没有任何一处界面显示过这条改动。固化成活动列之后，规则变成一句能对齐验证的话：**已发布活动的语言集只可能由该活动自己的列决定，改课程永远影响不到它。**

## 1. 现状与问题（已核实）

1. **题目级限定已实现且已强制**，不是缺失项：
   - `scj_problem.languages VARCHAR(64) NOT NULL DEFAULT 'python,java,c,cpp'`（`scj_schema.sql:75`）
   - 提交时拒绝越权语言：`SubmissionService.java:100-102` →「该题不支持 X 语言」
   - 运行样例同样拒绝：`SampleRunService.java:92-94`
   - 出题页有语言多选：`views/scj/problem/index.vue:407/472`；学生答题下拉只列该题允许语言：`views/scj/student/activity/index.vue:496`
2. **课程级与活动级完全不存在**：`scj_course`（`scj_schema.sql:5-22`）与 `scj_activity`（`:112-123`）都没有语言列。因此**同一道题无法在 C 语言课要求 C、在数据结构课不限**——这正是需求方举的两个例子落在地上的位置。
3. **默认值是"放开"而不是"收紧"**：`ProblemService.java:133` 把空白 `languages` 静默填成四种全允许。C 语言课教师若没专门去勾（实际大多不会），**学生交 Java 也能过**。这是需求方感知到"没有这个功能"的真实原因。
4. **这条安全边界没有任何测试门**：扫遍 `.local/chain_e2e.py` 与 `.local/portal_e2e.py`，`languages` 只出现在建题入参里（`chain_e2e.py:111/250`、`portal_e2e.py:165/174/185/196`），**没有一条断言验证过越权语言会被拒**。功能在，门没有。
5. **学生端默认语言硬编码偏 Python**：`student/activity/index.vue:497` `ws.language = ws.languages.includes('python') ? 'python' : ws.languages[0]`。C 课里只要题目同时允许 Python，学生一进来编辑器就是 Python 模式。

## 2. 目标与非目标

**目标**

1. 课程可声明"本课程要求用什么语言"，一次设置对该课后续所有题目集生效（数据结构课留空即不限）。
2. 活动可在发布前覆盖课程默认（例如同门课的一次"允许任选语言"的测验）。
3. 任何强制点都只有一处权威判据，三处（提交 / 运行样例 / 教师自测）不可能各自漂移。
4. 发布时就挡住"无解的题目集"，不留到学生开考后才发现。
5. 开考后语言限定不可变，改课程不追溯进行中考试。
6. 既有 66 条单测、173 条链式断言、34 条界面断言不回退。

**非目标**

- 按题型分别限定语言、按语言给不同分值（PTA 有 per-language 裁判代码，属函数题批次）。
- 允许学生同一题混用多语言（多文件题）。
- 把 `scj_problem.languages` 的默认语义改成"必须显式勾选"（L-9 明确不动，避免破坏既有数据与断言）。
- 运行时动态继承（被 L-7 否掉）。

## 3. 模型与解析规则

### 3.1 三个字段各自的语义

| 字段 | 语义 | 空 / NULL 含义 | 谁维护 |
|---|---|---|---|
| `scj_problem.languages` | 这题**技术上支持**哪些语言（测试数据与期望输出是按什么语言准备的） | 全四种（L-9 保持） | 出题教师 |
| `scj_course.languages` | 这门课**默认要求** | 不限 | 建课教师 |
| `scj_activity.languages` | 本次题目集**要求**；发布后被固化 | 草稿期＝继承课程；发布后＝权威值 | 发布教师 |

### 3.2 纯函数规则（可穷举单测）

```
required(source) = source 非空则按逗号拆分去空白、去重、保序
有效集(problem, activity, course) =
    let want = required(activity) 非空 ? required(activity)
             : required(course)  非空 ? required(course)  : null   // null = 不限
    let cap  = required(problem.languages)
    return want == null ? cap : 保持 cap 的出现顺序 ∩ want
```

四条必须写进测试的口径：

1. **顺序以题目声明为准**（`want={java,c}`、`cap={c,java,python}` → 结果 `c,java`），保证学生下拉顺序稳定，不因教师勾选顺序抖动。
2. **活动覆盖课程**，不叠加。活动指定 `c` 而课程要求 `c,cpp` → 只有 `c`（收紧是允许的，放宽由交集天然封顶）。
3. **`want` 与 `cap` 无交集 → 空集**，这是发布期必须拒绝的唯一入口。
4. **未知 token 被丢弃**：`c,csharp` 里 `csharp` 不在受支持枚举（`c,cpp,java,python`）内 → 丢弃；若丢弃后为空则按空集处理。枚举以 `scj_problem.languages` 的既有取值为准，集中成一个常量表，不再散落字符串字面量。

### 3.3 生效范围

`LanguagePolicy` 只被**编程题**路径调用（提交、运行样例、教师自测、发布校验）。判断题/单选题/多选题/填空题/主观题不查询、不校验、不报错。理由：这些题型没有"编译"这件事，套语言规则只会产生无意义的拒绝。

## 4. 数据模型变更

新增 `apps/api/sql/scj_schema_v9.sql`：

```sql
-- SCJ v9：编程语言限定（课程默认 + 活动要求）
ALTER TABLE scj_course  ADD COLUMN languages VARCHAR(64) NULL COMMENT '课程默认要求语言，空为不限';
ALTER TABLE scj_activity ADD COLUMN languages VARCHAR(64) NULL COMMENT '本题目集要求语言，发布时固化，空为不限';
```

- 两列都**可空**且默认 NULL：既有数据一律等价于"不限"，因此**上线当天行为不变**，只有教师主动设置后才收紧。
- 不建 CHECK/枚举约束：`scj_problem.languages` 也没有，加一处约束会让两列语义不一致；非法 token 由 §3.2 第 4 条在解析期丢弃。
- **MySQL 8 没有 `ADD COLUMN IF NOT EXISTS`，本文件不可重复执行**（第二次会报 `Duplicate column name`）。执行前必须先探测，只在缺列时才跑对应语句：

  ```sql
  SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = 'ry-vue' AND COLUMN_NAME = 'languages'
    AND TABLE_NAME IN ('scj_course', 'scj_activity');
  ```

  返回两行即已存在、跳过；返回零行才执行整份；返回一行则只执行缺的那条 `ALTER`。执行完必须回读这条 SELECT 确认恰好两行——不看退出码。

## 5. 服务端落点

| 落点 | 改什么 | 文件现在能不能动 |
|---|---|---|
| `activity/service/LanguagePolicy.java` | **新建**纯函数：`resolve()`、`required()`、`SUPPORTED` 枚举常量 | ✅ 新文件 |
| `activity/service/LanguagePolicyService.java` | **新建**薄取数层：注入 `CourseService`。两个谓词分工明确——`requireAllowed(ScjActivity, ScjProblem, String)` 给学生侧三处（提交／运行样例／学生自测），按**有效集**判；`requireSupported(ScjProblem, String)` 给教师侧，只按**题目上限**判 | ✅ 新文件 |
| `course/**`（实体+Bo+Controller） | 加 `languages` 字段透传 | ✅ 干净 |
| `activity/**`（实体+Bo+Controller） | 加 `languages` 字段透传 | ✅ Controller 干净 |
| `ActivityService.publish()` | ①逐编程题算有效集，空集则拒绝并列出题名；②把解析结果**固化写入** `activity.languages` | ❌ **HOT**（并行会话未提交改动） |
| `ActivityService.update()` | 存在 attempt 时拒绝改 `languages`（L-5） | ❌ **HOT** |
| `SubmissionService.create()` | 把 `:100-102` 的自行判断换成 `requireAllowed(...)` | ❌ **HOT** |
| `SampleRunService.start()` | 同上（`:92-94`） | ❌ **HOT**（对方新建文件） |
| 教师自测（`SelftestService`，本会话负责） | 走 `requireSupported`（只看题目上限），不套活动有效集 | ✅ 新文件 |

"三处强制点各写一遍 `List.of(languages.split(","))`"是这个功能最容易烂掉的地方：三层模型一加就是六份复制。**新增的第 4 个调用点必须复用同一个服务**，这也是把纯函数单独成文件的原因——它能像 `ActivityPhase` 那样被穷举测试。

## 6. 前端

1. **课程页**（`views/scj/course/index.vue`，干净）：加"语言要求"多选（不勾=不限），旁边一行说明「仅对之后新建的题目集生效」。这句话不是客气话——L-7 固化后，改课程确实不影响已发布活动，界面必须讲清楚，否则教师会以为改了正在进行的考试就生效了。
2. **题目集（活动）页**（`views/scj/activity/index.vue`，干净）：加"语言要求"多选 + 一个"继承课程"复选框。草稿期默认勾选"继承课程"；取消后可显式指定。**发布后整块禁用**，并提示「已有 N 人开考，语言限定已锁定」。
3. **发布时给出无解警告**：有效集为空时界面直接列出「《删除链表中所有偶数值结点》：题目只支持 Java，而本题目集要求 C」，而不是弹一个"发布失败"了事。
4. **学生答题页**（`views/scj/student/activity/index.vue`，**HOT**）：①下拉数据源由 `problem.languages` 改为服务端下发的有效集；②默认语言改为有效集第一个（L-11）；③草稿语言不在有效集时，进入题目即提示「你之前保存的是 Python 草稿，本次要求 C，请改写后提交」，**不删草稿**（L-8）。
5. **题目详情接口的返回**：为让学生端不必自己再做一遍解析，`/scj/activity/{id}/problems` 返回每题附 `allowedLanguages`（服务端算好的有效集）。前端不再复制解析规则，与端归属映射"前端只消费不复制"是同一条纪律。

## 7. 边界与错误处理

| 场景 | 行为 |
|---|---|
| 活动要求与题目支持无交集 | `publish` 拒绝，msg 含题号与两侧语言集。**只遍历 `type='programming'` 的题目**：全是客观题/主观题的题目集不受此项约束（L-3），否则"数据结构课要求 C"会挡住一份纯选择题测验 |
| 活动要求含不支持的语言 token | `publish` 拒绝，msg=`未知语言：{token}`（避免静默丢弃导致教师以为设了） |
| 有 attempt 后改 `activity.languages` | 拒绝，msg=`已有 {n} 人开考，语言限定不可修改` |
| 有 attempt 后改 `course.languages` | **允许**，且明确不影响已发布活动（L-7） |
| 编程题 `problem.languages` 为空 | 走 L-9：等价于四种全允许，要求层若也空则不限 |
| 题目是客观题/主观题 | 不查询、不校验、不报错（L-3） |
| 学生用不在有效集的语言提交 | 拒绝，msg=`本题目集要求 {要求}，当前使用 {language}` |
| 教师自测 | **不受活动有效集约束**，只受 `problem.languages` 上限约束（`requireSupported`）。理由：教师自测发生在活动之外——题还没被任何题目集收录时就要能验，此时根本没有活动层可解析。学生侧三个入口一律走 `requireAllowed`。两条谓词共用 `LanguagePolicy` 的同一套解析与枚举常量，不复制第二份 | 

## 8. 迁移与兼容

1. 两新列 NULL＝不限 ⇒ 既有课程与活动行为逐字节不变，无需数据回填。
2. 已发布活动（含进行中和已关闭）的 `activity.languages` 保持 NULL＝不限；不做回填，因为回填等于替历史考试改动判据。
3. `GET /scj/activity/{id}/problems` 增加字段是**加法**，不破坏现有消费者；`/scj/submission` 的拒绝文案变化会影响断言措辞，需要同步更新 `.local` 夹具（本批新增断言直接用新文案）。
4. 上线顺序：**DDL → 后端 → 前端**。只上前端不然后端会出现"界面能选、提交照样放行"的假收紧。

## 9. 测试策略与验收门

### 9.1 JUnit（`@Tag("dev")`）

`LanguagePolicyTest` 至少 10 条，穷举 §3.2 四口径：活动覆盖课程、课程作后备、都空=取题目上限、交集为空、顺序按题目声明、未知 token 丢弃、token 全未知→空集、重复 token 去重、空白串、`want` 比 `cap` 宽时结果＝`cap`。

`LanguagePolicyServiceTest`：非编程题直接放行（不查 course）；`requireAllowed` 拒绝文案。

`ActivityLanguageLockTest`：存在 attempt 时修改被拒；无 attempt 时可改。

### 9.2 HTTP 夹具（补上 §1.4 那个没人看的门）

1. 课程要求 `c`，题目支持 `c,java`，学生用 `java` 提交 → 拒；用 `c` 提交 → 过。
2. 活动覆盖为 `java`（课程仍 `c`），题目支持 `c,java` → `java` 过、`c` 拒。
3. 发布"课程要 c + 题目只支持 java"的题目集 → 发布失败且 msg 含题名。
4. 有 attempt 后 `PUT` 改活动语言 → 拒。
5. 改课程语言后，进行中的活动仍按原有效集判（**这条专门验 L-7 固化，是本轮最容易写错也最容易被漏掉的门**）。
6. 客观题在"课程要求 c"下照常可答，不因语言规则被拒。
7. 既有 66 单测 / 173 链式 / 34 界面全绿。

### 9.3 双向变异

| 注入 | 应变红 |
|---|---|
| 有效集算成并集而非交集 | §9.2.1 + `LanguagePolicyTest` |
| 去掉"活动覆盖课程"优先级（只取课程） | §9.2.2 |
| 去掉 attempt 存在性判定 | `ActivityLanguageLockTest` |
| publish 不做固化（留 NULL 走运行时继承） | §9.2.5 **必须变红**，否则说明这条门根本没盯住 L-7 |
| 校验点仍读 `problem.languages` 而绕过服务 | §9.2.1/2 |

## 10. 实现可用性分段（并行会话接缝）

- **第一段（本会话现在就能做，全部新文件或干净文件）**：v9 DDL、`LanguagePolicy` + 10 条单测 + 变异、`LanguagePolicyService`、课程/活动实体与 Controller 字段透传、课程页与活动页 UI、教师自测侧的 `requireAllowed` 接线。
- **第二段（等 `ActivityService`、`SubmissionService`、`SampleRunService`、`student/activity/index.vue` 解冻）**：publish 的交集校验与固化写入、update 的锁定判定、三个强制点改走权威服务、学生端下拉与草稿提示。
- **共同前置**：本功能与自测通道同样受限于部署——18080 仍是 17:10 的 jar，`/scj/submission/sample/{runId}` 实测 404。第一段做完仍需在浏览器验收，须等对方重新打包重启。
