# 编程语言三层限定 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让教师能给课程和活动指定"必须用哪门语言"，与学生提交/运行样例/自测共用一个权威判据，并在发布时挡住"学生一道题都交不了"的题目集。

**Architecture:** 三层解析——题目 `languages` 是技术上限，课程 `languages` 是默认要求，活动 `languages` 是本次要求；规则做成不读库不读时钟的纯函数 `LanguagePolicy`，外面套一层薄取数服务 `LanguagePolicyService`，所有强制点（提交／运行样例／学生自测／教师自测／发布校验）都调它。活动发布时把解析结果**固化**写进 `scj_activity.languages`，此后改课程绝不追溯已发布活动。

**Tech Stack:** Java 17 / Spring Boot 3.5.15 / MyBatis-Plus 3.5.16（`BaseMapperPlus`、`@TableLogic`）/ JUnit 5 + Mockito（`mock()` 与 `mockStatic`，无 `@ExtendWith`）/ MySQL 8 / Vue 3.5 + Element Plus

**Spec:** [docs/superpowers/specs/2026-10-30-language-restriction-design.md](../specs/2026-10-30-language-restriction-design.md) —— 决策 L-1…L-11、解析四口径、边界表、变异矩阵以该文件为准。

## Global Constraints

- 本计划**分两段**。第一段（Task 1–7）全是新文件或当前干净的旧文件，现在就能做完并验完；第二段（Task 8–12）落在 `ActivityService.java`、`SubmissionService.java`、`SampleRunService.java`、`student/activity/index.vue` 这四个**并行会话未提交改动**里，动手前必须逐个确认已解冻。
- **做完第一段功能不会真正生效**：语言集算得出、课程页能设、发布能固化，但提交侧仍按老规则放行，直到 Task 10 完成。这是分段方案的已知代价，不要在第一段里偷偷改第二段的文件来"先让它跑起来"。
- 每个任务开工前跑 `git status --short <目标文件>`；若目标文件带 `M`，停下报告，**不要编辑、不要 stash、不要 checkout**。
- JUnit 测试类必须 `@Tag("dev")`；跑测试：`cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=XxxTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`（多类逗号分隔，`+` 不被识别）。
- 判断输出用 `grep -a`：Maven 输出的中文路径是 GBK 字节，普通 grep 会当二进制跳过而**返回 0 行**（本会话已因此把"编译失败的红"读成"没有错误"）。
- 变异还原后必须 `touch` 源文件（`.local/mutate.py revert` 已内置），否则 Maven 增量编译跳过重编，跑的是过期 class。
- 不新增依赖，不改 `ProblemService.java:133` 的"空白填四种全允许"（L-9）。
- 不 push；commit 只在本地。
- 基线不得回退：单测 66、链式 173/173、三端 97/99、界面 34/34。

## 环境事实

| 项 | 值 |
|---|---|
| 后端 | `http://127.0.0.1:18080`，模块根 `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/` |
| 前端 | `http://127.0.0.1:5180`；可用门只有 `pnpm build:dev` 与 `pnpm lint:eslint`（**没有 vue-tsc 脚本**，vite 不做类型检查） |
| MySQL | `127.0.0.1:3307`，库 `ry-vue`，账号 `root`，口令取 `ruoyi-admin/src/main/resources/application-dev.yml:62-64`（勿抄进任何文档/脚本；用 `MYSQL_PWD` 传递） |
| MySQL CLI | `/d/mysql/mysql-8.0.42-winx64/bin/mysql` |
| 部署滞后 | 18080 跑的是 17:10 的 jar，所有新接口在浏览器里点不通，须等并行会话重新打包重启 |

## 文件结构

**第一段新建**

| 路径 | 责任 |
|---|---|
| `apps/api/sql/scj_schema_v9.sql` | 两列 DDL（不可重复执行，附探测前置查询） |
| `.../scj/course/service/LanguagePolicy.java` | 纯函数：解析、交集、顺序、归一化、枚举常量 |
| `.../scj/course/service/LanguagePolicyService.java` | 薄取数层：查课程、拼有效集、抛错文案 |

**第一段修改**：`.../course/domain/ScjCourse.java`、`.../course/service/CourseService.java`、`.../activity/domain/ScjActivity.java`、`.../activity/domain/ActivitySaveBo.java`、`apps/web/src/views/scj/course/index.vue`、`apps/web/src/views/scj/activity/index.vue`、`apps/web/src/api/scj/types.ts`。

**测试新建**（`apps/api/ruoyi-admin/src/test/java/org/dromara/test/`）：`LanguagePolicyTest`、`LanguagePolicyServiceTest`、`CourseLanguageTest`、`LanguageColumnMappingTest`。

**第二段修改**（全部当前 HOT）：`.../activity/service/ActivityService.java`、`.../submission/service/SubmissionService.java`、`.../submission/service/SampleRunService.java`、`.../selftest/service/*`、`apps/web/src/views/scj/student/activity/index.vue`、`.local/chain_e2e.py`。

---

## 第一段（现在可做）

### Task 1: v9 DDL 两列

**Files:**
- Create: `apps/api/sql/scj_schema_v9.sql`

**Interfaces:**
- Consumes: 无
- Produces: `scj_course.languages`、`scj_activity.languages`（均 `VARCHAR(64) NULL`）

- [ ] **Step 1: 先探测，别盲跑**

MySQL 8 没有 `ADD COLUMN IF NOT EXISTS`，本文件**不可重复执行**（第二次报 `Duplicate column name`）。执行前先跑：

```bash
cd "J:/智能程序设计实验练习与考试平台" && P=$(sed -n '64p' apps/api/ruoyi-admin/src/main/resources/application-dev.yml | sed -E 's/^[[:space:]]*password:[[:space:]]*//') && MYSQL_PWD="$P" /d/mysql/mysql-8.0.42-winx64/bin/mysql -N -B -h 127.0.0.1 -P 3307 -u root -e \
  "SELECT TABLE_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='ry-vue' AND COLUMN_NAME='languages' AND TABLE_NAME IN ('scj_course','scj_activity');"
```

- 输出**空** → 执行 Step 2 整份。
- 输出**已有 scj_course** → 把 Step 2 文件里对应那条 `ALTER` 注释掉再跑。
- 输出**两行都有** → 跳过 Step 3，直接 Step 4 复核。

- [ ] **Step 2: 写 DDL**

创建 `apps/api/sql/scj_schema_v9.sql`：

```sql
-- SCJ v9：编程语言限定（课程默认 + 活动要求）
-- 依据 spec: docs/superpowers/specs/2026-10-30-language-restriction-design.md §4
-- 注意：MySQL 8 无 ADD COLUMN IF NOT EXISTS，本文件不可重复执行；先跑 §4 的探测查询。

ALTER TABLE scj_course   ADD COLUMN languages VARCHAR(64) NULL COMMENT '课程默认要求语言，空为不限';
ALTER TABLE scj_activity ADD COLUMN languages VARCHAR(64) NULL COMMENT '本题目集要求语言，发布时固化，空为不限';
```

- [ ] **Step 3: 应用**

```bash
cd "J:/智能程序设计实验练习与考试平台" && P=$(sed -n '64p' apps/api/ruoyi-admin/src/main/resources/application-dev.yml | sed -E 's/^[[:space:]]*password:[[:space:]]*//') && MYSQL_PWD="$P" /d/mysql/mysql-8.0.42-winx64/bin/mysql -h 127.0.0.1 -P 3307 -u root ry-vue < apps/api/sql/scj_schema_v9.sql; echo "exit=$?"
```

- [ ] **Step 4: 回读确认（不看退出码）**

```bash
MYSQL_PWD="$P" /d/mysql/mysql-8.0.42-winx64/bin/mysql -N -B -h 127.0.0.1 -P 3307 -u root -e \
  "SELECT TABLE_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='ry-vue' AND COLUMN_NAME='languages' AND TABLE_NAME IN ('scj_course','scj_activity') ORDER BY TABLE_NAME;"
```

预期恰好两行，均为 `varchar(64)` 且 `IS_NULLABLE = YES`。少一行就是没建成。

- [ ] **Step 5: Commit**

```bash
git add apps/api/sql/scj_schema_v9.sql
git commit -m "feat(scj): v9 课程与活动语言要求列"
```

---

### Task 2: `LanguagePolicy` 纯函数

**Files:**
- Create: `.../scj/course/service/LanguagePolicy.java`
- Test: `.../test/LanguagePolicyTest.java`

**Interfaces:**
- Consumes: 无
- Produces:
  - `static List<String> LanguagePolicy.FULL`（`python,java,c,cpp`，与 `scj_schema.sql:75` 的 DEFAULT 逐字同序）
  - `static List<String> required(String csv)` — 拆分/去空白/去重/丢弃不在 `FULL` 里的 token，保持给定顺序
  - `static List<String> resolve(String problemCsv, String courseCsv, String activityCsv)` — 有效语言集
  - `static String normalizeRequired(String csv)` — 存库前用，空白返回 `null`，含未知 token 抛 `ServiceException`
  - `static boolean supported(String language)`

- [ ] **Step 1: 写失败测试（13 条，逐条对应 spec §3.2 四口径）**

```java
@Tag("dev")
@DisplayName("语言有效集解析：三层优先级与交集")
public class LanguagePolicyTest {

    @Test
    @DisplayName("活动覆盖课程，不叠加")
    public void activityOverridesCourse() {
        assertEquals(List.of("c"), LanguagePolicy.resolve("c,cpp,java", "c,cpp", "c"));
    }

    @Test
    @DisplayName("活动为空时退回课程默认")
    public void courseUsedWhenActivityBlank() {
        assertEquals(List.of("c", "cpp"), LanguagePolicy.resolve("c,cpp,java", "c,cpp", null));
    }

    @Test
    @DisplayName("两层都没要求时等于题目上限")
    public void neitherSetReturnsCap() {
        assertEquals(List.of("java", "c"), LanguagePolicy.resolve("java,c", "", "  "));
    }

    @Test
    @DisplayName("题目上限为空时按四种全允许")
    public void blankCapIsFull() {
        assertEquals(LanguagePolicy.FULL, LanguagePolicy.resolve(null, null, null));
    }

    @Test
    @DisplayName("结果顺序以题目声明为准，不受教师勾选顺序影响")
    public void orderFollowsProblemDeclaration() {
        assertEquals(List.of("c", "java"), LanguagePolicy.resolve("c,java,python", "java,c", null));
    }

    @Test
    @DisplayName("要求比上限宽时结果等于上限")
    public void wantWiderThanCapReturnsCap() {
        assertEquals(List.of("python"), LanguagePolicy.resolve("python", "python,java,c,cpp", null));
    }

    @Test
    @DisplayName("要求与上限无交集得到空集（发布期必须拒绝）")
    public void disjointGivesEmpty() {
        assertEquals(List.of(), LanguagePolicy.resolve("java", "c", null));
    }

    @Test
    @DisplayName("解析阶段丢弃未知语言")
    public void unknownTokenDroppedWhenParsing() {
        assertEquals(List.of("c"), LanguagePolicy.resolve("c,java", "c,csharp", null));
    }

    @Test
    @DisplayName("保存阶段拒绝未知语言，绝不静默丢弃")
    public void unknownTokenRejectedWhenSaving() {
        ServiceException ex = assertThrows(ServiceException.class,
            () -> LanguagePolicy.normalizeRequired("c,csharp"));
        assertTrue(ex.getMessage().contains("csharp"), ex.getMessage());
    }

    @Test
    @DisplayName("去空白与去重")
    public void trimsAndDedupes() {
        assertEquals(List.of("c", "java"), LanguagePolicy.required(" c , java ,,c"));
    }

    @Test
    @DisplayName("全空字符串归一化为 null 即不限")
    public void blankNormalizesToNull() {
        assertNull(LanguagePolicy.normalizeRequired("   ,  "));
    }

    @Test
    @DisplayName("归一化后保持教师勾选顺序，稳定可回显")
    public void normalizeKeepsGivenOrder() {
        assertEquals("java,c", LanguagePolicy.normalizeRequired("java,c"));
    }

    @Test
    @DisplayName("supported 认 FULL 里的四种，其他不认")
    public void supportedCheck() {
        assertTrue(LanguagePolicy.supported("cpp"));
        assertFalse(LanguagePolicy.supported("go"));
        assertFalse(LanguagePolicy.supported(null));
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

`cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=LanguagePolicyTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test 2>&1 | grep -a "找不到符号\|BUILD"`
预期：编译失败（`LanguagePolicy` 不存在）。

- [ ] **Step 3: 写实现**

```java
package org.dromara.scj.course.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 编程语言有效集的唯一权威判据：题目是技术上限，课程是默认要求，活动是本次要求。
 *
 * <p>刻意做成不读库、不读时钟的纯函数——三层优先级和交集规则很容易写反，
 * 而它一旦错了，学生在考场上要么交不了卷、要么用没被允许的语言交了还过。
 *
 * <p>解析与保存的容错度是故意不同的：{@link #required} 丢弃未知 token（防历史脏数据炸掉判据），
 * {@link #normalizeRequired} 拒绝未知 token（防教师写了 csharp 却被静默忽略，以为限制生效了）。
 */
public final class LanguagePolicy {

    /** 与 scj_problem.languages 的 DDL 默认值逐字同序 */
    public static final List<String> FULL = List.of("python", "java", "c", "cpp");

    private LanguagePolicy() {
    }

    public static boolean supported(String language) {
        return language != null && FULL.contains(language);
    }

    /** 拆分、去空白、去重、丢弃未知，保持给定顺序 */
    public static List<String> required(String csv) {
        if (StringUtils.isBlank(csv)) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String value = token.trim();
            if (!value.isEmpty() && FULL.contains(value)) {
                seen.add(value);
            }
        }
        return new ArrayList<>(seen);
    }

    /** 有效语言集：(活动 ?? 课程 ?? 不限) ∩ 题目上限，顺序按题目声明。 */
    public static List<String> resolve(String problemCsv, String courseCsv, String activityCsv) {
        List<String> cap = required(problemCsv);
        if (cap.isEmpty()) {
            cap = FULL;
        }
        List<String> course = required(courseCsv);
        List<String> activity = required(activityCsv);
        List<String> want = !activity.isEmpty() ? activity : (!course.isEmpty() ? course : null);
        if (want == null) {
            return cap;
        }
        Set<String> wanted = new LinkedHashSet<>(want);
        List<String> allowed = new ArrayList<>();
        for (String language : cap) {
            if (wanted.contains(language)) {
                allowed.add(language);
            }
        }
        return allowed;
    }

    /** 写库前用：空白等于不限返回 null，未知 token 直接拒绝。 */
    public static String normalizeRequired(String csv) {
        if (StringUtils.isBlank(csv)) {
            return null;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String value = token.trim();
            if (value.isEmpty()) {
                continue;
            }
            if (!FULL.contains(value)) {
                throw new ServiceException("未知语言：" + value);
            }
            seen.add(value);
        }
        return seen.isEmpty() ? null : String.join(",", seen);
    }
}
```

- [ ] **Step 4: 跑测试确认通过**

预期 `Tests run: 13, Failures: 0`。**用 `grep -a`，不要用普通 grep 数错误行。**

- [ ] **Step 5: 双向变异（三刀）**

```bash
cd "J:/智能程序设计实验练习与考试平台"
P=apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/course/service/LanguagePolicy.java
python .local/mutate.py apply "$P" 'List<String> want = !activity.isEmpty() ? activity : (!course.isEmpty() ? course : null);' 'List<String> want = !course.isEmpty() ? course : (!activity.isEmpty() ? activity : null);'   # 优先级写反 → activityOverridesCourse 与 courseUsedWhenActivityBlank 至少一条红
# 跑测试，再 revert
python .local/mutate.py apply "$P" 'if (wanted.contains(language)) {' 'if (true) {'                            # 交集并集化 → disjointGivesEmpty 红
python .local/mutate.py apply "$P" 'if (!FULL.contains(value)) {' 'if (false) {'                              # 保存期不拒绝 → unknownTokenRejectedWhenSaving 红
```

每刀都要：注入→跑出红→记下红在哪条→revert→复跑回绿。**记下结果，不接受"应该会红"。**

- [ ] **Step 6: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/course/service/LanguagePolicy.java \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/LanguagePolicyTest.java
git commit -m "feat(course): 语言有效集三层解析纯函数与十三道边界"
```

---

### Task 3: `LanguagePolicyService` 薄取数层

**Files:**
- Create: `.../scj/course/service/LanguagePolicyService.java`
- Test: `.../test/LanguagePolicyServiceTest.java`

**Interfaces:**
- Consumes: `LanguagePolicy.resolve/required/supported`、`CourseService.getById(Long):ScjCourse`
- Produces:
  - `List<String> allowedFor(ScjActivity activity, ScjProblem problem)`
  - `void requireAllowed(ScjActivity activity, ScjProblem problem, String language)` — 学生侧三处（提交／运行样例／学生自测）
  - `void requireSupported(ScjProblem problem, String language)` — 教师侧，只看题目上限

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("语言权威服务：非编程题不受约束，教师自测只看题目上限")
public class LanguagePolicyServiceTest {

    private final CourseService courseService = mock(CourseService.class);
    private final LanguagePolicyService service = new LanguagePolicyService(courseService);

    private static ScjActivity activity(String langs) {
        ScjActivity a = new ScjActivity();
        a.setId(9L);
        a.setCourseId(3L);
        a.setLanguages(langs);
        return a;
    }

    private static ScjProblem problem(String type, String langs) {
        ScjProblem p = new ScjProblem();
        p.setId(7L);
        p.setType(type);
        p.setLanguages(langs);
        return p;
    }

    @Test
    @DisplayName("课程要求 c、题目支持 c,java，用 java 提交被拒且文案含两边")
    public void studentRejectedOutsideAllowed() {
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));
        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireAllowed(activity(null), problem("programming", "c,java"), "java"));
        assertTrue(ex.getMessage().contains("c"), ex.getMessage());
        assertTrue(ex.getMessage().contains("java"), ex.getMessage());
    }

    @Test
    @DisplayName("用被要求的语言提交放行")
    public void studentAllowedPasses() {
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));
        service.requireAllowed(activity(null), problem("programming", "c,java"), "c");
    }

    @Test
    @DisplayName("客观题完全不查课程")
    public void nonProgrammingSkips() {
        service.requireAllowed(activity("c"), problem("single", "python"), "python");
        verify(courseService, never()).getById(any());
    }

    @Test
    @DisplayName("活动语言已固化时不必查课程")
    public void frozenActivitySkipsCourseLookup() {
        service.requireAllowed(activity("c"), problem("programming", "c,java"), "java");
        verify(courseService, never()).getById(any());
    }

    @Test
    @DisplayName("教师自测只看题目上限，不受活动要求约束")
    public void teacherOnlyChecksCap() {
        service.requireSupported(problem("programming", "java"), "java");
        ServiceException ex = assertThrows(ServiceException.class,
            () -> service.requireSupported(problem("programming", "java"), "c"));
        assertEquals("该题不支持 c 语言", ex.getMessage());
    }

    private ScjCourse courseRequiring(String langs) {
        ScjCourse c = new ScjCourse();
        c.setId(3L);
        c.setLanguages(langs);
        return c;
    }
}
```

- [ ] **Step 2: 跑测试确认失败** → 编译失败（`LanguagePolicyService` 不存在）。

- [ ] **Step 3: 写实现**

```java
package org.dromara.scj.course.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.problem.domain.ScjProblem;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 语言判据的取数外壳。规则在 {@link LanguagePolicy} 里，这里只负责"去哪儿把三层取来"和"报错怎么说"。
 */
@Service
@RequiredArgsConstructor
public class LanguagePolicyService {

    private final CourseService courseService;

    public List<String> allowedFor(ScjActivity activity, ScjProblem problem) {
        String activityCsv = activity.getLanguages();
        // 活动已有自己的值（发布固化后必然如此）就不再查课程：省一次查询，
        // 更重要的是让"固化后的活动"在语义上彻底脱离课程，不给追溯改动留缝。
        String courseCsv = LanguagePolicy.required(activityCsv).isEmpty() ? courseLanguages(activity) : null;
        return LanguagePolicy.resolve(problem.getLanguages(), courseCsv, activityCsv);
    }

    /** 学生侧入口用：提交、运行样例、学生自测。 */
    public void requireAllowed(ScjActivity activity, ScjProblem problem, String language) {
        if (!isProgramming(problem)) {
            return;
        }
        List<String> allowed = allowedFor(activity, problem);
        if (allowed.isEmpty()) {
            throw new ServiceException("本题目集与该题允许的语言无交集，请联系任课教师");
        }
        if (!allowed.contains(language)) {
            throw new ServiceException("本题目集要求 " + String.join("/", allowed) + "，当前使用 " + language);
        }
    }

    /** 教师侧入口用：题还没进任何题目集时也要能自测，所以只按题目上限判。 */
    public void requireSupported(ScjProblem problem, String language) {
        if (!isProgramming(problem)) {
            return;
        }
        if (!LanguagePolicy.required(problem.getLanguages()).contains(language)) {
            throw new ServiceException("该题不支持 " + language + " 语言");
        }
    }

    private String courseLanguages(ScjActivity activity) {
        if (activity.getCourseId() == null) {
            return null;
        }
        ScjCourse course = courseService.getById(activity.getCourseId());
        return course == null ? null : course.getLanguages();
    }

    private boolean isProgramming(ScjProblem problem) {
        String type = problem.getType() == null ? "programming" : problem.getType();
        return "programming".equals(type);
    }
}
```

- [ ] **Step 4: 跑测试确认通过**（6/6）。

- [ ] **Step 5: 双向变异（两刀）**

```bash
python .local/mutate.py apply "$S" 'if (!isProgramming(problem)) {' 'if (false) {'          # 客观题也查课程 → nonProgrammingSkips 红
python .local/mutate.py apply "$S" 'if (activity.getCourseId() == null) {' 'if (activity.getLanguages() != null && false) {'   # 固化后仍查课程 → frozenActivitySkipsCourseLookup 红
```

第二刀若命中数不为 1，`mutate.py` 会直接拒绝——那说明取数层结构被并发改过，先重读文件。

- [ ] **Step 6: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/course/service/LanguagePolicyService.java \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/LanguagePolicyServiceTest.java
git commit -m "feat(course): 语言权威服务，客观题豁免且教师侧只看题目上限"
```

---

### Task 4: 课程 languages 透传与归一化

**Files:**
- Modify: `.../course/domain/ScjCourse.java`（加字段）
- Modify: `.../course/service/CourseService.java:80-96`（create 归一化）与 `:98-103`（update 归一化）
- Test: `.../test/CourseLanguageTest.java`

**Interfaces:**
- Consumes: `LanguagePolicy.normalizeRequired(String)`
- Produces: `ScjCourse.getLanguages():String`

- [ ] **Step 1: 写失败测试**

```java
@Tag("dev")
@DisplayName("课程语言要求：存前归一化，未知语言当场拒绝")
public class CourseLanguageTest {

    private final ScjCourseMapper courseMapper = mock(ScjCourseMapper.class);
    private final ScjClazzMapper classMapper = mock(ScjClazzMapper.class);
    private final ScjClassMemberMapper memberMapper = mock(ScjClassMemberMapper.class);
    // CourseService 构造参数以文件里 private final 的声明顺序为准，实现时逐个补齐 mock

    @Test
    @DisplayName("勾选顺序原样入库，回显不抖")
    public void createStoresNormalized() {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            when(courseMapper.selectCount(any())).thenReturn(0L);
            when(courseMapper.insert(any(ScjCourse.class))).thenReturn(1);

            service.create(course(" c , java "));

            ArgumentCaptor<ScjCourse> saved = ArgumentCaptor.forClass(ScjCourse.class);
            verify(courseMapper).insert(saved.capture());
            assertEquals("c,java", saved.getValue().getLanguages());
        }
    }

    @Test
    @DisplayName("留空即不限，存 null 而不是空串")
    public void blankBecomesNull() {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            when(courseMapper.selectCount(any())).thenReturn(0L);
            when(courseMapper.insert(any(ScjCourse.class))).thenReturn(1);

            service.create(course("   "));

            ArgumentCaptor<ScjCourse> saved = ArgumentCaptor.forClass(ScjCourse.class);
            verify(courseMapper).insert(saved.capture());
            assertNull(saved.getValue().getLanguages());
        }
    }

    @Test
    @DisplayName("未知语言当场拒绝，不静默丢弃")
    public void unknownRejected() {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::isSuperAdmin).thenReturn(false);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            when(courseMapper.selectCount(any())).thenReturn(0L);

            ServiceException ex = assertThrows(ServiceException.class, () -> service.create(course("c,csharp")));

            assertTrue(ex.getMessage().contains("csharp"), ex.getMessage());
            verify(courseMapper, never()).insert(any(ScjCourse.class));
        }
    }
}
```

`course(String languages)` 的构造：`new ScjCourse()` 后 `setCode("CS-1")`、`setName("测试课程")`、`setLanguages(languages)`。构造 `CourseService` 时按 `CourseService.java` 里 `private final` 的**实际声明顺序**传 mock（该文件在 `apps/api/ruoyi-modules/scj/.../course/service/CourseService.java`），不要为了让测试好写而给服务加 setter 或字段注入。

- [ ] **Step 2: 跑测试确认失败** → 编译失败（`getLanguages()` 不存在）。

- [ ] **Step 3: 加字段**

`ScjCourse.java` 在 `private String description;` 之后加：

```java
    /** 课程默认要求语言，逗号分隔；空为不限。活动可用自己的值覆盖。 */
    private String languages;
```

- [ ] **Step 4: create/update 归一化**

在 `CourseService.create` 的 `course.setStatus(...)` 之前、`update` 的 `course.setTeacherId(db.getTeacherId());` 之后各加一行：

```java
        course.setLanguages(LanguagePolicy.normalizeRequired(course.getLanguages()));
```

- [ ] **Step 5: 跑测试确认通过**

- [ ] **Step 6: 双向变异（两刀）**

摘掉 create 的归一化行 → `createStoresNormalized` 红；把 `normalizeRequired` 换成 `csv` 原样赋值 → `unknownRejected` 红。

- [ ] **Step 7: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/course/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/CourseLanguageTest.java
git commit -m "feat(course): 课程语言要求存前归一化并拒绝未知语言"
```

---

### Task 5: 活动 languages 字段与映射门

**Files:**
- Modify: `.../activity/domain/ScjActivity.java`、`.../activity/domain/ActivitySaveBo.java`
- Test: `.../test/LanguageColumnMappingTest.java`

**Interfaces:**
- Consumes: 无
- Produces: `ScjActivity.getLanguages()/setLanguages(String)`、`ActivitySaveBo.getLanguages()`

- [ ] **Step 1: 写失败测试**

这个任务没有可跑的业务分支（持久化在第二段），但有一个会真实发生的错：字段名写成 `languges` 或忘加映射，编译照过、运行时才炸。用 MyBatis-Plus 的 TableInfo 当场钉住映射：

```java
@Tag("dev")
@DisplayName("语言列映射：三张表的 languages 字段都能被 MyBatis-Plus 认出来")
public class LanguageColumnMappingTest {

    private static List<String> columnsOf(Class<?> entity) {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, entity);
        return TableInfoHelper.getTableInfo(entity).getFieldList().stream()
            .map(TableFieldInfo::getColumn).toList();
    }

    @Test
    @DisplayName("课程、活动、题目三张表都有 languages 列")
    public void allThreeTablesMapLanguages() {
        assertTrue(columnsOf(ScjCourse.class).contains("languages"));
        assertTrue(columnsOf(ScjActivity.class).contains("languages"));
        assertTrue(columnsOf(ScjProblem.class).contains("languages"));
    }

    @Test
    @DisplayName("活动 Bo 也有 languages，否则前端传了也存不下")
    public void activityBoHasLanguagesField() {
        assertTrue(Arrays.stream(ActivitySaveBo.class.getDeclaredFields())
            .anyMatch(f -> "languages".equals(f.getName())));
    }
}
```

- [ ] **Step 2: 跑测试确认失败**（`ScjActivity` 无该字段 → 第一条红）。

- [ ] **Step 3: 加字段**

`ScjActivity.java` 与 `ActivitySaveBo.java` 各加：

```java
    /** 本题目集要求语言；发布时固化，空为不限。 */
    private String languages;
```

- [ ] **Step 4: 跑测试确认通过**（2/2）。

- [ ] **Step 5: Commit**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/activity/domain/ \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/LanguageColumnMappingTest.java
git commit -m "feat(activity): 活动语言要求字段与三表列映射门"
```

---

### Task 6: 课程页与题目集页的语言多选

**Files:**
- Modify: `apps/web/src/api/scj/types.ts`
- Modify: `apps/web/src/views/scj/course/index.vue`
- Modify: `apps/web/src/views/scj/activity/index.vue`

**Interfaces:**
- Consumes: 后端已透传的 `languages` 字符串（Task 4/5）
- Produces: 表单字段 `languages: string`（逗号分隔），提交前由后端归一化

- [ ] **Step 1: 加类型**

`types.ts` 的 `ScjCourse` 与 `ScjActivity` 接口各加一行：`languages?: string;`

- [ ] **Step 2: 课程页加多选**

在课程表单里"简介"之前插入：

```vue
        <el-form-item label="语言要求">
          <el-select v-model="courseLanguages" multiple style="width: 100%" placeholder="不选即不限">
            <el-option v-for="l in LANG_OPTIONS" :key="l.value" :label="l.label" :value="l.value" />
          </el-select>
          <div class="form-tip">仅对之后新建的题目集生效，已发布的题目集不受影响。</div>
        </el-form-item>
```

脚本里加常量与双向转换（**数组↔逗号串只在视图层做，后端一律收字符串**）：

```ts
const LANG_OPTIONS = [
  { value: 'c', label: 'C' },
  { value: 'cpp', label: 'C++' },
  { value: 'java', label: 'Java' },
  { value: 'python', label: 'Python' }
];
const courseLanguages = computed<string[]>({
  get: () => (form.languages || '').split(',').filter(Boolean),
  set: (v) => { form.languages = v.join(','); }
});
```

> "仅对之后新建的题目集生效"这句必须显示。它不是客套——spec L-7 固化后改课程确实追溯不到已发布活动；不写出来，教师会以为改了正在进行考试的规则。

- [ ] **Step 3: 题目集（活动）页加多选 + 继承开关**

活动表单里"起止时间"之后插入：

```vue
        <el-form-item label="语言要求">
          <el-checkbox v-model="inheritCourse" :disabled="locked">继承课程默认</el-checkbox>
          <el-select v-if="!inheritCourse" v-model="activityLanguages" multiple :disabled="locked" placeholder="不选即不限" style="width: 100%">
            <el-option v-for="l in LANG_OPTIONS" :key="l.value" :label="l.label" :value="l.value" />
          </el-select>
          <div v-if="locked" class="form-tip">已有 {{ attemptCount }} 人开考，语言限定已锁定。</div>
        </el-form-item>
```

```ts
const LANG_OPTIONS = [
  { value: 'c', label: 'C' },
  { value: 'cpp', label: 'C++' },
  { value: 'java', label: 'Java' },
  { value: 'python', label: 'Python' }
];
const inheritCourse = ref(true);
const locked = computed(() => (form.id ? attemptCount > 0 && !!form.languages : false));
const activityLanguages = computed<string[]>({
  get: () => (form.languages || '').split(',').filter(Boolean),
  set: (v) => { if (!inheritCourse.value) form.languages = v.join(','); }
});
```

保存时：`inheritCourse` 为真则 `payload.languages = ''`（空＝继承，由后端 publish 固化）。

- [ ] **Step 4: 跑可运行的门（并说清门没覆盖什么）**

```bash
cd apps/web && pnpm build:dev 2>&1 | tail -5
pnpm lint:eslint src/views/scj/course/index.vue src/views/scj/activity/index.vue 2>&1 | tail -8
```

**必须如实记录**：本仓库没有 `vue-tsc` 脚本，vite 构建**不做类型检查**，所以这里只保证能编译、lint 干净；**界面没在浏览器里点过**，因为新接口不在 17:10 的 jar 里。Task 6 的验收状态是"构建通过、待部署后验收"，不得写成"已验证"。

- [ ] **Step 5: Commit**

```bash
git add apps/web/src/api/scj/types.ts apps/web/src/views/scj/course/index.vue apps/web/src/views/scj/activity/index.vue
git commit -m "feat(web): 课程与题目集表单增加语言要求，课程页明示不追溯已发布活动"
```

---

### Task 7: 进度记录与第二段交接

**Files:**
- Modify: `docs/03-计划/实现进度与验证记录.md`
- Modify: `docs/03-计划/自测通道接缝协调.md`

- [ ] **Step 1: 追加一节**

记录：第一段完成、v9 两列、`LanguagePolicy`/`LanguagePolicyService` 单测计数与变异结果、Task 6 未做浏览器验收的原因、以及"**语言限定此时仍未生效**"这一状态必须写在显眼位置——否则下一个会话看到课程页能勾语言，会以为限制已经生效。

- [ ] **Step 2: 把第二段清单并进接缝协调稿**

待解冻文件与对应改动：`ActivityService.publish`（交集校验+固化）、`ActivityService.update`（attempt 存在即锁定）、`SubmissionService:100-102`、`SampleRunService:92-94`、`student/activity/index.vue`（下拉换服务端有效集、默认语言取第一个、草稿语言不匹配提示）、`.local` 补 spec §9.2 七条 HTTP 断言。

- [ ] **Step 3: Commit**

```bash
git add docs/03-计划/实现进度与验证记录.md docs/03-计划/自测通道接缝协调.md
git commit -m "docs: 语言限定第一段落地记录与第二段清单"
```

---

## 第二段（blocked：动手前逐个确认文件已解冻）

### Task 8: publish 的交集校验与固化

**Files:** Modify `.../activity/service/ActivityService.java`（publish，现约 `:178-195`）；Test `.../test/ActivityPublishLanguageTest.java`

**Interfaces:**
- Consumes: `LanguagePolicyService.allowedFor(ScjActivity, ScjProblem)`、`LanguagePolicy.normalizeRequired`
- Produces: publish 成功后 `scj_activity.languages` 非 NULL（固化）

- [ ] **Step 1: 确认解冻**：`git status --short` 该文件必须无输出。
- [ ] **Step 2: 写失败测试**

```java
@Tag("dev")
@DisplayName("发布题目集：语言无交集当场拒绝，并发布即固化")
public class ActivityPublishLanguageTest {

    private final ScjActivityMapper activityMapper = mock(ScjActivityMapper.class);
    private final ScjActivityProblemMapper activityProblemMapper = mock(ScjActivityProblemMapper.class);
    private final ScjAttemptMapper attemptMapper = mock(ScjAttemptMapper.class);
    private final CourseService courseService = mock(CourseService.class);
    private final ProblemService problemService = mock(ProblemService.class);
    private final LanguagePolicyService languagePolicy = mock(LanguagePolicyService.class);
    // 其余依赖按 ActivityService.java 里 private final 的实际顺序补齐 mock

    private void givenActivity(ScjActivity activity, ScjActivityProblem item, ScjProblem problem) {
        when(activityMapper.selectById(9L)).thenReturn(activity);
        when(activityProblemMapper.selectList(any())).thenReturn(List.of(item));
        when(problemService.getById(7L)).thenReturn(problem);
    }

    @Test
    @DisplayName("编程题有效集为空时拒绝发布，消息含题名")
    public void rejectsWhenNoIntersection() {
        givenActivity(activity(null), item(), programmingProblem("只支持 Java 的题", "java"));
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of());

        ServiceException ex = assertThrows(ServiceException.class, () -> service.publish(9L));
        assertTrue(ex.getMessage().contains("只支持 Java 的题"), ex.getMessage());
        verify(activityMapper, never()).updateById(any(ScjActivity.class));
    }

    @Test
    @DisplayName("发布成功后活动语言被固化写入，此后与课程无关")
    public void freezesLanguageOnPublish() {
        givenActivity(activity(null), item(), programmingProblem("题", "c,java"));
        when(courseService.getById(3L)).thenReturn(courseRequiring("c"));
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of("c"));

        service.publish(9L);

        ArgumentCaptor<ScjActivity> saved = ArgumentCaptor.forClass(ScjActivity.class);
        verify(activityMapper).updateById(saved.capture());
        assertEquals("c", saved.getValue().getLanguages());
        assertEquals("published", saved.getValue().getStatus());
    }

    @Test
    @DisplayName("全是客观题时不查课程也不固化")
    public void objectiveOnlySkipsCourse() {
        givenActivity(activity(null), item(), objectiveProblem());
        when(languagePolicy.allowedFor(any(), any())).thenReturn(List.of("python"));

        service.publish(9L);

        verify(courseService, never()).getById(any());
    }
}
```

- [ ] **Step 3: 实现**

现有 publish 体（`ActivityService.java:176-194`）已经在遍历 `items` 检查"每题已发布"。**把语言校验并进同一个循环，并复用已有的那一次 `updateById`**，不要再写第二次更新——两次更新之间若进程中断，会出现"状态已 published 但语言没固化"的半成品。

给 `ActivityService` 的 `private final` 列表末尾加 `private final LanguagePolicyService languagePolicy;`（不动其它顺序，减少与并行改动的冲突面），然后把循环与收尾替换为：

```java
        List<String> unfit = new ArrayList<>();
        String frozen = null;
        for (ScjActivityProblem item : items) {
            ScjProblem problem = problemService.getById(item.getProblemId());
            if (!"published".equals(problem.getStatus())) {
                throw new ServiceException("题目《" + problem.getTitle() + "》尚未发布");
            }
            String type = problem.getType() == null ? "programming" : problem.getType();
            if (!"programming".equals(type)) {
                continue;
            }
            List<String> allowed = languagePolicy.allowedFor(activity, problem);
            if (allowed.isEmpty()) {
                unfit.add(problem.getTitle());
            } else if (frozen == null) {
                frozen = String.join(",", allowed);
            }
        }
        if (!unfit.isEmpty()) {
            throw new ServiceException("以下题目与本题目集要求的语言无交集：" + String.join("、", unfit));
        }
        ScjActivity update = new ScjActivity();
        update.setId(id);
        update.setStatus("published");
        update.setLanguages(frozen);
        activityMapper.updateById(update);
```

**`frozen` 只取第一道编程题的有效集，这是刻意的简化并必须记账**：一列字符串装不下"每题各不相同的有效集"。真正的权威判据始终是逐题现算的 `allowedFor`，固化列只用于记录"当时要求了什么"和给锁定判定当锚。若将来要精确到每题，需要新增 `scj_activity_problem.languages`。**实现时把这条写进 spec §11 待办，不要临时改成存并集**——并集会让固化值失去意义，还会让 `objectiveOnlySkipsCourse` 之类的门失去对照物。

- [ ] **Step 4: 跑测试 + 变异（去掉固化写入 → `freezesLanguageOnPublish` 必须红，这是 spec §9.3 专门点名的门）**
- [ ] **Step 5: Commit**

### Task 9: 开考后锁定

**Files:** Modify 同文件的 `update`（约 `:143`）；Test 并入 `ActivityPublishLanguageTest`

- [ ] **Step 1: 确认解冻**
- [ ] **Step 2: 写失败测试**

```java
@Tag("dev")
@DisplayName("开考后语言限定锁定")
public class ActivityLanguageLockTest {

    private final ScjActivityMapper activityMapper = mock(ScjActivityMapper.class);
    private final ScjAttemptMapper attemptMapper = mock(ScjAttemptMapper.class);
    // 其余依赖按 ActivityService.java 的 private final 顺序补齐

    private ActivitySaveBo boWithLanguages(String langs) {
        ActivitySaveBo bo = new ActivitySaveBo();
        bo.setId(9L);
        bo.setLanguages(langs);
        return bo;
    }

    @Test
    @DisplayName("已有人开考时改语言被拒，消息带人数")
    public void rejectsChangeAfterStudentsStarted() {
        when(activityMapper.selectById(9L)).thenReturn(publishedActivity(null));
        when(attemptMapper.selectCount(any())).thenReturn(2L);

        ServiceException ex = assertThrows(ServiceException.class, () -> service.update(boWithLanguages("c")));
        assertEquals("已有 2 人开考，语言限定不可修改", ex.getMessage());
        verify(activityMapper, never()).updateById(any(ScjActivity.class));
    }

    @Test
    @DisplayName("没人开考时允许改")
    public void allowsChangeBeforeAnyoneStarts() {
        when(activityMapper.selectById(9L)).thenReturn(publishedActivity(null));
        when(attemptMapper.selectCount(any())).thenReturn(0L);
        when(activityProblemMapper.selectList(any())).thenReturn(List.of());

        service.update(boWithLanguages("c"));

        verify(activityMapper).updateById(any(ScjActivity.class));
    }

    @Test
    @DisplayName("没改语言时不受锁定影响，其它字段照常能存")
    public void unrelatedEditStillWorks() {
        when(activityMapper.selectById(9L)).thenReturn(publishedActivity("c"));
        when(attemptMapper.selectCount(any())).thenReturn(5L);

        service.update(boWithLanguages("c"));   // 与库里相同值

        verify(activityMapper).updateById(any(ScjActivity.class));
    }
}
```
- [ ] **Step 3: 实现**（在 `update` 开头）

```java
        if (bo.getLanguages() != null && !bo.getLanguages().equals(db.getLanguages())) {
            long started = attemptMapper.selectCount(Wrappers.lambdaQuery(ScjAttempt.class)
                .eq(ScjAttempt::getActivityId, db.getId()));
            if (started > 0) {
                throw new ServiceException("已有 " + started + " 人开考，语言限定不可修改");
            }
        }
```

- [ ] **Step 4: 变异**：删掉 `started > 0` 判定 → 锁定测试红。
- [ ] **Step 5: Commit**

### Task 10: 三个强制点改走权威服务

**Files:** Modify `SubmissionService.java:100-102`、`SampleRunService.java:92-94`、教师自测侧新建文件；Test：`.local` HTTP 断言

- [ ] **Step 1: 确认两个文件都已解冻**
- [ ] **Step 2: 先写"确实走了权威服务"的门**

`SubmissionService` 与 `SampleRunService` 的构造参数列表末尾各加 `private final LanguagePolicyService languagePolicy;`（**字段名统一叫 `languagePolicy`，与 Task 8 里 ActivityService 的同名依赖保持一致**），然后写：

```java
@Tag("dev")
@DisplayName("提交必须经语言权威服务判语言，不允许自己算")
public class SubmissionLanguageGateTest {

    @Test
    @DisplayName("提交路径调用 requireAllowed 且带上活动与题目")
    public void submitUsesAuthority() {
        // 构造 SubmissionService（mock 全部依赖），调 create(...)，断言：
        verify(languagePolicy).requireAllowed(any(ScjActivity.class), any(ScjProblem.class), eq("java"));
    }
}
```

测试体按 `SubmissionService.create` 的实际入参与前置 mock 写全（attempt、activity、activityProblem、problem 都要 stub 到能通过前序校验为止），不接受留注释提交。
- [ ] **Step 3: 各替换为一行**

```java
        languagePolicy.requireAllowed(activity, problem, language);   // 学生侧两处：提交、运行样例
        languagePolicy.requireSupported(problem, language);          // 教师自测
```

删掉原地的 `StringUtils.isNotBlank(...) && !List.of(...split(",")).contains(language)` 自算判据——**留着的后果是两条规则并存，改一处漏一处**。
- [ ] **Step 4: 跑测试确认通过**
- [ ] **Step 5: 变异（补 spec §9.3 最后一行）**

```bash
python .local/mutate.py apply apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/submission/service/SubmissionService.java \
  'languagePolicy.requireAllowed(activity, problem, language);' \
  'if (!LanguagePolicy.required(problem.getLanguages()).contains(language)) { throw new ServiceException("该题不支持 " + language + " 语言"); }'
```

预期 `SubmissionLanguageGateTest.submitUsesAuthority` 变红——这条门防的正是"绕过权威服务自己算"，也就是三层模型最容易烂掉的地方。还原后复跑回绿。
- [ ] **Step 6: 跑全量单测 + `python .local/chain_e2e.py`**，确认既有语言文案没有连带破坏。
- [ ] **Step 7: Commit**

### Task 11: 学生端下拉、默认语言与草稿提示

**Files:** Modify `apps/web/src/views/scj/student/activity/index.vue:496-497`；Modify `ActivityController.problems` 下发 `allowedLanguages`

- [ ] **Step 1: 确认解冻**
- [ ] **Step 2: 下拉数据源换成服务端下发的有效集**，删掉前端自行 `problem.languages.split(',')` 的复制；默认语言 `ws.language = allowed[0]`（去掉硬编码 python）。
- [ ] **Step 3: 草稿语言不在有效集时提示**「你之前保存的是 X 草稿，本题目集要求 Y，请改写后提交」，**不删草稿**。
- [ ] **Step 4: 浏览器验收 + 截图存 `.local/shots/`**（不上传）。

### Task 12: 七条 HTTP 断言

**Files:** Modify `.local/chain_e2e.py`（沿用文件里既有的 `call(method, path, body, token)` 与 `step(name, cond, detail)` 助手）

按 spec §9.2 逐条实现，每条都要做一次反向变异：
```python
    # 1 课程要 c、题目支持 c,java：java 被拒、c 通过
    call("PUT", "/scj/course", dict(course_body, languages="c"), token=t)
    sub = call("POST", "/scj/submission", {"attemptId": attempt_id, "problemId": p_dual,
                                           "language": "java", "sourceCode": "print(1)"}, token=s)
    step("课程要求 c 时 java 提交被拒", sub.get("code") != 200 and "要求" in str(sub.get("msg")), sub.get("msg"))
    ok = call("POST", "/scj/submission", {"attemptId": attempt_id, "problemId": p_dual,
                                          "language": "c", "sourceCode": "int main(){}"}, token=s)
    step("课程要求 c 时 c 提交通过", ok.get("code") == 200, ok.get("msg"))

    # 2 活动覆盖课程为 java：c 被拒、java 通过
    call("PUT", "/scj/activity", dict(activity_body, languages="java"), token=t)
    step("活动覆盖课程后 c 被拒",
         call("POST", "/scj/submission", {"attemptId": attempt_id, "problemId": p_dual,
                                          "language": "c", "sourceCode": "x"}, token=s).get("code") != 200,
         "见 msg")

    # 3 发布无交集题目集被拒，且消息点名题目
    bad = call("POST", "/scj/activity/%s/publish" % activity_java_only, token=t)
    step("语言无交集时发布被拒且含题名",
         bad.get("code") != 200 and "无交集" in str(bad.get("msg")), bad.get("msg"))

    # 4 已开考后改活动语言被拒
    locked = call("PUT", "/scj/activity", dict(activity_body, languages="python"), token=t)
    step("有人开考后语言限定锁定", "不可修改" in str(locked.get("msg")), locked.get("msg"))

    # 5 改课程不影响已发布活动（专验 L-7 固化，本轮最容易被漏的门）
    call("PUT", "/scj/course", dict(course_body, languages="python"), token=t)
    still_c = call("POST", "/scj/submission", {"attemptId": attempt_id, "problemId": p_dual,
                                               "language": "c", "sourceCode": "int main(){}"}, token=s)
    step("改课程默认后已发布活动仍按原要求判", still_c.get("code") == 200, still_c.get("msg"))

    # 6 客观题在"课程要 c"下照常可答
    obj = call("POST", "/scj/answer/save", {"attemptId": attempt_id, "problemId": p_single,
                                            "payload": "{\"key\":\"A\"}"}, token=s)
    step("客观题不受语言限定影响", obj.get("code") == 200, obj.get("msg"))

    # 7 越权语言不会静默产生提交：断言提交条数不变
    rows_before = call("GET", "/scj/submission/my?pageSize=100", token=s)["data"]["rows"]
    call("POST", "/scj/submission", {"attemptId": attempt_id, "problemId": p_dual,
                                     "language": "go", "sourceCode": "x"}, token=s)
    rows_after = call("GET", "/scj/submission/my?pageSize=100", token=s)["data"]["rows"]
    step("被拒的提交不留痕", len(rows_before) == len(rows_after),
         "%d vs %d" % (len(rows_before), len(rows_after)))
```

> 变量 `course_body / activity_body / p_dual / p_single / attempt_id / activity_java_only` 复用 `chain_e2e.py` 里已有的建课、建题、发布、开考段；实现时按该文件的既有命名接上，**不要新建第二套夹具流程**。第 7 条断言的是"条数"，不是"返回码"——返回码 500 也可能已经落库。

---

## 计划自检记录

**1. Spec 覆盖**：L-1/L-2→Task 2，L-3→Task 3+8，L-4→Task 8，L-5→Task 9，L-6/L-7→Task 8，L-8→Task 11，L-9→全局约束+Task 2 的 `blankCapIsFull`，L-10→Task 2/3/10，L-11→Task 11。§1 五个缺陷：缺陷 1/2→Task 4/5，缺陷 3→Task 2 的 `blankCapIsFull`（明确不动，靠上层收紧），缺陷 4→Task 12，缺陷 5→Task 11。§9.3 五行变异矩阵：前四行→Task 2/8/9，第五行"绕过权威服务"→Task 10 Step 5。

**2. 占位符**：初稿有四处占位（Task 4 两条测试、Task 6 的 `LANG_OPTIONS`、Task 8/9 的测试体、Task 12 的断言清单），已全部补成可抄写的代码或明确的具体断言。

**3. 类型一致**：`languagePolicy` 字段名在 Task 8/10 已统一；`allowedFor/requireAllowed/requireSupported` 三个签名在 Task 3 定义、Task 8/10/11 消费，一致。

**4. 与 spec 的命名差**：spec §9.1 只列了 `ActivityLanguageLockTest`，本计划实际新增 6 个测试类（另 5 个是 `LanguagePolicyTest`、`LanguagePolicyServiceTest`、`CourseLanguageTest`、`LanguageColumnMappingTest`、`ActivityPublishLanguageTest`、`SubmissionLanguageGateTest`）。写进度文档时按实际类名记，不要反过来删测试。

**5. 本计划新增的待办（须回写 spec §11）**：`frozen` 只能记"一份"要求，精确到每题的有效集需要 `scj_activity_problem.languages` 列。
