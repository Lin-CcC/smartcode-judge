# 题目集对齐与非计分自测 实现计划

> **⚠️ 本计划已部分作废（2026-10-30），照此执行会撞车。** 执行期间并行会话已落地：
> 学生「运行样例」非计分自测（`SampleRunService` + `scj:judge:sample:queue` + `kind=sample` +
> Redis 15 分钟 + 学生页按钮 + `sample_run_e2e.py` 25 条）、`common/CodeSize`、`common/JudgeRunQueue`。
> 因此 **Task 6（往提交 payload 加 `kind`/`refId` 分流）、Task 7 学生侧、Task 10（学生「编译运行」）作废**；
> Task 1 的菜单改名拆为待协调的独立迁移；自测包位置从 `submission/` 改到独立的 `org.dromara.scj.selftest`。
> 现行有效的计划是 [2026-10-30-language-restriction.md](2026-10-30-language-restriction.md)，
> 教师自测侧的对接约定见 [docs/03-计划/自测通道接缝协调.md](../../03-计划/自测通道接缝协调.md) §5–§6。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让教师在出题阶段能用参考解一键验证题目数据自洽，让学生能非计分「编译运行」样例用例，并把学生端列表改成按服务端时间窗分区的「活跃题目集」视图。

**Architecture:** 自测走一条与提交并列的**非计分执行通道**：复用同一条 Redis 队列与同一个回调地址，payload 加 `kind`/`refId` 分流，结果落三张新表（`scj_problem_solution` / `scj_selftest_run` / `scj_selftest_run_case`），不复用 `scj_submission`（其 `attempt_id`/`activity_id` 为 `NOT NULL` 且回调按 `activity_id` 取分值折算）。分区判定 `phase` 实现为不读时钟、不读库的纯函数，便于穷举边界。

**Tech Stack:** Java 17 / Spring Boot 3.5.15 / MyBatis-Plus 3.5.16 / Sa-Token 1.45.0 / JUnit 5 + Mockito（程序化 `mock()`，无 `@ExtendWith`）/ Python 判题 Worker / Vue 3.5 + Element Plus 2.13.5

**Spec:** [docs/superpowers/specs/2026-10-29-problem-set-naming-and-selftest-design.md](../specs/2026-10-29-problem-set-naming-and-selftest-design.md) —— 决策编号 S-1…S-13、接口契约、徽章口径与红线均以该文件为准，本计划只翻译为可执行步骤。

## Global Constraints

- 所有新增 JUnit 测试类必须打 `@Tag("dev")`，否则 `pom.xml:419` 的 `<groups>${profiles.active}</groups>` 会让它静默不执行（表现为 BUILD SUCCESS 但零测试）。
- 跑单测的完整命令（`-DskipTests=false` 不可省，`apps/api/pom.xml:60` 写死了 `true`）：
  `cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=XxxTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
  多类用逗号分隔，**`-Dtest="A+B"` 的 `+` 不被识别**。
- 本批**不新增任何依赖**（前端编辑器、沙箱均属后续批次）。
- 所有新增的带请求映射注解的方法必须打 `@ScjPortal`，否则既有门禁测试 `PortalAnnotationCoverageTest` 判红。
- 源码长度上限统一为 `CodeSize.MAX_SOURCE_BYTES`，且**保留既有 `getBytes()` 无字符集写法**，不改提交侧行为。
- 判题 Worker 与后端**必须同批重启**（Task 7 改了 `worker.py` 的回显）。
- 不 push、不上传任何代码/数据/截图到外部服务；commit 只在本地。
- 每条新增的断言门都要做**双向变异**：注入对应 bug 时测试由绿转红，修复后由红转绿。恒不开火的门不算门。
- 回归基线（当前读数）：链式 **173/173**、三端 **97/99 PASS + 2 GAP + 0 FAIL**、界面 **34/34**。任一任务收尾不得让这三项倒退。

## 环境事实

| 项 | 值 |
|---|---|
| 后端 | `http://127.0.0.1:18080`，源码 `apps/api/`，业务模块 `apps/api/ruoyi-modules/scj/` |
| 前端 | `http://127.0.0.1:5180`（Vite dev），源码 `apps/web/` |
| MySQL | `127.0.0.1:3307`，库 `ry-vue`，账号沿用 `apps/api/ruoyi-admin/src/main/resources/application-dev.yml` 的 `master` 数据源（勿把口令抄进任何文档或脚本） |
| Redis | `127.0.0.1:6380` |
| 判题 Worker | `python services/judge/worker.py`，环境变量 `SCJ_JUDGE_QUEUE`、`SCJ_JUDGE_CALLBACK`、`SCJ_JUDGE_TOKEN` |
| 测试账号 | `admin/admin123`、`teacher1` 与 `teacher2`/`Teacher@123`、`orgadmin01`/`OrgAdmin@123`、`student1` 与 `student2`/`Student@123` |
| 令牌刷新 | `python .local/refresh_tokens.py`（Sa-Token 空闲 2 小时过期；新增账号必须同步进它的 `ACCOUNTS`） |

## 并行会话接缝（开工前必读）

`git status` 当前显示这些文件已被另一会话改动且未提交，本计划**刻意不碰**其中任何一个：
`apps/api/ruoyi-modules/scj/.../exam/controller/ExamController.java`、`.../exam/job/ExamTimingTask.java`、`.../exam/mapper/ScjExamSeatMapper.java`、`README.md`。

**唯一交集**：本计划要改 `activity/service/ActivityService.java`（Task 5），而它此刻也在对方的未提交列表里。因此：

- [ ] **Step 0（每个任务开工前重复一次）：** 运行 `git status --short apps/api/ruoyi-modules/scj`。若 `ActivityService.java` 仍处于未提交修改状态，**停下来向用户报告并等待**，不要编辑它、更不要 `git stash`/`git checkout --` 去清掉别人的工作区。

对方占用同一台机器的 18080 与 `ry-vue` 库。跑任何端到端夹具前，先确认没有第二个会话在同时跑考试类套件（历史教训：2026-10-29 13:05 曾因对方占住 `student1` 导致断言假失败）。

## Spec 偏差

1. **`MyActivityVo` 不含 `myAttemptStatus`**（spec §5.2 列了它）。理由：学生端页面已经在 `apps/web/src/views/scj/student/activity/index.vue:347` 用 `attempts.value[row.id]` 单独加载了作答信息，后端再算一遍等于制造第二个真相源，且两者不一致时前端无从判断。Task 5 只做 `phase` 与 `problemCount`。
2. **`SelftestSweepTask` 落成独立类**（spec §4.4 已改，此处无偏差，仅提示实现时不要图省事塞进 `ExamTimingTask`）。

## 文件结构

**新建（后端）**

| 路径 | 责任 |
|---|---|
| `apps/api/sql/scj_schema_v8.sql` | 三张新表 DDL + 菜单改名迁移 |
| `.../scj/common/CodeSize.java` | 源码长度上限的唯一出处 |
| `.../scj/common/JudgeQueue.java` | 入队（含事务后提交语义）的唯一出处 |
| `.../scj/problem/domain/ScjProblemSolution.java` | 参考解实体 |
| `.../scj/problem/domain/ProblemSolutionBo.java` | 参考解入参 |
| `.../scj/problem/mapper/ScjProblemSolutionMapper.java` | 参考解 Mapper |
| `.../scj/submission/domain/ScjSelftestRun.java` | 自测执行记录实体 |
| `.../scj/submission/domain/ScjSelftestRunCase.java` | 自测逐用例结果实体 |
| `.../scj/submission/mapper/ScjSelftestRunMapper.java` | 自测记录 Mapper |
| `.../scj/submission/mapper/ScjSelftestRunCaseMapper.java` | 自测结果 Mapper |
| `.../scj/submission/domain/vo/SelftestRunVo.java` | 自测结果视图（含逐用例） |
| `.../scj/submission/domain/vo/SelftestCaseVo.java` | 逐用例行 |
| `.../scj/submission/service/SelftestService.java` | 自测发起/回调/扫描/徽章判定 |
| `.../scj/submission/controller/SelftestController.java` | 自测四个接口 |
| `.../scj/submission/job/SelftestSweepTask.java` | 超时扫描 |
| `.../scj/activity/service/ActivityPhase.java` | 分区纯函数 |
| `.../scj/activity/domain/vo/MyActivityVo.java` | 学生题目集列表视图 |

`.../` ＝ `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/`

**修改（后端）**：`SubmissionService.java`（引用 `CodeSize`/`JudgeQueue`、payload 加 `kind`/`refId`）、`JudgeCallbackController.java`（分流）、`ProblemController.java`（参考解两接口）、`ProblemService.java`（参考解读写）、`ActivityService.java`（`myActivitiesWithPhase`）、`ActivityController.java`（`/my` 返回体）。

**新建/修改（前端）**：`apps/web/src/api/scj/problem.ts`、`apps/web/src/api/scj/selftest.ts`（新建）、`apps/web/src/api/scj/types.ts`、`apps/web/src/views/scj/student/activity/index.vue`、`apps/web/src/views/scj/problem/index.vue`、`apps/web/src/views/scj/activity/index.vue`。

**修改（其它）**：`services/judge/worker.py`（回显 `kind`/`refId`）、`apps/api/sql/scj_menu.sql`（菜单名）、`.local/chain_e2e.py`、`.local/portal_e2e.py`、`.local/selftest_e2e.py`（新建）。

**测试新建**（全部放 `apps/api/ruoyi-admin/src/test/java/org/dromara/test/`）：`ActivityPhaseTest`、`CodeSizeTest`、`ProblemSolutionTest`、`SelftestStartTest`、`SelftestCallbackTest`、`SelftestBadgeTest`、`JudgeCallbackRoutingTest`。

---

### Task 1: 三张新表与菜单改名迁移

**Files:**
- Create: `apps/api/sql/scj_schema_v8.sql`
- Modify: `apps/api/sql/scj_menu.sql:51,76,86`（三行菜单名）

**Interfaces:**
- Consumes: 无
- Produces: 表 `scj_problem_solution`、`scj_selftest_run`、`scj_selftest_run_case`；`sys_menu` 中 `2115298946004492289`/`2115261130579075074`/`2115256407515947009` 的 `menu_name` 新值

- [ ] **Step 1: 写 DDL**

创建 `apps/api/sql/scj_schema_v8.sql`，内容逐字如下（审计列与既有表同构；`utf8mb4`；全部 `IF NOT EXISTS` 以便重复执行）：

```sql
-- SCJ v8：题目参考解 + 非计分自测通道 + 菜单文案对齐 PTA
-- 依据 spec: docs/superpowers/specs/2026-10-29-problem-set-naming-and-selftest-design.md §3

CREATE TABLE IF NOT EXISTS scj_problem_solution (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   VARCHAR(20)  DEFAULT '000000',
    problem_id  BIGINT       NOT NULL COMMENT '题号',
    language    VARCHAR(16)  NOT NULL COMMENT 'c/cpp/java/python，一题一语言最多一份有效记录',
    source_code MEDIUMTEXT   NOT NULL COMMENT '教师参考解',
    create_dept BIGINT       NULL,
    create_by   BIGINT       NULL,
    create_time DATETIME     NULL,
    update_by   BIGINT       NULL,
    update_time DATETIME     NULL,
    del_flag    CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_solution_problem (problem_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '题目参考解';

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
    verdict        VARCHAR(8)   NULL,
    compile_output TEXT         NULL,
    finish_at      DATETIME     NULL,
    fail_reason    VARCHAR(200) NULL,
    create_dept    BIGINT       NULL,
    create_by      BIGINT       NULL,
    create_time    DATETIME     NULL,
    update_by      BIGINT       NULL,
    update_time    DATETIME     NULL,
    del_flag       CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_problem (problem_id, create_time),
    KEY idx_scj_selftest_user (user_id, create_time),
    KEY idx_scj_selftest_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '非计分自测执行记录';

CREATE TABLE IF NOT EXISTS scj_selftest_run_case (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(20)  DEFAULT '000000',
    run_id         BIGINT       NOT NULL COMMENT '所属自测',
    case_id        BIGINT       NOT NULL,
    sort_no        INT          NOT NULL DEFAULT 1,
    sample_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT 'Y 样例 / N 隐藏（执行时快照）',
    verdict        VARCHAR(8)   NOT NULL,
    time_ms        INT          NULL,
    memory_kb      INT          NULL,
    output_excerpt VARCHAR(500) NULL,
    create_dept    BIGINT       NULL,
    create_by      BIGINT       NULL,
    create_time    DATETIME     NULL,
    update_by      BIGINT       NULL,
    update_time    DATETIME     NULL,
    del_flag       CHAR(1)      DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_scj_selftest_case_run (run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '自测逐用例结果';

-- 菜单文案：只改显示名，path 与组件路径保持不变（spec §6.1）
UPDATE sys_menu SET menu_name = '题目集概览' WHERE menu_id = 2115298946004492289;
UPDATE sys_menu SET menu_name = '我的题目集' WHERE menu_id = 2115261130579075074;
UPDATE sys_menu SET menu_name = '题目集查询' WHERE menu_id = 2115256407515947009;
```

- [ ] **Step 2: 同步改 `scj_menu.sql` 里的三行**

在 `apps/api/sql/scj_menu.sql` 中，把 `:51` 的 `'活动概览'`、`:76` 的 `'我的练习'`、`:86` 的 `'活动查询'` 分别改为 `'题目集概览'`、`'我的题目集'`、`'题目集查询'`。**只替换这一处字符串字面量**，同一行的 `menu_id`、`path`、`component` 全部保持原样。

- [ ] **Step 3: 应用到开发库**

用 `application-dev.yml` 里 `master` 数据源的账号连 3307，对 `ry-vue` 执行该脚本：

```bash
mysql -h 127.0.0.1 -P 3307 -u <用户名> -p ry-vue < apps/api/sql/scj_schema_v8.sql
```

预期：无输出、无报错。脚本幂等，可重复执行。

- [ ] **Step 4: 验证落地结果（不要只看退出码）**

```bash
mysql -h 127.0.0.1 -P 3307 -u <用户名> -p -N -B -e \
  "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA='ry-vue' AND TABLE_NAME IN ('scj_problem_solution','scj_selftest_run','scj_selftest_run_case') ORDER BY TABLE_NAME; \
   SELECT menu_id, menu_name FROM sys_menu WHERE menu_id IN (2115298946004492289,2115261130579075074,2115256407515947009);"
```

预期：恰好三行表名（`scj_problem_solution`、`scj_selftest_run`、`scj_selftest_run_case`），且三个菜单名分别为「题目集概览」「我的题目集」「题目集查询」。**少一行就是脚本没跑完，不是"大概建好了"。**

- [ ] **Step 5: 提示缓存**

`sys_menu` 被 RuoYi 缓存。改名后要让教师/学生重新登录或清 Redis 键 `global:sys_menu`（与既有 `global:sys_client` 同类），否则界面仍显旧名。记录到本任务验证笔记里。

- [ ] **Step 6: Commit**

```bash
git add apps/api/sql/scj_schema_v8.sql apps/api/sql/scj_menu.sql
git commit -m "feat(scj): v8 建参考解与自测三表，菜单文案改为题目集"
```

---

### Task 2: 源码上限与入队抽成共用组件

**Files:**
- Create: `.../scj/common/CodeSize.java`、`.../scj/common/JudgeQueue.java`
- Modify: `.../scj/submission/service/SubmissionService.java`（`:46` 常量、`:74-76` 校验、`:120-174` 入队、`:220` 重投入队）
- Test: `apps/api/ruoyi-admin/src/test/java/org/dromara/test/CodeSizeTest.java`

**Interfaces:**
- Consumes: 无
- Produces: `CodeSize.MAX_SOURCE_BYTES:int`、`CodeSize.requireWithin(String)`；`JudgeQueue.push(String payload):void`

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("源码上限：提交与自测共用同一个出处")
public class CodeSizeTest {

    @Test
    @DisplayName("恰好 64KB 放过")
    public void exactlyLimitPasses() {
        CodeSize.requireWithin("a".repeat(CodeSize.MAX_SOURCE_BYTES));
    }

    @Test
    @DisplayName("超出 64KB 拒绝，文案与原提交路径一致")
    public void overLimitRejected() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> CodeSize.requireWithin("a".repeat(CodeSize.MAX_SOURCE_BYTES + 1)));
        assertEquals("代码超过 64KB 限制", ex.getMessage());
    }
}
```

- [ ] **Step 2: 跑测试确认它失败**

`cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=CodeSizeTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
预期：编译失败，`找不到符号 CodeSize`。

- [ ] **Step 3: 写实现**

```java
package org.dromara.scj.common;

import org.dromara.common.core.exception.ServiceException;

/** 源码长度上限的唯一出处：提交与自测都要卡这条线，否则会出现"能提交不能自测"。 */
public final class CodeSize {

    public static final int MAX_SOURCE_BYTES = 64 * 1024;

    private CodeSize() {
    }

    /**
     * 刻意沿用既有的无字符集 getBytes()：与提交路径逐字节同行为。
     * 字符集统一（GBK 下 CJK 算 2 字节、UTF-8 算 3 字节）另批处理，不在本批改变既有边界。
     */
    public static void requireWithin(String sourceCode) {
        if (sourceCode.getBytes().length > MAX_SOURCE_BYTES) {
            throw new ServiceException("代码超过 64KB 限制");
        }
    }
}
```

- [ ] **Step 4: `SubmissionService` 改为引用它**

删除 `:46` 的 `private static final int MAX_SOURCE_BYTES = 64 * 1024;`，把 `:74-76` 两段替换为：

```java
        if (StringUtils.isBlank(sourceCode)) {
            throw new ServiceException("代码不能为空");
        }
        CodeSize.requireWithin(sourceCode);
```

- [ ] **Step 5: 写 `JudgeQueue`，把"事务提交后入队"收进一处**

`SubmissionService` 现有 `enqueueAfterCommit` 私有方法（`:152-168`）与 `requeueStale` 里裸 `leftPush`（`:220`）是同一语义的两份实现；自测还要第三份。抽出：

```java
package org.dromara.scj.common;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 评测队列的唯一入口。
 *
 * <p>入队必须在事务提交之后：先入队后回滚会留下指向不存在记录的孤儿任务，
 * Worker 回调 404 还会反复重试（这个坑在 SubmissionService 里已踩过一次）。
 */
@Component
@RequiredArgsConstructor
public class JudgeQueue {

    private final StringRedisTemplate redisTemplate;

    @Value("${scj.judge.queue-key:scj:judge:queue}")
    private String queueKey;

    public void push(String payload) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    redisTemplate.opsForList().leftPush(queueKey, payload);
                }
            });
        } else {
            redisTemplate.opsForList().leftPush(queueKey, payload);
        }
    }
}
```

- [ ] **Step 6: `SubmissionService` 改引用 `JudgeQueue`**

构造函数加 `private final JudgeQueue judgeQueue;`；删除 `queueKey` 字段与 `enqueueAfterCommit` 方法；`:120`、`:157`、`:220` 三处 `enqueueAfterCommit(...)`/`redisTemplate.opsForList().leftPush(queueKey, ...)` 全部改为 `judgeQueue.push(...)`；删掉不再使用的 `StringRedisTemplate` 字段与 import。

- [ ] **Step 7: 跑单测 + 复跑提交回归**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=CodeSizeTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test
python .local/chain_e2e.py     # 必须仍是 173 条全绿
```
预期：单测 PASS；链式 **173/173**。这一步是"重构没改行为"的证据，不能只看单测。

- [ ] **Step 8: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/common/ \
        apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/service/SubmissionService.java \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/CodeSizeTest.java
git commit -m "refactor(judge): 源码上限与评测入队抽为共用组件，为自测通道准备第三个调用点"
```

---

### Task 3: 题目参考解（存储 + 接口）

**Files:**
- Create: `.../problem/domain/ScjProblemSolution.java`、`.../problem/domain/ProblemSolutionBo.java`、`.../problem/mapper/ScjProblemSolutionMapper.java`
- Modify: `.../problem/service/ProblemService.java`、`.../problem/controller/ProblemController.java`
- Test: `.../test/ProblemSolutionTest.java`

**Interfaces:**
- Consumes: `ProblemService.getById(Long):ScjProblem`、`ProblemService.checkOwner(ScjProblem)`（既有）
- Produces: `ProblemService.saveSolution(Long problemId, String language, String sourceCode):void`、`ProblemService.listSolutions(Long problemId):List<ScjProblemSolution>`；`POST /scj/problem/{id}/solution`、`GET /scj/problem/{id}/solution`

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("参考解：一题一语言一份，空码即删除")
public class ProblemSolutionTest {

    private final ScjProblemMapper problemMapper = mock(ScjProblemMapper.class);
    private final ScjProblemSolutionMapper solutionMapper = mock(ScjProblemSolutionMapper.class);

    private static ScjProblem programming(String languages) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setOwnerId(1L);
        p.setStatus("published");
        p.setLanguages(languages);
        return p;
    }

    @Test
    @DisplayName("重复保存同一语言不产生第二行")
    public void saveTwiceUpdatesInPlace() {
        when(solutionMapper.selectOne(any())).thenReturn(stored(21L, "java", "旧代码"));

        new ProblemService(/* 按构造顺序传 mock，其余依赖用 mock(XxxMapper.class) */)
            .saveSolution(7L, "java", "新代码");

        ArgumentCaptor<ScjProblemSolution> saved = ArgumentCaptor.forClass(ScjProblemSolution.class);
        verify(solutionMapper).updateById(saved.capture());
        assertEquals(21L, saved.getValue().getId());
        assertEquals("新代码", saved.getValue().getSourceCode());
        verify(solutionMapper, never()).insert(any(ScjProblemSolution.class));
    }

    @Test
    @DisplayName("保存空代码视为删除该语言的参考解")
    public void blankCodeDeletes() {
        when(solutionMapper.selectOne(any())).thenReturn(stored(21L, "java", "旧代码"));
        new ProblemService(/* … */).saveSolution(7L, "java", "  ");
        verify(solutionMapper).deleteById(21L);
    }

    @Test
    @DisplayName("题目不支持的语言被拒")
    public void unsupportedLanguageRejected() {
        when(problemMapper.selectById(7L)).thenReturn(programming("python"));
        ServiceException ex = assertThrows(ServiceException.class,
            () -> new ProblemService(/* … */).saveSolution(7L, "java", "class M{}"));
        assertEquals("该题目不支持 java", ex.getMessage());
    }
}
```

> 注：`ProblemService` 构造参数顺序以文件里 `private final` 的声明顺序为准；测试实现时按实际字段补齐 mock，**不要为了让测试通过而给服务加 setter 或字段注入**。

- [ ] **Step 2: 跑测试确认失败**

`cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=ProblemSolutionTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
预期：编译失败，`找不到符号 ScjProblemSolution`。

- [ ] **Step 3: 写实体与 Mapper**

```java
package org.dromara.scj.problem.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.io.Serial;

/** 题目参考解：教师用来验证题目数据是否自洽。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("scj_problem_solution")
public class ScjProblemSolution extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long problemId;

    /** c/cpp/java/python */
    private String language;

    private String sourceCode;

    @TableLogic
    private String delFlag;
}
```

`ProblemSolutionBo`：`@Data` + `private String language; private String sourceCode;`（不加校验注解，语言合法性由服务按题目判定）。
`ScjProblemSolutionMapper extends BaseMapperPlus<ScjProblemSolution, ScjProblemSolution>`。

- [ ] **Step 4: 写服务方法**

在 `ProblemService` 增加（依赖 `ScjProblemSolutionMapper solutionMapper` 加进 `private final` 列表**末尾**，避免打乱既有构造顺序导致既有测试编译错位）：

```java
    /**
     * 保存参考解。不建数据库唯一键：逻辑删除下 (problem_id, language, del_flag) 唯一键
     * 会在反复删除后互相冲突（spec S-13），这里用"先查后写"保证一题一语言一份。
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveSolution(Long problemId, String language, String sourceCode) {
        ScjProblem problem = getById(problemId);
        checkOwner(problem);
        if (StringUtils.isBlank(language)) {
            throw new ServiceException("语言不能为空");
        }
        if (!List.of(problem.getLanguages().split(",")).contains(language)) {
            throw new ServiceException("该题目不支持 " + language);
        }
        ScjProblemSolution stored = solutionMapper.selectOne(Wrappers.lambdaQuery(ScjProblemSolution.class)
            .eq(ScjProblemSolution::getProblemId, problemId)
            .eq(ScjProblemSolution::getLanguage, language)
            .orderByAsc(ScjProblemSolution::getId)
            .last("limit 1"));
        if (StringUtils.isBlank(sourceCode)) {
            if (stored != null) {
                solutionMapper.deleteById(stored.getId());
            }
            return;
        }
        if (stored == null) {
            ScjProblemSolution insert = new ScjProblemSolution();
            insert.setProblemId(problemId);
            insert.setLanguage(language);
            insert.setSourceCode(sourceCode);
            solutionMapper.insert(insert);
        } else {
            stored.setSourceCode(sourceCode);
            solutionMapper.updateById(stored);
        }
    }

    public List<ScjProblemSolution> listSolutions(Long problemId) {
        checkOwner(getById(problemId));
        return solutionMapper.selectList(Wrappers.lambdaQuery(ScjProblemSolution.class)
            .eq(ScjProblemSolution::getProblemId, problemId)
            .orderByAsc(ScjProblemSolution::getLanguage));
    }

    /** 自测缺省取该语言参考解；没有则返回 null，由调用方决定报错文案。 */
    public String findSolutionCode(Long problemId, String language) {
        ScjProblemSolution stored = solutionMapper.selectOne(Wrappers.lambdaQuery(ScjProblemSolution.class)
            .eq(ScjProblemSolution::getProblemId, problemId)
            .eq(ScjProblemSolution::getLanguage, language)
            .orderByAsc(ScjProblemSolution::getId)
            .last("limit 1"));
        return stored == null ? null : stored.getSourceCode();
    }
```

- [ ] **Step 5: 写控制器接口**

在 `ProblemController` 追加（类级已是 `@ScjPortal({TEACHER, STUDENT})`，这两个方法必须收窄到教师）：

```java
    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目参考解", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/solution")
    public R<Void> saveSolution(@PathVariable Long id, @RequestBody ProblemSolutionBo bo) {
        problemService.saveSolution(id, bo.getLanguage(), bo.getSourceCode());
        return R.ok();
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/{id}/solution")
    public R<List<ScjProblemSolution>> listSolutions(@PathVariable Long id) {
        return R.ok(problemService.listSolutions(id));
    }
```

- [ ] **Step 6: 跑单测 + 端归属门禁**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=ProblemSolutionTest+PortalAnnotationCoverageTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test
```
预期：两个类全绿。**若 `-Dtest` 逗号写法跑出 0 个测试，说明命令写法不对，不是代码没问题。**

- [ ] **Step 7: 手工验一次真接口**（重启后端后）

```bash
python -c "
import json,urllib.request
B='http://127.0.0.1:18080'; C='e5cd7e4891bf95d1d19206ce24a7b32e'
t=json.load(open('.local/tokens.json',encoding='utf-8'))['tokens']['teacher']
r=urllib.request.Request(B+'/scj/problem/1/solution',data=json.dumps({'language':'python','sourceCode':'print(1)'}).encode(),method='POST')
r.add_header('Content-Type','application/json'); r.add_header('clientid',C); r.add_header('Authorization','Bearer '+t)
print(json.loads(urllib.request.urlopen(r).read().decode()))
"
```
预期：`{'code': 200, ...}`。若返回 403 `scj:problem:edit` 权限不足，说明测试教师角色没这条权限点——记下并补权限，不要靠放宽注解绕过。

- [ ] **Step 8: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/problem/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/ProblemSolutionTest.java
git commit -m "feat(problem): 题目参考解存储与接口"
```

---

### Task 4: `ActivityPhase` 纯函数

**Files:**
- Create: `.../scj/activity/service/ActivityPhase.java`
- Test: `.../test/ActivityPhaseTest.java`

**Interfaces:**
- Consumes: 无（不读时钟、不读库）
- Produces: `enum ActivityPhase { UPCOMING, ACTIVE, CLOSED }` + `static ActivityPhase of(Date startAt, Date endAt, String status, Date now)`

- [ ] **Step 1: 写失败测试（八条边界穷举）**

```java
@Tag("dev")
@DisplayName("学生端题目集分区：phase 只由服务端时间窗与状态决定")
public class ActivityPhaseTest {

    private static Date at(String local) {
        return Date.from(LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant());
    }

    private static final Date S = at("2026-06-01T00:00:00");
    private static final Date E = at("2026-06-30T00:00:00");

    @Test
    @DisplayName("教师手动关闭优先于时间窗")
    public void closedStatusWins() {
        assertEquals(ActivityPhase.CLOSED, ActivityPhase.of(S, at("2099-01-01T00:00:00"), "closed", at("2026-06-15T00:00:00")));
    }

    @Test
    @DisplayName("早于开始算未开始")
    public void beforeStartIsUpcoming() {
        assertEquals(ActivityPhase.UPCOMING, ActivityPhase.of(S, E, "published", at("2026-05-31T23:59:59")));
    }

    @Test
    @DisplayName("恰好等于开始时刻算进行中")
    public void startBoundaryIsActive() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(S, E, "published", S));
    }

    @Test
    @DisplayName("恰好等于结束时刻仍算进行中（与提交侧 now.after(endAt) 同口径）")
    public void endBoundaryIsActive() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(S, E, "published", E));
    }

    @Test
    @DisplayName("晚于结束时刻算已结束")
    public void afterEndIsClosed() {
        assertEquals(ActivityPhase.CLOSED, ActivityPhase.of(S, E, "published", at("2026-06-30T00:00:01")));
    }

    @Test
    @DisplayName("无开始时间＝发布即开始")
    public void nullStartMeansStarted() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(null, E, "published", at("2026-06-15T00:00:00")));
    }

    @Test
    @DisplayName("无结束时间＝不过期")
    public void nullEndNeverExpires() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(S, null, "published", at("2099-01-01T00:00:00")));
    }

    @Test
    @DisplayName("两端皆空算进行中")
    public void bothNullActive() {
        assertEquals(ActivityPhase.ACTIVE, ActivityPhase.of(null, null, "published", at("2026-06-15T00:00:00")));
    }
}
```

- [ ] **Step 2: 跑测试确认失败** → 编译失败 `找不到符号 ActivityPhase`。

- [ ] **Step 3: 写实现**

```java
package org.dromara.scj.activity.service;

import java.util.Date;

/**
 * 学生端"活跃题目集"分区。
 *
 * <p>刻意做成不读时钟、不读库的纯函数：分区错一次就会让学生整晚找不到该交的作业，
 * 所以四种边界（手动关闭、恰好开始、恰好结束、时间为空）必须能被逐个钉死。
 */
public enum ActivityPhase {

    UPCOMING, ACTIVE, CLOSED;

    public static ActivityPhase of(Date startAt, Date endAt, String status, Date now) {
        if ("closed".equals(status)) {
            return CLOSED;
        }
        if (startAt != null && now.before(startAt)) {
            return UPCOMING;
        }
        if (endAt != null && now.after(endAt)) {
            return CLOSED;
        }
        return ACTIVE;
    }
}
```

- [ ] **Step 4: 跑测试确认通过**（预期 8/8）

- [ ] **Step 5: 变异验证**

把 `now.before(startAt)` 改成 `!now.after(startAt)`（即边界含义翻转），跑测试 → 必须变红；改回 → 变绿。再删掉 `"closed".equals(status)` 首行 → `closedStatusWins` 必须变红。**两次变异都要记录结果，不接受"我改了应该会红"。**

- [ ] **Step 6: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/activity/service/ActivityPhase.java \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/ActivityPhaseTest.java
git commit -m "feat(activity): 学生端题目集分区纯函数与边界穷举"
```

---

### Task 5: `myActivities` 返回带 phase 的列表

**开工前**：执行 Step 0 接缝检查（见上文）。`ActivityService.java` 处于他人未提交状态时**不得动手**。

**Files:**
- Create: `.../scj/activity/domain/vo/MyActivityVo.java`
- Modify: `.../scj/activity/service/ActivityService.java`（`:84-99` 附近增方法，**不改** `myActivities()` 本体）、`.../scj/activity/controller/ActivityController.java`（`/my` 方法）
- Test: `.../test/ActivityPhaseTest.java`（复用，新增两条集成断言）

**Interfaces:**
- Consumes: `ActivityService.myActivities():List<ScjActivity>`（既有）、`ActivityPhase.of(...)`、`ScjActivityProblemMapper`
- Produces: `ActivityService.myActivitiesWithPhase():List<MyActivityVo>`；`GET /scj/activity/my` 返回体改为 `MyActivityVo[]`

- [ ] **Step 1: 写 VO**

```java
package org.dromara.scj.activity.domain.vo;

import lombok.Data;

import java.util.Date;

/**
 * 学生端题目集列表行。
 *
 * <p>不再直接吐 ScjActivity 实体：实体带 ownerId/createDept/delFlag，学生不该看到这些。
 */
@Data
public class MyActivityVo {

    private Long id;
    private String title;
    /** practice / homework / exam */
    private String kind;
    private Long courseId;
    private Long classId;
    private Date startAt;
    private Date endAt;
    private Integer durationMin;
    private String status;
    /** upcoming / active / closed，由服务端时钟算出 */
    private String phase;
    private Integer problemCount;
}
```

- [ ] **Step 2: 写失败测试**（放在 `ActivityPhaseTest` 里，用 mock 服务）

```java
    @Test
    @DisplayName("列表按 phase 排序且进行中在前")
    public void ordersActiveFirst() {
        // 三个活动：已结束 / 未开始 / 进行中，构造 mock 返回后调 myActivitiesWithPhase()
        // 断言返回的 phase 序列为 active, upcoming, closed
    }

    @Test
    @DisplayName("题数用一次分组查询算出，不逐条查")
    public void countsProblemsInOneQuery() {
        // verify(activityProblemMapper, times(1)).selectMaps(any())
        // verify(activityProblemMapper, never()).selectCount(any())
    }
```

> 这两个测试的构造代码实现时按 `ActivityService` 的实际 `private final` 顺序传 mock；断言内容（顺序、只查一次）不得放宽。

- [ ] **Step 3: 跑测试确认失败** → `找不到符号 MyActivityVo` / `myActivitiesWithPhase`。

- [ ] **Step 4: 写服务方法**

```java
    private static final Map<String, Integer> PHASE_ORDER =
        Map.of("active", 0, "upcoming", 1, "closed", 2);

    /** 学生端列表：带服务端算出的分区与题数，进行中优先、未开始次之、已结束沉底。 */
    public List<MyActivityVo> myActivitiesWithPhase() {
        List<ScjActivity> rows = myActivities();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(ScjActivity::getId).toList();
        Map<Long, Integer> counts = new HashMap<>();
        for (Map<String, Object> row : activityProblemMapper.selectMaps(Wrappers.<ScjActivityProblem>query()
            .select("activity_id AS activityId", "COUNT(*) AS cnt")
            .in("activity_id", ids)
            .groupBy("activity_id"))) {
            counts.put(Long.valueOf(String.valueOf(row.get("activityId"))),
                Integer.valueOf(String.valueOf(row.get("cnt"))));
        }
        Date now = new Date();
        List<MyActivityVo> result = new ArrayList<>();
        for (ScjActivity activity : rows) {
            MyActivityVo vo = new MyActivityVo();
            vo.setId(activity.getId());
            vo.setTitle(activity.getTitle());
            vo.setKind(activity.getKind());
            vo.setCourseId(activity.getCourseId());
            vo.setClassId(activity.getClassId());
            vo.setStartAt(activity.getStartAt());
            vo.setEndAt(activity.getEndAt());
            vo.setDurationMin(activity.getDurationMin());
            vo.setStatus(activity.getStatus());
            vo.setPhase(ActivityPhase.of(activity.getStartAt(), activity.getEndAt(),
                activity.getStatus(), now).name().toLowerCase());
            vo.setProblemCount(counts.getOrDefault(activity.getId(), 0));
            result.add(vo);
        }
        result.sort(Comparator.comparingInt((MyActivityVo v) -> PHASE_ORDER.getOrDefault(v.getPhase(), 3))
            .thenComparing(MyActivityVo::getStartAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }
```

- [ ] **Step 5: 改控制器**

`ActivityController.my()`（`@ScjPortal({Portal.STUDENT})` 保持不变）改为一行：

```java
    @ScjPortal({Portal.STUDENT})
    @GetMapping("/my")
    public R<List<MyActivityVo>> my() {
        return R.ok(activityService.myActivitiesWithPhase());
    }
```

- [ ] **Step 6: 跑测试 + 全量回归**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=ActivityPhaseTest,PortalAnnotationCoverageTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test
python .local/chain_e2e.py && python .local/portal_e2e.py
```
预期：JUnit 全绿；链式 173/173；三端 97/99。**若三端夹具里有断言依赖 `/scj/activity/my` 的返回字段名（`title/kind/startAt/endAt/status` 都保留了），不应变红；变红就逐条看是哪条断言、别改断言迁就实现。**

- [ ] **Step 7: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/activity/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/ActivityPhaseTest.java
git commit -m "feat(activity): 学生端题目集列表返回服务端算出的 phase 与题数"
```

---

### Task 6: 判题通道加 `kind`/`refId` 分流（含 Worker 与后端同批重启）

**Files:**
- Modify: `.../submission/service/SubmissionService.java`（`buildPayload`）、`.../submission/controller/JudgeCallbackController.java`
- Modify: `services/judge/worker.py`（`:203-250` 回显）
- Test: `.../test/JudgeCallbackRoutingTest.java`

**Interfaces:**
- Consumes: 无新依赖
- Produces: payload 与回调 body 都含 `kind`（`submit|selftest`）与 `refId`；`SelftestService.handleCallback(String token, Map<String,Object> body)` 签名（Task 7 实现）

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("回调分流：kind 决定进自测还是提交，缺省必须走提交")
public class JudgeCallbackRoutingTest {

    private final SubmissionService submissionService = mock(SubmissionService.class);
    private final SelftestService selftestService = mock(SelftestService.class);
    private final JudgeCallbackController controller =
        new JudgeCallbackController(submissionService, selftestService);

    @Test
    @DisplayName("kind=selftest 走自测分支")
    public void routesSelftest() {
        controller.callback("tok", new HashMap<>(Map.of("kind", "selftest", "refId", 9L)));
        verify(selftestService).handleCallback("tok", Map.of("kind", "selftest", "refId", 9L));
        verify(submissionService, never()).handleCallback(any(), any());
    }

    @Test
    @DisplayName("缺 kind 的在飞旧任务必须仍走提交分支")
    public void defaultsToSubmit() {
        controller.callback("tok", new HashMap<>(Map.of("submissionId", 5L, "verdict", "AC")));
        verify(submissionService).handleCallback("tok", Map.of("submissionId", 5L, "verdict", "AC"));
        verify(selftestService, never()).handleCallback(any(), any());
    }
}
```

- [ ] **Step 2: 跑测试确认失败** → 编译失败（`JudgeCallbackController` 现在只有一个构造参数）。

- [ ] **Step 3: 先建 `SelftestService` 空壳**

为让本任务可编译，创建 `SelftestService`，只含：

```java
@Service
@RequiredArgsConstructor
public class SelftestService {
    public void handleCallback(String token, Map<String, Object> body) {
        throw new UnsupportedOperationException("Task 7 实现");
    }
}
```

- [ ] **Step 4: 改回调控制器为分流器**

```java
    @PostMapping("/callback")
    public R<Void> callback(@RequestHeader(value = "X-SCJ-Judge-Token", required = false) String token,
                            @RequestBody Map<String, Object> body) {
        if ("selftest".equals(body.get("kind"))) {
            selftestService.handleCallback(token, body);
        } else {
            // kind 缺失一律按提交处理：队列里可能还有升级前入队的在飞任务
            submissionService.handleCallback(token, body);
        }
        return R.ok();
    }
```
字段改为 `private final SubmissionService submissionService; private final SelftestService selftestService;`。

- [ ] **Step 5: `buildPayload` 加两个键**

在 `payload.put("submissionId", submissionId)` 之后加：

```java
        payload.put("kind", "submit");
        payload.put("refId", submissionId);
```

- [ ] **Step 6: Worker 回显（改动最小化）**

`services/judge/worker.py` 的 `execute()` 两个 return 各加两键。CE 早退分支（`:220-228`）改为：

```python
            return {
                "submissionId": submission_id,
                "kind": payload.get("kind", "submit"),
                "refId": payload.get("refId", submission_id),
                "verdict": "CE",
                "compileOutput": compile_error,
                "cases": [...],
            }
```

正常汇总分支（`:249`）改为：

```python
        return {
            "submissionId": submission_id,
            "kind": payload.get("kind", "submit"),
            "refId": payload.get("refId", submission_id),
            "verdict": worst,
            "compileOutput": "",
            "cases": results,
        }
```

- [ ] **Step 7: 验证 Worker 自测仍然可用**

```bash
python services/judge/worker.py --self-test
```
预期：打印 A+B 样例的评测结果 JSON（`verdict` 为 `AC`）。这条命令不连 Redis、不入队，只验 `execute()` 没被我改坏。

- [ ] **Step 8: 跑单测 + 提交回归**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=JudgeCallbackRoutingTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test
python .local/chain_e2e.py
```
预期：JUnit 2/2；链式 **173/173**（说明提交侧端到端仍然通）。

- [ ] **Step 9: 变异验证**

把控制器里 `"selftest".equals(body.get("kind"))` 改成 `true`，跑 `JudgeCallbackRoutingTest` → `defaultsToSubmit` 必须变红；改回 → 变绿。

- [ ] **Step 10: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/JudgeCallbackRoutingTest.java \
        services/judge/worker.py
git commit -m "feat(judge): 评测 payload 与回调按 kind 分流，为自测通道开路"
```

---

### Task 7: 自测发起与回调落库

**Files:**
- Create: `.../submission/domain/ScjSelftestRun.java`、`ScjSelftestRunCase.java`、两个 Mapper、`vo/SelftestRunVo.java`、`vo/SelftestCaseVo.java`、`domain/SelftestBo.java`
- Modify: `.../submission/service/SelftestService.java`（把 Task 6 的空壳填实）
- Test: `.../test/SelftestStartTest.java`、`.../test/SelftestCallbackTest.java`

**Interfaces:**
- Consumes: `JudgeQueue.push(String)`、`ProblemService.getById/listCases/listSampleCases/findSolutionCode/checkOwner`、`UserRateGuard.require(String,int,int)`、`CodeSize.requireWithin(String)`
- Produces:
  - `SelftestService.startByStudent(Long problemId, String language, String sourceCode): Long`
  - `SelftestService.startByTeacher(Long problemId, String language, String sourceCodeOrNull): Long`
  - `SelftestService.handleCallback(String token, Map<String,Object> body): void`
  - `SelftestService.detailForViewer(Long runId): SelftestRunVo`
  - `SelftestRunVo` 字段：`id, problemId, actorRole, caseScope, language, status, verdict, compileOutput, failReason, caseTotal, cases:List<SelftestCaseVo>`
  - `SelftestCaseVo` 字段：`sortNo, sampleFlag, verdict, timeMs, memoryKb, outputExcerpt`
  - `POST /scj/problem/{id}/selftest`、`POST /scj/problem/{id}/selftest/run`、`GET /scj/selftest/{runId}`

- [ ] **Step 1: 写失败测试（发起侧五条，一条都不能省）**

```java
@Tag("dev")
@DisplayName("自测发起：学生只跑样例、不占提交额度、考试期间禁用")
public class SelftestStartTest {

    @Test
    @DisplayName("学生路径 case_scope 恒为 sample，即使请求里传了 all")
    public void studentScopeIsForced() {
        service.startByStudent(7L, "python", "print(1)");
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(judgeQueue).push(payload.capture());
        JsonNode sent = JsonUtil.parse(payload.getValue());   // 用 hutool JSONUtil 亦可
        assertEquals("selftest", sent.get("kind").asText());
        assertEquals("sample", sent.get("caseScope").asText());
        assertEquals(2, sent.get("cases").size());            // 该题只有 2 个样例用例
    }

    @Test
    @DisplayName("限流走 selftest 独立额度，不是 submit")
    public void usesOwnRateScope() {
        service.startByStudent(7L, "python", "print(1)");
        verify(rateGuard).require("selftest", 20, 60);
        verify(rateGuard, never()).require(eq("submit"), anyInt(), anyInt());
    }

    @Test
    @DisplayName("无样例用例时拒绝")
    public void rejectsWhenNoSample() {
        when(problemService.listSampleCases(7L)).thenReturn(List.of());
        assertMessage("该题没有公开样例，无法编译运行", () -> service.startByStudent(7L, "python", "x"));
    }

    @Test
    @DisplayName("该题在已开放的考试里时，学生不得自测")
    public void blockedDuringExam() {
        when(activityMapper.selectOne(any())).thenReturn(exam("published", past, future));
        assertMessage("考试期间不可使用编译运行，请直接提交", () -> service.startByStudent(7L, "python", "x"));
        verify(judgeQueue, never()).push(any());
    }

    @Test
    @DisplayName("教师未传源码时取该语言参考解；无参考解则报指定文案")
    public void teacherFallsBackToSolution() {
        when(problemService.findSolutionCode(7L, "java")).thenReturn("class M{}");
        service.startByTeacher(7L, "java", null);
        // 断言 payload 的 sourceCode 是参考解、caseScope 是 all

        when(problemService.findSolutionCode(8L, "java")).thenReturn(null);
        assertMessage("请先保存该语言的参考解", () -> service.startByTeacher(8L, "java", null));
    }
}
```

- [ ] **Step 2: 跑测试确认失败** → `找不到符号 ScjSelftestRun`。

- [ ] **Step 3: 写实体/Mapper/VO/Bo**

实体照 `ScjProblemCase` 的写法（`@Data`、`@EqualsAndHashCode(callSuper = true)`、`@TableName`、`extends BaseEntity`、`@TableId(type = IdType.AUTO)`、`@TableLogic delFlag`），字段与 §Task1 DDL 列一一对应：

- `ScjSelftestRun`：`id, problemId, userId, actorRole, caseScope, language, sourceCode, caseTotal, status, verdict, compileOutput, finishAt(Date), failReason`
- `ScjSelftestRunCase`：`id, runId, caseId, sortNo, sampleFlag, verdict, timeMs, memoryKb, outputExcerpt`
- Mapper：`extends BaseMapperPlus<实体, 实体>`，两个都不加自定义方法。
- `SelftestBo`：`language`, `sourceCode`。
- `SelftestCaseVo` / `SelftestRunVo`：字段照上面的 Interfaces。

- [ ] **Step 4: 填实现**

`SelftestService` 的依赖（顺序即构造顺序，测试要照它传）：
`ScjSelftestRunMapper runMapper, ScjSelftestRunCaseMapper runCaseMapper, ProblemService problemService, ScjActivityProblemMapper activityProblemMapper, ScjActivityMapper activityMapper, UserRateGuard rateGuard, JudgeQueue judgeQueue`；
外加 `@Value("${scj.judge.callback-token:}") private String callbackToken;`。

```java
    static final String SCOPE_SAMPLE = "sample";
    static final String SCOPE_ALL = "all";

    @Transactional(rollbackFor = Exception.class)
    public Long startByStudent(Long problemId, String language, String sourceCode) {
        requireSource(sourceCode);
        rateGuard.require("selftest", 20, 60);
        requirePublished(problemId, language);
        if (activeExamOf(problemId) != null) {
            throw new ServiceException("考试期间不可使用编译运行，请直接提交");
        }
        List<ScjProblemCase> cases = problemService.listSampleCases(problemId);
        if (cases.isEmpty()) {
            throw new ServiceException("该题没有公开样例，无法编译运行");
        }
        return enqueue(problemId, "student", SCOPE_SAMPLE, language, sourceCode, cases);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long startByTeacher(Long problemId, String language, String sourceCode) {
        requirePublished(problemId, language);
        problemService.checkOwner(problemService.getById(problemId));
        rateGuard.require("selftest-teacher", 10, 60);
        String code = sourceCode;
        if (StringUtils.isBlank(code)) {
            code = problemService.findSolutionCode(problemId, language);
            if (StringUtils.isBlank(code)) {
                throw new ServiceException("请先保存该语言的参考解");
            }
        }
        requireSource(code);
        List<ScjProblemCase> cases = problemService.listCases(problemId);
        if (cases.isEmpty()) {
            throw new ServiceException("题目没有测试用例，暂不能自测");
        }
        return enqueue(problemId, "teacher", SCOPE_ALL, language, code, cases);
    }

    private void requireSource(String sourceCode) {
        if (StringUtils.isBlank(sourceCode)) {
            throw new ServiceException("代码不能为空");
        }
        CodeSize.requireWithin(sourceCode);
    }

    private void requirePublished(Long problemId, String language) {
        ScjProblem problem = problemService.getById(problemId);
        if (!"published".equals(problem.getStatus())) {
            throw new ServiceException("题目未发布，不能自测");
        }
        if (StringUtils.isNotBlank(language) && !List.of(problem.getLanguages().split(",")).contains(language)) {
            throw new ServiceException("该题目不支持 " + language);
        }
    }

    /**
     * 该题是否正躺在一场"已发布且此刻在时间窗内"的考试里。
     *
     * <p>粗化口径（spec §4.2）：学生是否真在那场考试里不判断，因为自测入参只有 problemId，
     * 没有 attempt。代价是不参加该考试的学生也会被拒，本批接受。
     */
    private ScjActivity activeExamOf(Long problemId) {
        List<Long> activityIds = activityProblemMapper.selectList(Wrappers.lambdaQuery(ScjActivityProblem.class)
                .eq(ScjActivityProblem::getProblemId, problemId))
            .stream().map(ScjActivityProblem::getActivityId).distinct().toList();
        if (activityIds.isEmpty()) {
            return null;
        }
        Date now = new Date();
        return activityMapper.selectOne(Wrappers.lambdaQuery(ScjActivity.class)
            .in(ScjActivity::getId, activityIds)
            .eq(ScjActivity::getKind, "exam")
            .eq(ScjActivity::getStatus, "published")
            .le(ScjActivity::getStartAt, now)
            .ge(ScjActivity::getEndAt, now)
            .last("limit 1"));
    }

    private Long enqueue(Long problemId, String actorRole, String caseScope,
                         String language, String sourceCode, List<ScjProblemCase> cases) {
        ScjSelftestRun run = new ScjSelftestRun();
        run.setProblemId(problemId);
        run.setUserId(LoginHelper.getUserId());
        run.setActorRole(actorRole);
        run.setCaseScope(caseScope);
        run.setLanguage(language);
        run.setSourceCode(sourceCode);
        run.setCaseTotal(cases.size());
        run.setStatus("queued");
        runMapper.insert(run);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", "selftest");
        payload.put("refId", run.getId());
        payload.put("language", language);
        payload.put("sourceCode", sourceCode);
        ScjProblem problem = problemService.getById(problemId);
        payload.put("timeLimitMs", problem.getTimeLimitMs());
        payload.put("memoryLimitMb", problem.getMemoryLimitMb());
        List<Map<String, Object>> casePayload = new ArrayList<>();
        for (ScjProblemCase item : cases) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", item.getId());
            row.put("input", item.getInputData() == null ? "" : item.getInputData());
            row.put("expected", item.getExpectedOutput());
            row.put("score", item.getScore());
            casePayload.add(row);
        }
        payload.put("cases", casePayload);
        judgeQueue.push(JSONUtil.toJsonStr(payload));
        return run.getId();
    }
```

> `buildPayload` 的 case 键名（`id/input/expected/score`）与提交侧**必须逐字一致**，Worker 只认这几个键。

- [ ] **Step 5: 写回调**

```java
    /** 状态机：queued → running → finished；异常路径由扫描任务标 failed。 */
    public void handleCallback(String token, Map<String, Object> body) {
        if (StringUtils.isBlank(callbackToken) || !callbackToken.equals(token)) {
            throw new ServiceException("评测回调令牌无效");
        }
        Long runId = Long.valueOf(String.valueOf(body.get("refId")));
        int claimed = runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getId, runId)
            .eq(ScjSelftestRun::getStatus, "queued")
            .set(ScjSelftestRun::getStatus, "running"));
        if (claimed == 0) {
            return;
        }
        if (StringUtils.isNotBlank(str(body.get("compileOutput")))) {
            runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
                .eq(ScjSelftestRun::getId, runId)
                .set(ScjSelftestRun::getCompileOutput, str(body.get("compileOutput"))));
        }
        for (Map<String, Object> item : caseRows(body)) {
            ScjSelftestRunCase row = new ScjSelftestRunCase();
            row.setRunId(runId);
            row.setCaseId(Long.valueOf(String.valueOf(item.get("caseId"))));
            row.setVerdict(String.valueOf(item.get("verdict")));
            row.setTimeMs(intOr(item.get("timeMs"), 0));
            row.setMemoryKb(intOr(item.get("memoryKb"), 0));
            row.setOutputExcerpt(abbrev(str(item.get("output"))));
            ScjProblemCase stored = findCase(row.getCaseId());
            row.setSortNo(stored == null ? 1 : stored.getSortNo());
            row.setSampleFlag(stored == null ? "N" : stored.getSampleFlag());
            runCaseMapper.insert(row);
        }
        runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getId, runId)
            .eq(ScjSelftestRun::getStatus, "running")
            .set(ScjSelftestRun::getStatus, "finished")
            .set(ScjSelftestRun::getVerdict, str(body.get("verdict")))
            .set(ScjSelftestRun::getFinishAt, new Date()));
    }
```

`findCase` 用 `ScjProblemCaseMapper`（若 `SelftestService` 里没有该依赖，把它加进 `private final` 末尾，同步更新测试构造）；`abbrev` 截 500 字符；`caseRows` 把 `body.get("cases")` 安全转成 `List<Map<String,Object>>`（与 `SubmissionService:403` 同样的强转方式）。

- [ ] **Step 6: 写重复回调测试**

```java
@Tag("dev")
@DisplayName("自测回调：重复回调只认第一次，状态不得绕过 running")
public class SelftestCallbackTest {

    @Test
    @DisplayName("第二次回调不产生第二批逐用例结果")
    public void duplicateCallbackIgnored() {
        when(runMapper.update(any(), any())).thenReturn(1, 1, 0);   // 认领成功→写 finished→第二次认领失败
        service.handleCallback("tok", callbackBody());
        int firstBatch = insertCount();
        service.handleCallback("tok", callbackBody());
        assertEquals(firstBatch, insertCount());
    }

    @Test
    @DisplayName("令牌不对直接拒")
    public void badTokenRejected() {
        assertMessage("评测回调令牌无效", () -> service.handleCallback("wrong", callbackBody()));
    }
}
```

- [ ] **Step 7: 跑测试 + 变异验证**

`cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=SelftestStartTest,SelftestCallbackTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
预期全绿。变异：把 `startByStudent` 里的 `SCOPE_SAMPLE` 换成 `SCOPE_ALL` → `studentScopeIsForced` 必须变红（**这条是本批最要紧的门，它防的是学生借自测把隐藏用例一条条试出来**）。把 `activeExamOf` 调用删掉 → `blockedDuringExam` 变红。逐个验，改回。

- [ ] **Step 8: 写控制器**

`SelftestController`：

```java
@Validated
@SaCheckLogin
@RestController
@RequiredArgsConstructor
public class SelftestController {

    private final SelftestService selftestService;

    @ScjPortal({Portal.STUDENT})
    @PostMapping("/scj/problem/{id}/selftest/run")
    public R<Long> runByStudent(@PathVariable Long id, @RequestBody SelftestBo bo) {
        return R.ok(selftestService.startByStudent(id, bo.getLanguage(), bo.getSourceCode()));
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @PostMapping("/scj/problem/{id}/selftest")
    public R<Long> runByTeacher(@PathVariable Long id, @RequestBody SelftestBo bo) {
        return R.ok(selftestService.startByTeacher(id, bo.getLanguage(), bo.getSourceCode()));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/scj/selftest/{runId}")
    public R<SelftestRunVo> detail(@PathVariable Long runId) {
        return R.ok(selftestService.detailForViewer(runId));
    }
}
```

- [ ] **Step 9: `detailForViewer` 的收窄**

```java
    /** 学生只看自己发起的 run，且结果里不出现隐藏用例、不出现题内真实序号。 */
    public SelftestRunVo detailForViewer(Long runId) {
        ScjSelftestRun run = getRun(runId);
        if (!run.getUserId().equals(LoginHelper.getUserId()) && !LoginHelper.isSuperAdmin()) {
            throw new ServiceException("无权查看该自测记录");
        }
        SelftestRunVo vo = toVo(run);
        List<SelftestCaseVo> rows = vo.getCases();
        if ("student".equals(run.getActorRole())) {
            rows = rows.stream().filter(c -> "Y".equals(c.getSampleFlag())).toList();
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).setSortNo(i + 1);
                rows.get(i).setSampleFlag(null);
            }
        }
        vo.setCases(rows);
        return vo;
    }
```

> 注意：过滤后的 list 若是 `stream().toList()` 的不可变列表，`setSortNo` 仍可行（改的是元素不是列表），但**不得对 `rows` 本身 add/remove**。

- [ ] **Step 10: 跑门禁 + 回归 + Commit**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=SelftestStartTest,SelftestCallbackTest,PortalAnnotationCoverageTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test
python .local/chain_e2e.py
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/SelftestStartTest.java \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/SelftestCallbackTest.java
git commit -m "feat(selftest): 非计分自测发起与回调落库，学生只跑样例用例"
```

---

### Task 8: 「自检通过」判定（必须会过期）

**Files:**
- Modify: `.../submission/service/SelftestService.java`（新增 `latestTeacherRun`、`hasPassedSinceChange`）
- Modify: `.../submission/controller/SelftestController.java`（`GET /scj/problem/{id}/selftest/latest`）
- Test: `.../test/SelftestBadgeTest.java`

**Interfaces:**
- Consumes: `ProblemService.getById`、`ProblemService.listCases`
- Produces: `SelftestService.hasPassedSinceChange(Long problemId): boolean`、`SelftestService.latestTeacherRun(Long problemId): SelftestRunVo`（可为 `null`）

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("自检通过徽章：只认晚于题目最后一次变更的全 AC 自测")
public class SelftestBadgeTest {

    @Test
    @DisplayName("AC 之后改了期望输出，徽章必须灭")
    public void changeAfterPassInvalidatesBadge() {
        when(runMapper.selectOne(any())).thenReturn(passedRun(at("2026-06-01T10:00:00")));
        when(problemService.getById(7L)).thenReturn(problemWithUpdate(at("2026-06-02T09:00:00")));
        when(problemService.listCases(7L)).thenReturn(List.of(caseWithUpdate(at("2026-06-01T08:00:00"))));
        assertFalse(service.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("AC 自测晚于所有变更，徽章亮")
    public void passAfterChangeShowsBadge() {
        when(runMapper.selectOne(any())).thenReturn(passedRun(at("2026-06-05T10:00:00")));
        when(problemService.getById(7L)).thenReturn(problemWithUpdate(at("2026-06-02T09:00:00")));
        when(problemService.listCases(7L)).thenReturn(List.of(caseWithUpdate(at("2026-06-01T08:00:00"))));
        assertTrue(service.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("题面与用例都没有变更时间（历史数据）时按未自检处理")
    public void missingChangeTimeMeansNotVerified() {
        when(runMapper.selectOne(any())).thenReturn(passedRun(at("2026-06-05T10:00:00")));
        when(problemService.getById(7L)).thenReturn(problemWithUpdate(null));
        when(problemService.listCases(7L)).thenReturn(List.of(caseWithUpdate(null)));
        assertFalse(service.hasPassedSinceChange(7L));
    }

    @Test
    @DisplayName("样例过但隐藏点 WA：不算通过")
    public void waOnHiddenNotPassed() {
        when(runMapper.selectOne(any())).thenReturn(null);   // 没有 AC 的教师 run
        assertFalse(service.hasPassedSinceChange(7L));
    }
}
```

- [ ] **Step 2: 跑测试确认失败** → 找不到 `hasPassedSinceChange`。

- [ ] **Step 3: 写实现**

```java
    /**
     * 徽章口径：存在一次教师全量自测 AC，且它晚于"题面或用例的最后一次变更"。
     *
     * <p>后半句是关键。只看"历史上有没有 AC 过"，老师改完期望输出徽章仍绿，
     * 等于拿过期证据给当前状态背书。变更时间两边皆空时判未自检。
     */
    public boolean hasPassedSinceChange(Long problemId) {
        Date changedAt = lastChangedAt(problemId);
        if (changedAt == null) {
            return false;
        }
        ScjSelftestRun run = runMapper.selectOne(Wrappers.lambdaQuery(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getProblemId, problemId)
            .eq(ScjSelftestRun::getActorRole, "teacher")
            .eq(ScjSelftestRun::getCaseScope, SCOPE_ALL)
            .eq(ScjSelftestRun::getStatus, "finished")
            .eq(ScjSelftestRun::getVerdict, "AC")
            .gt(ScjSelftestRun::getCreateTime, changedAt)
            .orderByDesc(ScjSelftestRun::getCreateTime)
            .last("limit 1"));
        return run != null;
    }

    private Date lastChangedAt(Long problemId) {
        Date latest = problemService.getById(problemId).getUpdateTime();
        for (ScjProblemCase item : problemService.listCases(problemId)) {
            if (item.getUpdateTime() != null
                && (latest == null || item.getUpdateTime().after(latest))) {
                latest = item.getUpdateTime();
            }
        }
        return latest;
    }

    /** 出题页回看：最近一次教师自测（不论结果），没有则返回 null。 */
    public SelftestRunVo latestTeacherRun(Long problemId) {
        problemService.checkOwner(problemService.getById(problemId));
        ScjSelftestRun run = runMapper.selectOne(Wrappers.lambdaQuery(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getProblemId, problemId)
            .eq(ScjSelftestRun::getActorRole, "teacher")
            .orderByDesc(ScjSelftestRun::getCreateTime)
            .last("limit 1"));
        return run == null ? null : detailById(run.getId());
    }
```

- [ ] **Step 4: 加控制器接口**

```java
    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/scj/problem/{id}/selftest/latest")
    public R<Map<String, Object>> latest(@PathVariable Long id) {
        SelftestRunVo run = selftestService.latestTeacherRun(id);
        return R.ok(Map.of("run", run == null ? "" : run,
            "passed", selftestService.hasPassedSinceChange(id)));
    }
```

> `Map.of` 不接受 `null` 值，所以 run 为空时塞空串占位——实现时改为 `new LinkedHashMap<>()` 并 `put("run", run)`，让 `null` 正常序列化。**这一条必须按后者写，别照抄这里的占位写法。**

- [ ] **Step 5: 跑测试 + 变异验证**

变异：删掉 `.gt(ScjSelftestRun::getCreateTime, changedAt)` → `changeAfterPassInvalidatesBadge` 必须变红；把 `changedAt == null` 分支改成 `return true` → `missingChangeTimeMeansNotVerified` 变红。两处都要实测并记录。

- [ ] **Step 6: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/SelftestBadgeTest.java
git commit -m "feat(selftest): 自检通过徽章按变更时间过期，拒绝用过期证据背书"
```

---

### Task 9: 自测超时扫描

**Files:**
- Create: `.../submission/job/SelftestSweepTask.java`
- Test: 并入 `SelftestCallbackTest`（新增 `sweepMarksStaleQueuedOnly`）

**Interfaces:**
- Consumes: `ScjSelftestRunMapper.update(...)`
- Produces: `SelftestService.sweepStale(long olderThanSeconds): int`

- [ ] **Step 1: 写失败测试**

```java
    @Test
    @DisplayName("扫描只动 queued 且已超时的记录")
    public void sweepMarksStaleQueuedOnly() {
        when(runMapper.update(any(), any())).thenReturn(3);
        assertEquals(3, service.sweepStale(60));
        verify(runMapper).update(any(), any());   // 恰好一次批量 update，不逐行查再改
    }
```

- [ ] **Step 2: 跑测试确认失败** → 找不到 `sweepStale`。

- [ ] **Step 3: 写实现**

```java
    /**
     * 自测不做补偿重投：卡住的自测标 failed 让发起者重新点一次即可。
     * 与提交相反——提交丢了是丢成绩，必须重投；这里重投只会放大"同一份代码跑两遍"的窗口。
     */
    public int sweepStale(long olderThanSeconds) {
        Date cutoff = new Date(System.currentTimeMillis() - olderThanSeconds * 1000L);
        return runMapper.update(null, Wrappers.lambdaUpdate(ScjSelftestRun.class)
            .eq(ScjSelftestRun::getStatus, "queued")
            .lt(ScjSelftestRun::getCreateTime, cutoff)
            .set(ScjSelftestRun::getStatus, "failed")
            .set(ScjSelftestRun::getVerdict, "SE")
            .set(ScjSelftestRun::getFailReason, "评测节点未在 " + olderThanSeconds + " 秒内领取任务")
            .set(ScjSelftestRun::getFinishAt, new Date()));
    }
```

- [ ] **Step 4: 写定时任务（独立类，不塞进 `ExamTimingTask`）**

```java
package org.dromara.scj.submission.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.scj.submission.service.SelftestService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 自测丢失扫描。
 *
 * <p>与 ExamTimingTask 分开是协作性的决定：那个文件此刻在并行会话的未提交改动里，
 * 两者除同为定时任务外没有共享逻辑，合写只会制造冲突。
 */
@Slf4j
@RequiredArgsConstructor
@Component
public class SelftestSweepTask {

    private static final String LOCK_KEY = "scj:job:selftest-sweep";

    private final SelftestService selftestService;

    @Scheduled(fixedDelayString = "${scj.selftest.sweep-interval-ms:30000}")
    public void sweep() {
        if (!RedisUtils.setObjectIfAbsent(LOCK_KEY, "1", Duration.ofSeconds(25))) {
            return;
        }
        try {
            int failed = selftestService.sweepStale(60);
            if (failed > 0) {
                log.warn("自测任务丢失，已标失败 {} 条", failed);
            }
        } catch (Exception e) {
            log.error("自测扫描任务失败", e);
        }
    }
}
```

- [ ] **Step 5: 跑测试 + Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/SelftestCallbackTest.java
git commit -m "feat(selftest): 独立扫描任务把丢失的自测标为失败，不做补偿重投"
```

---

### Task 10: 前端 API 层与学生端「编译运行」

**Files:**
- Create: `apps/web/src/api/scj/selftest.ts`
- Modify: `apps/web/src/api/scj/problem.ts`、`apps/web/src/api/scj/types.ts`、`apps/web/src/views/scj/student/activity/index.vue`

**Interfaces:**
- Consumes: 后端 Task 3/7/8 的六个接口
- Produces: 页面可用的 `runStudentSelftest`、`getSelftestRun`、`saveSolution`、`listSolutions`、`runTeacherSelftest`、`latestTeacherSelftest`

- [ ] **Step 1: 加类型**（`types.ts` 末尾追加，不改动既有类型）

```ts
export interface SelftestCase {
  sortNo: number;
  sampleFlag?: string | null;
  verdict: string;
  timeMs?: number | null;
  memoryKb?: number | null;
  outputExcerpt?: string | null;
}

export interface SelftestRun {
  id: number;
  problemId: number;
  actorRole: string;
  caseScope: string;
  language: string;
  status: string;
  verdict?: string | null;
  compileOutput?: string | null;
  failReason?: string | null;
  caseTotal: number;
  cases: SelftestCase[];
}

export interface ProblemSolution {
  id?: number;
  problemId?: number;
  language: string;
  sourceCode: string;
}
```

- [ ] **Step 2: 写 `api/scj/selftest.ts`**

```ts
import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { SelftestRun } from './types';

export function runStudentSelftest(id: number | string, data: { language: string; sourceCode: string }) {
  return request({ url: '/scj/problem/' + id + '/selftest/run', method: 'post', data });
}

export function runTeacherSelftest(id: number | string, data: { language: string; sourceCode?: string }) {
  return request({ url: '/scj/problem/' + id + '/selftest', method: 'post', data });
}

export function getSelftestRun(runId: number | string): AxiosPromise<SelftestRun> {
  return request({ url: '/scj/selftest/' + runId, method: 'get' });
}

export function latestTeacherSelftest(id: number | string): AxiosPromise<{ run: SelftestRun | null; passed: boolean }> {
  return request({ url: '/scj/problem/' + id + '/selftest/latest', method: 'get' });
}

export function saveSolution(id: number | string, data: { language: string; sourceCode: string }) {
  return request({ url: '/scj/problem/' + id + '/solution', method: 'post', data });
}

export function listSolutions(id: number | string) {
  return request({ url: '/scj/problem/' + id + '/solution', method: 'get' });
}
```

- [ ] **Step 3: 学生端加「编译运行」按钮与结果面板**

在 `views/scj/student/activity/index.vue` 中找到 `提交评测` 按钮所在的那一行（现约 `:106`），在它**前面**插入：

```vue
            <el-button size="small" :loading="run.running" @click="handleRun">编译运行</el-button>
```

在作答区模板末尾插入结果面板：

```vue
          <el-alert v-if="run.data && run.data.status === 'failed'" type="error" :closable="false" :title="run.data.failReason || '自测失败'" />
          <div v-else-if="run.data && run.data.cases.length" class="mt2">
            <el-table :data="run.data.cases" size="small" border>
              <el-table-column label="样例" width="70">
                <template #default="scope">样例 {{ scope.row.sortNo }}</template>
              </el-table-column>
              <el-table-column prop="verdict" label="结果" width="90" />
              <el-table-column label="用时" width="90">
                <template #default="scope">{{ scope.row.timeMs }} ms</template>
              </el-table-column>
              <el-table-column prop="outputExcerpt" label="实际输出" show-overflow-tooltip />
            </el-table>
            <div v-if="run.data.compileOutput" class="ce">{{ run.data.compileOutput }}</div>
          </div>
```

在 `<script setup>` 内加状态与函数（**不显示内存列**，理由见 spec §3.3）：

```ts
const run = reactive<{ running: boolean; data: SelftestRun | null }>({ running: false, data: null });

const tickRun = async (runId: number) => {
  for (let i = 0; i < 30; i++) {
    const { data } = await getSelftestRun(runId);
    if (data.status === 'finished' || data.status === 'failed') {
      run.data = data;
      run.running = false;
      if (data.status === 'failed') ElMessage.error(data.failReason || '自测失败');
      return;
    }
    await new Promise((resolve) => setTimeout(resolve, 2000));
  }
  run.running = false;
  ElMessage.warning('评测未完成，可稍后在自测记录中查看');
};

const handleRun = async () => {
  if (!current.value || !current.value.sourceCode?.trim()) {
    ElMessage.warning('请先输入代码');
    return;
  }
  run.running = true;
  run.data = null;
  const res = await runStudentSelftest(current.value.problemId, {
    language: current.value.language,
    sourceCode: current.value.sourceCode
  });
  await tickRun(res.data as number);
};
```

> `current` / `sourceCode` / `language` 的实际变量名以该文件现有提交逻辑（`handleSubmit`，约 `:601`）为准——实现时先读那段，把同名变量对齐，**不要新造一份代码状态**。

- [ ] **Step 4: 手动跑通一次真实自测**

重启后端与 Worker（`python services/judge/worker.py`），用 `student1` 登录 5180，进一道练习编程题：
1. 输入 `a, b = map(int, input().split())` + `print(a+b)`，点「编译运行」→ 期望结果面板显示样例 1 为 `AC`。
2. 故意改错，点「编译运行」→ 期望 `WA` 且"实际输出"列有内容。
3. 进"我的提交"页 → **提交条数必须没变**（这是 S-8 的人肉验证）。
4. 连点 25 次 → 第 21 次起应出现「操作过于频繁，请 60 秒后再试」。

**四步都要截图存 `.local/shots/`，不上传。** 任一步不符就停下排查，别继续往下做。

- [ ] **Step 5: Commit**

```bash
git add apps/web/src/api/scj/ apps/web/src/views/scj/student/activity/index.vue
git commit -m "feat(web): 学生端编程题新增编译运行（非计分，仅样例用例）"
```

---

### Task 11: 前端教师出题页（参考解 + 自测 + 徽章）

**Files:**
- Modify: `apps/web/src/views/scj/problem/index.vue`

**Interfaces:**
- Consumes: Task 10 的 `saveSolution/listSolutions/runTeacherSelftest/latestTeacherSelftest/getSelftestRun`
- Produces: 出题页可用的参考解编辑区、自测结果表、自检状态提示

- [ ] **Step 1: 在测试用例区下方插入参考解区**

锚点：`views/scj/problem/index.vue` 的测试用例表格（现约 `:214-241`）。在其所在 `el-tab-pane`/卡片之后插入：

```vue
        <el-card shadow="never" class="mt2">
          <template #header>
            <div class="flex-between">
              <span>参考解与自检</span>
              <el-tag v-if="selftest.passed" type="success">自检通过</el-tag>
              <el-tag v-else type="info">未自检或已过期</el-tag>
            </div>
          </template>
          <el-form inline>
            <el-form-item label="语言">
              <el-select v-model="solution.language" style="width: 120px">
                <el-option v-for="l in (form.languages || 'python,java,c,cpp').split(',')" :key="l" :label="l" :value="l" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="loadSolution">载入参考解</el-button>
              <el-button type="primary" @click="onSaveSolution">保存</el-button>
              <el-button type="success" :loading="selftest.running" @click="onSelfTest">编译运行</el-button>
            </el-form-item>
          </el-form>
          <el-input v-model="solution.sourceCode" type="textarea" :rows="10" placeholder="用来验证题目数据是否自洽的参考程序；留空保存即删除该语言的参考解" />
          <el-table v-if="selftest.run && selftest.run.cases.length" :data="selftest.run.cases" size="small" border class="mt2">
            <el-table-column prop="sortNo" label="测试点" width="80" />
            <el-table-column label="类型" width="80">
              <template #default="scope">{{ scope.row.sampleFlag === 'Y' ? '样例' : '隐藏' }}</template>
            </el-table-column>
            <el-table-column prop="verdict" label="结果" width="90" />
            <el-table-column label="用时" width="90">
              <template #default="scope">{{ scope.row.timeMs }} ms</template>
            </el-table-column>
            <el-table-column prop="outputExcerpt" label="实际输出" show-overflow-tooltip />
          </el-table>
          <el-alert v-if="selftest.run && selftest.run.compileOutput" type="error" :closable="false" :title="selftest.run.compileOutput" class="mt2" />
        </el-card>
```

- [ ] **Step 2: 加脚本状态与方法**

```ts
const solution = reactive<{ language: string; sourceCode: string }>({ language: 'python', sourceCode: '' });
const selftest = reactive<{ running: boolean; passed: boolean; run: SelftestRun | null }>({
  running: false,
  passed: false,
  run: null
});

const onSaveSolution = async () => {
  await saveSolution(form.id!, { language: solution.language, sourceCode: solution.sourceCode });
  ElMessage.success(solution.sourceCode.trim() ? '参考解已保存' : '该语言的参考解已删除');
};

const loadSolution = async () => {
  const { data } = await listSolutions(form.id!);
  const hit = (data || []).find((s) => s.language === solution.language);
  solution.sourceCode = hit ? hit.sourceCode : '';
  if (!hit) ElMessage.info('该语言还没有参考解');
};

const onSelfTest = async () => {
  selftest.running = true;
  try {
    const res = await runTeacherSelftest(form.id!, { language: solution.language, sourceCode: solution.sourceCode || undefined });
    for (let i = 0; i < 30; i++) {
      const { data } = await getSelftestRun(res.data as number);
      if (data.status === 'finished' || data.status === 'failed') {
        selftest.run = data;
        await refreshBadge();
        return;
      }
      await new Promise((r) => setTimeout(r, 2000));
    }
    ElMessage.warning('评测未完成，稍后可再查看');
  } finally {
    selftest.running = false;
  }
};

const refreshBadge = async () => {
  if (!form.id) return;
  const { data } = await latestTeacherSelftest(form.id);
  selftest.passed = !!data.passed;
  selftest.run = data.run ?? selftest.run;
};

watch(() => form.id, () => { refreshBadge(); }, { immediate: true });
```

> `form` / `ElMessage` / `watch` 的名字与该文件现有写法对齐；`form.id` 在新建题目时为 `undefined`，所以 `refreshBadge` 必须先判空——**别去掉这个判空**，否则新建态会 404。

- [ ] **Step 3: 真实验收（三种结果都要见到）**

1. 教师存一份**正确**参考解 → 编译运行 → 全 `AC`，徽章变「自检通过」。
2. 改坏参考解 → 重跑 → 至少一个测试点 `WA`，徽章变「未自检或已过期」。
3. **改一下某条用例的期望输出**（不改参考解）→ 不重跑，刷新页面 → 徽章**必须自己灭**。这条验的是 §8 的过期口径在前端也生效。
4. 隐藏用例那一行「类型」列显示"隐藏"——这是教师视角才有，切到学生账号确认看不到该列。

截图存 `.local/shots/`。

- [ ] **Step 4: Commit**

```bash
git add apps/web/src/views/scj/problem/index.vue
git commit -m "feat(web): 出题页支持参考解保存与全量自测，并显示会过期的自检状态"
```

---

### Task 12: 文案改名与界面回归

**Files:**
- Modify: `apps/web/src/views/scj/activity/index.vue`、`apps/web/src/views/scj/student/activity/index.vue`、`apps/web/src/views/scj/stats/overview/index.vue`（若有"活动"字样）

**Interfaces:**
- Consumes: Task 1 已改的菜单名
- Produces: 界面上不残留"活动"称谓（业务实体名除外）

- [ ] **Step 1: 找出所有需要改的文案位点**

```bash
cd apps/web/src/views/scj && grep -rn "活动" --include=*.vue . | grep -v "^Binary"
```
逐条判断：是界面文案就改；是变量名/注释/API 字段就不动。

- [ ] **Step 2: 改学生端为三分区**

在 `student/activity/index.vue` 的表格上方加分区切换，用后端 `phase` 分组：

```vue
      <el-radio-group v-model="phaseTab" class="mb2">
        <el-radio-button value="active">进行中 {{ grouped.active.length }}</el-radio-button>
        <el-radio-button value="upcoming">未开始 {{ grouped.upcoming.length }}</el-radio-button>
        <el-radio-button value="closed">已结束 {{ grouped.closed.length }}</el-radio-button>
      </el-radio-group>
```

```ts
const phaseTab = ref<'active' | 'upcoming' | 'closed'>('active');
const grouped = computed(() => {
  const g = { active: [] as any[], upcoming: [] as any[], closed: [] as any[] };
  (list.value || []).forEach((row) => (g[(row.phase as keyof typeof g)] ?? g.closed).push(row));
  return g;
});
const shown = computed(() => grouped.value[phaseTab.value]);
```

表格 `:data` 由 `list` 改为 `shown`；`未开始` 那组的进入按钮 `:disabled="scope.row.phase === 'closed' || scope.row.phase === 'upcoming'"`，按钮文案按 phase 给"未开始/开始作答/已结束的查看"。

- [ ] **Step 3: 跑界面回归**

```bash
node .local/ui_e2e.mjs
```
预期 **34/34**。若菜单改名导致某条断言找不到「活动查询」而变红，改的是断言里的**菜单名**（与 Task 1 的迁移一致），**不是把菜单名改回去**。

- [ ] **Step 4: 全量回归复跑（三个夹具）**

```bash
python .local/refresh_tokens.py
python .local/chain_e2e.py
python .local/portal_e2e.py
```
预期：链式 173/173、三端 97/99（GAP 仍是那两条未实现的）、界面 34/34。**读数要读脚本打印的结果行，不读 shell 退出码。**

- [ ] **Step 5: Commit**

```bash
git add apps/web/src/views/scj/
git commit -m "feat(web): 活动统一改称题目集，学生端按进行中/未开始/已结束分区"
```

---

### Task 13: 端到端夹具与变异矩阵收口

**Files:**
- Create: `.local/selftest_e2e.py`
- Modify: `.local/chain_e2e.py`（追加断言）、`.local/portal_e2e.py`（越权矩阵加六个新接口）

**Interfaces:**
- Consumes: 全部前序任务
- Produces: 可重复运行的验收门

- [ ] **Step 1: 写 `selftest_e2e.py`**

结构照 `chain_e2e.py`（同一套 `call()/step()/save()` 助手，BASE 与 clientId 相同），断言清单：

1. 学生自测返回 `runId`，轮询到 `finished`，`cases` 条数 **恰好等于** 该题样例数。
2. 自测前后 `GET /scj/submission/my` 的条数与首条内容**逐字段相同**（证明没落提交）。
3. 自测前后 `GET /scj/grade/my` 的分数**完全相同**（证明不影响成绩）。
4. 学生自测结果里 `sampleFlag` 全为 `null`、`sortNo` 从 1 连续（证明没泄露隐藏点位置）。
5. 教师自测结果里既有 `Y` 也有 `N`（证明跑的是全量）。
6. 教师不给参考解、不传码 → `msg` 为「请先保存该语言的参考解」。
7. 把题目挂进一场已开放考试 → 学生自测被拒，`msg` 为「考试期间不可使用编译运行，请直接提交」。
8. 学生调 `POST /scj/problem/{id}/selftest`（教师口）→ `code=403`、`msg` 含「无权访问该端」。
9. `student2`（外班）读 `student1` 的 run → 拒绝。
10. `teacher2` 调 `teacher1` 题目的教师自测 → 所有权拒绝。

- [ ] **Step 2: 跑夹具，记录读数**

`python .local/selftest_e2e.py`。要求 **10/10**。**跑不满 10 条或某条恒为 PASS 时，先怀疑断言本身没开火。**

- [ ] **Step 3: 双向变异矩阵（逐条实测，不推理）**

| 注入的 bug | 应变红的门 |
|---|---|
| `SCOPE_SAMPLE` → `SCOPE_ALL` | `SelftestStartTest.studentScopeIsForced` + `selftest_e2e` 第 1/4 条 |
| 删掉 `activeExamOf` 判空抛错 | `SelftestStartTest.blockedDuringExam` + 第 7 条 |
| `detailForViewer` 去掉 `actorRole` 过滤与重编号 | 第 4 条 |
| 删掉回调里 `claimed == 0` 提前返回 | `SelftestCallbackTest.duplicateCallbackIgnored` |
| 回调分流把缺省 `kind` 也送去自测分支 | `JudgeCallbackRoutingTest.defaultsToSubmit` |
| 徽章去掉 `.gt(createTime, changedAt)` | `SelftestBadgeTest.changeAfterPassInvalidatesBadge` + 出题页第 3 步人肉验证 |
| `ActivityPhase` 用 `!now.after(startAt)` | `ActivityPhaseTest.startBoundaryIsActive`（边界翻转必须可见） |
| 控制器摘掉某个自测接口的 `@ScjPortal` | `PortalAnnotationCoverageTest` + 第 8 条 |

每一项都要：注入 → 跑出红 → 记录红在哪条 → 撤销 → 跑出绿。**只写"应该会红"不算验证。**

- [ ] **Step 4: 更新文档**

`docs/03-计划/实现进度与验证记录.md` 追加一节：本批三个切片落地、新增表与接口清单、三套夹具新读数、变异矩阵结果表、`MyActivityVo` 不含 `myAttemptStatus` 的偏差说明。

- [ ] **Step 5: Commit**

```bash
git add .local/selftest_e2e.py .local/chain_e2e.py .local/portal_e2e.py docs/03-计划/实现进度与验证记录.md
git commit -m "test(scj): 自测端到端夹具与双向变异矩阵"
```

---

## 验收标准

1. `student1` 在浏览器里能对一道编程题点「编译运行」并看到逐样例结果，**提交列表与成绩不变**。
2. `teacher1` 能保存参考解、一键跑全量用例（含隐藏点），逐点看到结果与实际输出；改坏题目数据后徽章**自己灭**。
3. 学生端列表按"进行中/未开始/已结束"三档，判定来自服务端时钟。
4. 界面不残留"活动"称谓；表名与 Java 类名仍为 `activity`。
5. JUnit：`ActivityPhaseTest`(8) + `CodeSizeTest`(2) + `ProblemSolutionTest`(3) + `SelftestStartTest`(5) + `SelftestCallbackTest`(3) + `SelftestBadgeTest`(4) + `JudgeCallbackRoutingTest`(2) 全绿。
6. 三套夹具：链式 173、三端 97、界面 34 不回退；`selftest_e2e` 10/10。
7. §Step 3 变异矩阵八项全部实测记录在案。
8. 本地 commit 完成，**未 push**。
