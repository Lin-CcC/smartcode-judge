# 三端骨架与端守卫（R1）Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 给学生端 / 教师端 / 管理员端建立**服务端强制**的端边界，并让三端各有独立首页与侧栏分组，URL 保持不变。

**Architecture:** 新增 `org.dromara.scj.portal` 包，内含纯函数式角色→端映射（`PortalResolver`）、方法/类级注解 `@ScjPortal`、Spring MVC 拦截器 `ScjPortalInterceptor`。拦截器在 Sa-Token 登录校验之后运行，未授权端一律返回 `R.fail(403, "无权访问该端")`。前端只消费 `/scj/portal/my` 的返回值决定落地端与侧栏分组，**不在前端复制角色映射**。

**Tech Stack:** Java 17、Spring Boot 3.5.15、Sa-Token 1.45.0、MyBatis-Plus 3.5.16、JUnit 5（surefire 3.5.3）、Vue 3.5 + Pinia + Element Plus 2.13.5、MySQL 8（本机 3307 / `ry-vue`）、Redis 7（6380）。

**Spec:** [docs/superpowers/specs/2026-10-29-three-portal-roles-registration-design.md](../specs/2026-10-29-three-portal-roles-registration-design.md) §3、§4、§8、§9。本计划只覆盖 R1；R2/R3 与 LLM M1~M3 各出独立计划（见 §依赖的后续计划）。

## Global Constraints

- 后端模块：只改 `apps/api/ruoyi-modules/scj`，**不改框架源码**（`ruoyi-common/*`、`ruoyi-system` 保持原样）。
- 前端：`apps/web`，Vite 端口 5180；后端端口 18080。
- 品牌文案固定为「智程云评 · 程序设计实验练习与考试平台」，任何页面与接口提示不得出现框架名。
- 角色键固定：`superadmin`（平台超管，复用框架）、`scj_org_admin`（院系管理员，本计划新增）、`scj_teacher`、`scj_student`。
- 端优先级固定：`ADMIN > TEACHER > STUDENT`。
- 回归底线：`.local/chain_e2e.py` 现有 **158** 条断言与 `.local/ui_e2e.mjs` 现有 **34** 条断言必须全绿，**只加不减**，不得为通过而放宽既有断言。
- 学生端 URL 一律不变（`/scj/my-*` 保持原路径），见下方「Spec 偏差」。
- 不记录学生 PII 与学生源码到文档、日志、截图。

## 环境事实（已实测，不是推断）

| 项 | 事实 | 命令 |
|---|---|---|
| JUnit 可跑 | `junit-platform-launcher:1.12.2` 已补齐来源记录，离线可跑，单测 0.085 s | 见下 |
| 测试必须带标签 | `apps/api/pom.xml:419` 配置 `<groups>${profiles.active}</groups>`，当前 profile 为 `dev`；**无 `@Tag("dev")` 的测试静默不执行**（实测 `Tests run: 0`） | 新测试类必须 `@Tag("dev")` |
| 默认跳过测试 | `apps/api/pom.xml:60` `<skipTests>true</skipTests>` | 必须显式 `-DskipTests=false` |
| 多模块 `-Dtest` 会炸 | 上游模块无匹配测试时 surefire 直接失败 | 必须加 `-Dsurefire.failIfNoSpecifiedTests=false` |
| 测试目录约定 | `apps/api/ruoyi-admin/src/test/java/org/dromara/test/`（已有 4 个示例类） | 新单测放这里 |
| 离线构建 | 其余依赖本地齐备，`-o` 可用 | `mvn -o ...` |

**跑单个测试类的完整命令（复制即用）：**

```bash
cd apps/api && mvn -o -pl ruoyi-admin -am \
  -Dtest=PortalResolverTest -DskipTests=false \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

**版本控制**：仓库已 `git init`，`.gitignore` 已补 `.local/`（含 JWT 令牌与 `mysql-data/`）、`.upstream/`（自带 `.git` 的上游快照）、`vibe_images/`。**提交身份尚未配置**（`git config user.name` 为空），首次提交前必须由人类伙伴提供姓名与邮箱，不得由代理代填。

## Spec 偏差（必须先读）

Spec §4.1 写的是"拆三棵菜单根"。实测发现：RuoYi 的子菜单完整 URL = 父路径 + 子路径，把「我的练习」等学生菜单从根 `scj` 移到新根会使其 URL 变为 `/scj-s/my-activity`，**打破全部 34 条 UI 断言、站内跳转（排名→提交记录带 query）与用户书签**，而换来的视觉分离用"侧栏按端分组渲染 + 服务端端守卫"同样能得到。

因此本计划：**保持单根与全部 URL 不变**，端归属改为 ① 服务端 `@ScjPortal` 守卫（真正的边界）② 前端按 `/scj/portal/my` 返回的端分组渲染侧栏。Spec §4.1 的"三棵根"改为"三棵逻辑分组"，需在 Task 9 回写 spec 记录此偏离及理由。

## Spec 覆盖与已知缺口

R1 只交付 spec 的端边界部分。逐条对照，**明确哪些不在本计划内**，避免"看起来做完了"：

| Spec 条目 | 本计划 | 说明 |
|---|---|---|
| §3 端守卫（`@ScjPortal` + 拦截器） | ✅ Task 1-4 | |
| §3 提权路径 ①（教师调审核接口） | ❌ | 审核接口在 Plan B 才存在，届时补断言 |
| §3 提权路径 ②（院系管理员读题目正文/源码） | ⚠️ 部分 | R1 后 `scj_org_admin` 只有 ADMIN 端，命中 TEACHER 接口一律 403，因此"读不到"已成立；但管理端统计接口尚未开放，Plan C 要新增 `Portal.TEACHER` 白名单之外的统计专属端并补断言 |
| §3 提权路径 ③④（授予管理角色、教师建学生号强制角色） | ❌ | Plan B |
| §3 提权路径 ⑤（非管理员提交 base_url） | ❌ | Plan D |
| §4.2 三套首页 | ⚠️ 变体 | 学生/教师共用一个组件按端渲染，管理端单独成文，理由见 Task 7 |
| §4.3 多角色侧栏只渲染当前端 | ⚠️ 延后 | R1 只有教师与学生菜单，且它们本就分属不同角色，单角色用户看不到跨端菜单；教师兼院系管理员的混合侧栏要等 Plan C 有了管理端菜单后才需要分组，届时补分组渲染与断言 |
| §8 数据可见边界 | ⚠️ 部分 | 同上② |
| §9.2 菜单迁移 SQL | ❌ 不做 | 单根方案不需要重挂，因此也没有"菜单重挂导致角色看不到菜单"的风险 |
| §11.1 端守卫双向断言 | ✅ Task 4 Step 3、Task 8 Step 3 | |

**R1 完成后的已知空档（不是缺陷，是尚未实现）**：`scj_org_admin` 角色存在但没有任何菜单授权，用该角色的账号登录会看到空侧栏与 `AdminHome` 的禁用卡片。因此 R1 **不创建任何院系管理员账号**，`.local/seed_scj.py` 只在 Plan B 里加。若有人在此之前手工建号并登录，看到空界面属预期，不要当成 bug 去"修侧栏"。

---

## Task 1: Portal 枚举与角色→端映射（纯逻辑，先红后绿）

**Files:**
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/Portal.java`
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/PortalResolver.java`
- Test: `apps/api/ruoyi-admin/src/test/java/org/dromara/test/PortalResolverTest.java`

**Interfaces:**
- Consumes: 无
- Produces: `enum Portal { STUDENT, TEACHER, ADMIN }`；`PortalResolver.allowed(Collection<String> roleKeys) -> Set<Portal>`；`PortalResolver.first(Set<Portal>) -> Portal`（可空）；常量 `PortalResolver.SUPER_ADMIN/ORG_ADMIN/TEACHER/STUDENT`

- [ ] **Step 1: 写失败的测试**

创建 `apps/api/ruoyi-admin/src/test/java/org/dromara/test/PortalResolverTest.java`：

```java
package org.dromara.test;

import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.PortalResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("三端骨架：角色到端的映射")
public class PortalResolverTest {

    @Test
    @DisplayName("学生角色只得到学习中心端")
    public void studentOnly() {
        assertEquals(Set.of(Portal.STUDENT), PortalResolver.allowed(List.of(PortalResolver.STUDENT)));
    }

    @Test
    @DisplayName("平台超管可同时进管理端与教师端")
    public void superAdminCoversTeacher() {
        assertEquals(Set.of(Portal.ADMIN, Portal.TEACHER), PortalResolver.allowed(List.of(PortalResolver.SUPER_ADMIN)));
    }

    @Test
    @DisplayName("院系管理员只有管理端，不含教师端")
    public void orgAdminIsAdminOnly() {
        assertEquals(Set.of(Portal.ADMIN), PortalResolver.allowed(List.of(PortalResolver.ORG_ADMIN)));
    }

    @Test
    @DisplayName("教师兼院系管理员得到两端")
    public void teacherAndOrgAdmin() {
        assertEquals(Set.of(Portal.TEACHER, Portal.ADMIN),
            PortalResolver.allowed(List.of(PortalResolver.TEACHER, PortalResolver.ORG_ADMIN)));
    }

    @Test
    @DisplayName("未知角色与空输入都不给任何端")
    public void unknownOrEmpty() {
        assertTrue(PortalResolver.allowed(List.of("test1")).isEmpty());
        assertTrue(PortalResolver.allowed(List.of()).isEmpty());
        assertTrue(PortalResolver.allowed(null).isEmpty());
    }

    @Test
    @DisplayName("默认端按 ADMIN > TEACHER > STUDENT")
    public void defaultOrdering() {
        assertEquals(Portal.ADMIN, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT, PortalResolver.TEACHER, PortalResolver.ORG_ADMIN))));
        assertEquals(Portal.TEACHER, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT, PortalResolver.TEACHER))));
        assertEquals(Portal.STUDENT, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT))));
        assertEquals(null, PortalResolver.first(Set.of()));
    }
}
```

- [ ] **Step 2: 跑测试，确认因"找不到符号"而失败**

Run: `cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=PortalResolverTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: BUILD FAILURE，报错含 `package org.dromara.scj.portal does not exist`

- [ ] **Step 3: 写最小实现**

创建 `Portal.java`：

```java
package org.dromara.scj.portal;

/**
 * 三端。学习中心（学生）、教学管理（教师）、平台管理（院系管理员与平台超管）。
 */
public enum Portal {
    STUDENT, TEACHER, ADMIN
}
```

创建 `PortalResolver.java`：

```java
package org.dromara.scj.portal;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * 角色键 → 端 的映射。服务端是唯一权威，前端只消费 /scj/portal/my 的结果，
 * 避免同一份映射在 Java 与 TS 两边各写一遍而漂移。
 */
public final class PortalResolver {

    public static final String SUPER_ADMIN = "superadmin";
    public static final String ORG_ADMIN = "scj_org_admin";
    public static final String TEACHER = "scj_teacher";
    public static final String STUDENT = "scj_student";

    private PortalResolver() {
    }

    public static Set<Portal> allowed(Collection<String> roleKeys) {
        Set<Portal> portals = EnumSet.noneOf(Portal.class);
        if (roleKeys == null) {
            return portals;
        }
        for (String key : roleKeys) {
            if (key == null) {
                continue;
            }
            switch (key) {
                case SUPER_ADMIN -> {
                    portals.add(Portal.ADMIN);
                    portals.add(Portal.TEACHER);
                }
                case ORG_ADMIN -> portals.add(Portal.ADMIN);
                case TEACHER -> portals.add(Portal.TEACHER);
                case STUDENT -> portals.add(Portal.STUDENT);
                default -> {
                }
            }
        }
        return portals;
    }

    public static Portal first(Set<Portal> portals) {
        if (portals == null || portals.isEmpty()) {
            return null;
        }
        if (portals.contains(Portal.ADMIN)) {
            return Portal.ADMIN;
        }
        if (portals.contains(Portal.TEACHER)) {
            return Portal.TEACHER;
        }
        return Portal.STUDENT;
    }
}
```

- [ ] **Step 4: 跑测试，确认 6 条全绿**

Run: 同 Step 2
Expected: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` 且 `BUILD SUCCESS`
若显示 `Tests run: 0`，说明 `@Tag("dev")` 漏了或被 surefire 过滤——**不得**改小测试数量来蒙混。

- [ ] **Step 5: 提交**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/PortalResolverTest.java
git commit -m "feat(portal): 角色到三端的映射与单测"
```

---

## Task 2: `@ScjPortal` 注解与拦截器

**Files:**
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/ScjPortal.java`
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/ScjPortalInterceptor.java`
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/ScjPortalConfig.java`
- Test: `apps/api/ruoyi-admin/src/test/java/org/dromara/test/PortalAnnotationCoverageTest.java`

**Interfaces:**
- Consumes: `Portal`, `PortalResolver.allowed(...)`
- Produces: `@ScjPortal({Portal.TEACHER})` 注解（类级或方法级，方法级优先）；`ScjPortalInterceptor`；`ScjPortalConfig`（`WebMvcConfigurer`，只拦 `/scj/**`）

- [ ] **Step 1: 写失败的测试（反射扫描：所有 scj 控制器都必须显式声明端归属）**

创建 `PortalAnnotationCoverageTest.java`。它不依赖 Spring 上下文，直接扫 classpath 上 `org.dromara.scj` 包里以 `Controller` 结尾的类：

```java
package org.dromara.test;

import cn.dev33.satoken.annotation.SaIgnore;
import org.dromara.scj.portal.ScjPortal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("三端骨架：控制器端归属声明完整")
public class PortalAnnotationCoverageTest {

    private static final String PKG_PATH = "org/dromara/scj";

    private static final List<Class<? extends Annotation>> MAPPINGS = List.of(
        GetMapping.class, PostMapping.class, PutMapping.class,
        DeleteMapping.class, PatchMapping.class, RequestMapping.class);

    @Test
    @DisplayName("每个对外接口都有类级或方法级 @ScjPortal，机器回调除外")
    public void everyEndpointDeclaresPortal() throws Exception {
        URL root = Thread.currentThread().getContextClassLoader().getResource(PKG_PATH);
        assertNotNull(root, "找不到 " + PKG_PATH + " 的编译产物");
        List<String> missing = new ArrayList<>();
        for (File f : collect(new File(root.getFile()))) {
            String fileName = f.getName();
            if (!fileName.endsWith("Controller.class") || fileName.contains("$")) {
                continue;
            }
            Class<?> type = Class.forName(toClassName(f.getAbsolutePath()));
            if (type.isAnnotationPresent(SaIgnore.class)) {
                continue; // 机器回调一类的免登录入口，不属于任何端
            }
            if (type.isAnnotationPresent(ScjPortal.class)) {
                continue; // 类级已声明
            }
            for (Method m : type.getDeclaredMethods()) {
                if (!isEndpoint(m)) {
                    continue; // 私有辅助方法不是对外接口，不该被要求标注
                }
                if (!m.isAnnotationPresent(ScjPortal.class)) {
                    missing.add(type.getName() + "#" + m.getName());
                }
            }
        }
        assertTrue(missing.isEmpty(), "以下对外接口缺 @ScjPortal：\n" + String.join("\n", missing));
    }

    private boolean isEndpoint(Method m) {
        return MAPPINGS.stream().anyMatch(m::isAnnotationPresent);
    }

    /** /.../classes/org/dromara/scj/portal/FooController.class -> org.dromara.scj.portal.FooController */
    private String toClassName(String absolutePath) {
        String normalized = absolutePath.replace('\\', '/');
        int idx = normalized.indexOf(PKG_PATH);
        return normalized.substring(idx).replace('/', '.').replaceAll("\\.class$", "");
    }

    private List<File> collect(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                out.addAll(collect(f));
            } else {
                out.add(f);
            }
        }
        return out;
    }
}
```

> 两个易错点已在此处理：① FQCN 必须从**文件路径**推导，不能对包名做 `substring` 截断（会切掉最后一个字符得到 `org.dromara.sc`）；② 只检查带请求映射注解的方法，`getDeclaredMethods()` 会把 `requireReadable()` 这类私有辅助方法一并取出，对它们要求 `@ScjPortal` 是错的。

- [ ] **Step 2: 跑测试，确认失败**

Run: `cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=PortalAnnotationCoverageTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: BUILD FAILURE，`找不到符号 ScjPortal`

- [ ] **Step 3: 写注解**

`ScjPortal.java`：

```java
package org.dromara.scj.portal;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明该控制器（或其中某个接口）属于哪些端。方法级优先于类级。
 * 未标注即视为未纳入端边界 —— 由 PortalAnnotationCoverageTest 强制补全，
 * 不给"忘了标"留成静默的越权口子。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface ScjPortal {
    Portal[] value();
}
```

- [ ] **Step 4: 写拦截器**

`ScjPortalInterceptor.java`：

```java
package org.dromara.scj.portal;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.json.JSONUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.domain.model.LoginUser;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.HashSet;
import java.util.Set;

/**
 * 端边界。响应刻意保持 HTTP 200 + body code 403，与框架 NotPermissionException 的
 * 全局处理一致，免得前端为这一种错误单独改判定。
 */
public class ScjPortalInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws Exception {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        ScjPortal ann = hm.getMethodAnnotation(ScjPortal.class);
        if (ann == null) {
            ann = hm.getBeanType().getAnnotation(ScjPortal.class);
        }
        if (ann == null || !StpUtil.isLogin()) {
            return true;
        }
        LoginUser loginUser = LoginHelper.getLoginUser();
        Set<String> roles = loginUser == null || loginUser.getRolePermission() == null
            ? Set.of() : new HashSet<>(loginUser.getRolePermission());
        Set<Portal> allowed = PortalResolver.allowed(roles);
        for (Portal portal : ann.value()) {
            if (allowed.contains(portal)) {
                return true;
            }
        }
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(R.fail(403, "无权访问该端")));
        return false;
    }
}
```

> 已核实：`LoginUser` 全限定名为 `org.dromara.common.core.domain.model.LoginUser`（字段 `rolePermission`，见 `LoginUser.java:98`）；`R.fail(int, String)` 存在（`R.java:70`）。不要改走 `StpUtil.getRoleList()`——那条路径依赖 `StpInterface` 实现，取值语义不同。

- [ ] **Step 5: 注册拦截器**

`ScjPortalConfig.java`：

```java
package org.dromara.scj.portal;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ScjPortalConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 必须早于框架的 Sa-Token 拦截器（SecurityConfig.java:51 未设 order，默认 0）。
        // 否则 @SaCheckPermission 会先拒掉跨端请求，返回框架文案而不是"无权访问该端"，
        // 端边界就退化成权限点的副产品，断言也无法证明是端在拦。
        registry.addInterceptor(new ScjPortalInterceptor())
            .addPathPatterns("/scj/**")
            .order(-100);
    }
}
```

未登录请求在这里会被 `StpUtil.isLogin()` 放行给后续框架拦截器处理，因此提前执行不会绕过登录校验。

- [ ] **Step 6: 编译通过（此时覆盖率测试仍会失败，属预期）**

Run: `cd apps/api && mvn -o -q -pl ruoyi-modules/scj -am -DskipTests compile`
Expected: 无输出，退出码 0

- [ ] **Step 7: 提交**

```bash
git add apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal \
        apps/api/ruoyi-admin/src/test/java/org/dromara/test/PortalAnnotationCoverageTest.java
git commit -m "feat(portal): @ScjPortal 注解与端边界拦截器"
```

---

## Task 3: 给现有 12 个控制器标注端归属

**Files:**（全部 Modify，路径前缀 `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/`）

- `course/controller/CourseController.java`、`course/controller/ClassController.java`
- `problem/controller/ProblemController.java`
- `activity/controller/ActivityController.java`
- `answer/controller/AnswerController.java`
- `submission/controller/SubmissionController.java`、`submission/controller/JudgeCallbackController.java`
- `grade/controller/GradeController.java`
- `stats/controller/StatsController.java`
- `llm/controller/LlmReviewController.java`
- `exam/controller/ExamController.java`
- `proctor/controller/ProctorController.java`

**Interfaces:**
- Consumes: `@ScjPortal`、`Portal`
- Produces: 每个 `/scj/**` 接口都有明确端归属；`JudgeCallbackController` 保持 `@SaIgnore` 不加端

- [ ] **Step 1: 类级标注（归属单一的控制器）**

按下表在类声明上加注解：

| 控制器 | 类级注解 | 说明 |
|---|---|---|
| `CourseController` | `@ScjPortal({Portal.TEACHER})` | 学生读课程走 `ClassController` 的 `my` 系列 |
| `ProblemController` | `@ScjPortal({Portal.TEACHER, Portal.STUDENT})` | 学生要读已发布题面 |
| `GradeController` | `@ScjPortal({Portal.TEACHER})` | 学生成绩另有接口 |
| `StatsController` | `@ScjPortal({Portal.TEACHER})` | 概览/排名/试卷分析都是教师侧 |
| `LlmReviewController` | `@ScjPortal({Portal.TEACHER})` | 评阅与终审 |
| `ExamController` | `@ScjPortal({Portal.TEACHER})` | 例外见 Step 2 |
| `ProctorController` | `@ScjPortal({Portal.TEACHER})` | 例外见 Step 2 |
| `AnswerController` | `@ScjPortal({Portal.STUDENT, Portal.TEACHER})` | `save`/`my` 学生，`review` 教师 |
| `SubmissionController` | `@ScjPortal({Portal.STUDENT, Portal.TEACHER})` | 学生提交，教师查列表 |
| `ActivityController` | 不标注 | 教师与学生接口混装，逐方法标（Step 2） |
| `ClassController` | 不标注 | 同上 |
| `JudgeCallbackController` | 不标注 | 已有 `@SaIgnore`，机器回调 |

- [ ] **Step 2: 方法级标注（混装控制器逐个点名）**

在 `ActivityController` 上：

```java
    @ScjPortal(Portal.TEACHER)
    @GetMapping("/list")
    public TableDataInfo<ScjActivity> list(...) { ... }

    @ScjPortal(Portal.STUDENT)
    @GetMapping("/my")
    public R<List<ScjActivity>> my() { ... }

    @ScjPortal(Portal.STUDENT)
    @PostMapping("/{id}/start")
    public R<ScjAttempt> start(...) { ... }

    @ScjPortal(Portal.STUDENT)
    @GetMapping("/{id}/my-attempt")
    public R<ScjAttempt> myAttempt(...) { ... }

    @ScjPortal(Portal.STUDENT)
    @PostMapping("/attempt/{attemptId}/submit")
    public R<ScjAttempt> submit(...) { ... }
```

其余教师接口（`add`/`edit`/`publish`/`close`/`remove`/`/{id}/problems`）统一加 `@ScjPortal(Portal.TEACHER)`。
`GET /{id}` 与 `GET /attempt/{attemptId}` 这类"教师看、学生也看"的接口标 `{TEACHER, STUDENT}`，其数据可见性仍由既有 `requireVisible()` 决定——**端守卫是粗边界，不替代权限点**。

在 `ClassController` 上：`join`、`my`、`members` 系列标 `Portal.STUDENT`；`add`、`list`、`addMembers`、`removeMember` 标 `Portal.TEACHER`。
在 `ExamController` 上：`checkIn` 与 `my` 标 `{TEACHER, STUDENT}`（学生自助签到）；其余标 `Portal.TEACHER`。
在 `ProctorController` 上：`heartbeat`、`report`、`my` 标 `Portal.STUDENT`；`board`、`incidents`、`handle` 标 `Portal.TEACHER`。
在 `AnswerController` 上：`save`、`my` 标 `Portal.STUDENT`；`review` 标 `Portal.TEACHER`。
在 `SubmissionController` 上：`submit`、`my`、`{id}`、`{id}/cases` 标 `Portal.STUDENT`；`activity/{id}`、`detail`、`rejudge` 标 `Portal.TEACHER`。

- [ ] **Step 3: 跑覆盖率测试，确认全绿**

Run: `cd apps/api && mvn -o -pl ruoyi-admin -am -Dtest=PortalAnnotationCoverageTest -DskipTests=false -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: `Tests run: 1, Failures: 0` 且 `BUILD SUCCESS`
若仍报缺 `@ScjPortal`，按消息里的 `类#方法` 逐条补齐，**不得**把方法名加进白名单跳过。

- [ ] **Step 4: 打包并重启后端**

```bash
powershell -NoProfile -ExecutionPolicy Bypass -File .local/stop_api.ps1
cd apps/api && mvn -o -q -pl ruoyi-admin -am -DskipTests package
cd .. && nohup "C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot/bin/java.exe" \
  -jar apps/api/ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev \
  > .local/boot24.out.log 2> .local/boot24.err.log &
```
Expected: 轮询 `curl -s -o /dev/null -w "%{http_code}" -X POST http://127.0.0.1:18080/auth/tenant/list -H "clientid: e5cd7e4891bf95d1d19206ce24a7b32e"` 返回 200

- [ ] **Step 5: 提交**

```bash
git add apps/api/ruoyi-modules/scj
git commit -m "feat(portal): 为全部 scj 控制器声明端归属"
```

---

## Task 4: 越权断言并入 HTTP 回归（双向验证）

**Files:**
- Modify: `.local/chain_e2e.py`（在 §15 考试段之后新增一段 `# 16. 三端边界`）

**Interfaces:**
- Consumes: 运行中的后端、`TOKENS["teacher"|"student"|"admin"|"outsider"]`
- Produces: 新增 8 条断言，套件规模 158 → 166

- [ ] **Step 1: 加断言**

在 `chain_e2e.py` 的 `# 超时自动交卷` 之前插入：

```python
    # 16. 三端边界（R1）：学生不得进教师端接口，教师不得进管理端接口
    _, r = call("GET", "/scj/stats/activity/%s/overview" % exam_id, token=s)
    step("student blocked from teacher stats", r.get("code") == 403 and "该端" in str(r.get("msg")), r.get("msg"))
    _, r = call("GET", "/scj/proctor/board?activityId=%s" % exam_id, token=s)
    step("student blocked from proctor board", r.get("code") == 403, r.get("code"))
    _, r = call("POST", "/scj/proctor/heartbeat", {"activityId": exam_id}, s)
    step("student heartbeat still allowed on own portal", r.get("code") == 200, r.get("msg"))
    _, r = call("GET", "/scj/course/my", token=s)
    step("student keeps own-course access", r.get("code") == 200, r.get("code"))
    _, r = call("GET", "/scj/exam/rooms", token=s)
    step("student blocked from exam admin api", r.get("code") == 403, r.get("code"))
    _, r = call("GET", "/scj/activity/list?pageSize=5", token=s)
    step("student blocked from activity list", r.get("code") == 403, r.get("code"))
    _, r = call("GET", "/scj/activity/list?pageSize=5", token=t)
    step("teacher keeps activity list", r.get("code") == 200 and isinstance(r.get("rows"), list), r.get("code"))
    _, r = call("GET", "/scj/stats/activity/%s/overview" % exam_id, token=t)
    step("teacher keeps own stats", r.get("code") == 200, r.get("msg"))
```

- [ ] **Step 2: 跑全量 HTTP 回归**

Run: `python .local/refresh_tokens.py && python .local/chain_e2e.py`
Expected: `CHAIN RESULT: 166/166 passed`（原 158 条一条都不能少）

- [ ] **Step 3: 变异注入，证明断言真的会红**

临时把 `ScjPortalInterceptor.preHandle` 第一行改成 `if (true) return true;`，重新打包重启后跑：
Run: `python .local/chain_e2e.py`
Expected: **失败**，且失败步骤名是上面 6 条越权断言之一（`student blocked from ...`）。看到失败才算证明；若仍 166/166 通过，说明断言是假的，必须停下来修断言而不是继续。

- [ ] **Step 4: 还原实现并复跑**

撤销 Step 3 的临时改动，重新打包重启，`python .local/chain_e2e.py`
Expected: `CHAIN RESULT: 166/166 passed`

- [ ] **Step 5: 提交**

```bash
git add .local/chain_e2e.py   # 注意：.local/ 已在 .gitignore 中，此文件不入库
git commit -m "test(portal): 三端越权断言并入链式回归" 2>/dev/null || echo "本目录不跟踪 .local，跳过提交"
```

---

## Task 5: `scj_org_admin` 角色与 `/scj/portal/my`

**Files:**
- Create: `apps/api/sql/scj_role_v6.sql`
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/vo/PortalInfoVo.java`
- Create: `apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal/PortalController.java`
- Modify: `.local/seed_scj.py`（幂等创建院系管理员账号，供后续计划使用）

**Interfaces:**
- Consumes: `PortalResolver.allowed/first`、`LoginHelper`
- Produces: `GET /scj/portal/my` → `R<PortalInfoVo>`，`PortalInfoVo { List<String> portals; String defaultPortal; }`（`portals` 值域为小写 `student|teacher|admin`）

- [ ] **Step 1: 角色 SQL（幂等）**

`apps/api/sql/scj_role_v6.sql`：

```sql
-- 院系管理员角色。幂等：已存在则不重复插入。
INSERT INTO sys_role (role_id, tenant_id, dept_id, role_name, role_key, role_sort, data_scope,
                      menu_check_strictly, dept_check_strictly, status, del_flag, create_dept, create_by, create_time)
SELECT 2115500000000000010, '000000', 103, '院系管理员', 'scj_org_admin', 4, 5, 1, 1, '0', '0', 103, 1, NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_key = 'scj_org_admin' AND del_flag = '0');
```

- [ ] **Step 2: 应用并验证**

```bash
export MYSQL_PWD=root
mysql --protocol=TCP -h 127.0.0.1 -P 3307 -u root --default-character-set=utf8mb4 -D "ry-vue" \
  < apps/api/sql/scj_role_v6.sql
mysql --protocol=TCP -h 127.0.0.1 -P 3307 -u root --default-character-set=utf8mb4 -D "ry-vue" \
  -e "select role_id,role_key,role_name from sys_role where role_key='scj_org_admin';"
```
Expected: 输出恰好 1 行，`role_id=2115500000000000010`。再执行一次第 1 步命令，Expected: 仍 1 行（幂等）。

- [ ] **Step 3: VO 与控制器**

`portal/vo/PortalInfoVo.java`：

```java
package org.dromara.scj.portal.vo;

import lombok.Data;

import java.util.List;

@Data
public class PortalInfoVo {
    /** 该用户可进入的端，小写：student|teacher|admin，按 ADMIN>TEACHER>STUDENT 排序 */
    private List<String> portals;
    /** 默认落地端 */
    private String defaultPortal;
    /** 登录名，供首页问候 */
    private String nickname;
}
```

`portal/PortalController.java`：

```java
package org.dromara.scj.portal;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.model.LoginUser;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.portal.vo.PortalInfoVo;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/portal")
@RequiredArgsConstructor
public class PortalController {

    /**
     * 当前用户可进入哪些端。前端据此决定落地页与侧栏分组，
     * 服务端仍由 ScjPortalInterceptor 兜底，不依赖前端诚实。
     */
    @GetMapping("/my")
    public R<PortalInfoVo> my() {
        LoginUser loginUser = LoginHelper.getLoginUser();
        Set<String> roles = loginUser == null ? Set.of() : loginUser.getRolePermission();
        Set<Portal> allowed = PortalResolver.allowed(roles);
        List<String> list = new ArrayList<>();
        for (Portal p : List.of(Portal.ADMIN, Portal.TEACHER, Portal.STUDENT)) {
            if (allowed.contains(p)) {
                list.add(p.name().toLowerCase());
            }
        }
        Portal first = PortalResolver.first(allowed);
        PortalInfoVo vo = new PortalInfoVo();
        vo.setPortals(list);
        vo.setDefaultPortal(first == null ? null : first.name().toLowerCase());
        vo.setNickname(loginUser == null ? "" : loginUser.getNickname());
        return R.ok(vo);
    }
}
```

- [ ] **Step 4: 打包重启并手验三种角色**

```bash
powershell -NoProfile -ExecutionPolicy Bypass -File .local/stop_api.ps1
cd apps/api && mvn -o -q -pl ruoyi-admin -am -DskipTests package
cd .. && nohup "C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot/bin/java.exe" \
  -jar apps/api/ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev \
  > .local/boot25.out.log 2> .local/boot25.err.log &
python .local/refresh_tokens.py
python - <<'EOF'
import sys;sys.path.insert(0,'.local')
from apic import call,j
for role in ("teacher","student","admin"):
    print(role, j(call("/scj/portal/my", role)))
EOF
```
Expected: `teacher → ["teacher"]`、`student → ["student"]`、`admin → ["admin","teacher"]`

- [ ] **Step 5: 提交**

```bash
git add apps/api/sql/scj_role_v6.sql apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/portal
git commit -m "feat(portal): 院系管理员角色与 /scj/portal/my"
```

---

## Task 6: 前端消费 portals（store + 路由守卫）

**Files:**
- Create: `apps/web/src/api/scj/portal.ts`
- Modify: `apps/web/src/store/modules/user.ts`（在 `roles` 旁增 `portals`/`defaultPortal`）
- Modify: `apps/web/src/permission.ts:20-60`（登录后落地端 + 跨端访问提示）

**Interfaces:**
- Consumes: `GET /scj/portal/my` → `{portals, defaultPortal, nickname}`
- Produces: `useUserStore().portals: string[]`、`useUserStore().defaultPortal: string`、`canEnter(portal: string): boolean`

- [ ] **Step 1: API 封装**

`apps/web/src/api/scj/portal.ts`：

```ts
import request from '@/utils/request';

export interface PortalInfo {
  portals: string[];
  defaultPortal?: string;
  nickname?: string;
}

export function myPortals(): Promise<{ data: PortalInfo }> {
  return request({ url: '/scj/portal/my', method: 'get' });
}
```

- [ ] **Step 2: store 增字段**

在 `apps/web/src/store/modules/user.ts` 的 `roles` 声明下方加：

```ts
  const portals = ref<string[]>([]); // 可进入的端：student|teacher|admin
  const defaultPortal = ref<string>('');
```

在 `getInfo()` 成功分支里（`roles.value = data.roles;` 之后）加：

```ts
      const p = await myPortals();
      portals.value = p.data.portals || [];
      defaultPortal.value = p.data.defaultPortal || '';
```

在 `logout()` 的清理里加 `portals.value = []; defaultPortal.value = '';`，并把 `portals`、`defaultPortal` 加进 `return { ... }` 导出。

- [ ] **Step 3: 路由守卫按端放行**

在 `apps/web/src/permission.ts` 生成路由之后、`next({...})` 之前插入端校验：

```ts
          const store = useUserStore();
          const want = (to.meta.portal as string) || '';
          if (want && !store.portals.includes(want)) {
            ElMessage.error('无权访问该端');
            next({ path: '/' });
            NProgress.done();
            break;
          }
```

并在 `to.path === '/'` 且已有 token 时，把落地路径改为按端首页（`/index` 保持不变，由首页组件按 `defaultPortal` 渲染，避免为三端新建三条路由导致菜单 URL 变化）。

- [ ] **Step 4: 类型检查**

Run: `cd apps/web && npx vue-tsc --noEmit -p tsconfig.json 2>&1 | head -20`
Expected: 无新增错误。若该命令在本工程不可用（plus-ui 未装 vue-tsc），改为 `npm run build:dev` 并确认构建成功——**不能跳过类型/构建检查直接说"应该没问题"**。

- [ ] **Step 5: 提交**

```bash
git add apps/web/src/api/scj/portal.ts apps/web/src/store/modules/user.ts apps/web/src/permission.ts
git commit -m "feat(portal): 前端消费服务端端信息"
```

---

## Task 7: 端首页与端标识（去掉硬编码角色）

**Files:**
- Create: `apps/web/src/views/scj/portal/AdminHome.vue`
- Modify: `apps/web/src/views/index.vue`（`:95` 硬编码角色数组 → 服务端端派生；`:6` 加端标识；`:158-169` 按端分流）

**Interfaces:**
- Consumes: `useUserStore().portals`、`useUserStore().defaultPortal`
- Produces: `portal`（`student|teacher|admin`）驱动首页渲染；多角色用户可见「切换端」条

**为什么不拆成三个组件文件**：`index.vue` 已按 `loadTeacher()`（`:128-144`）与 `loadStudent()`（`:145-157`）分块，模板共用分支标记（`:6`、`:22`、`:31`、`:44`、`:47`、`:62`）。拆成三份要复制约 120 行模板，换来的视觉差异用"端标识 + 按端取卡片集合"即可得到。管理端内容确实不同（审核/额度/评测资源），因此只单独成文 `AdminHome.vue`。此偏离回写 spec §4.2。

- [ ] **Step 1: 用服务端端信息替换硬编码判定**

把 `apps/web/src/views/index.vue:95`：

```ts
const isTeacher = computed(() => userStore.roles.some((r) => ['scj_teacher', 'superadmin', 'admin'].includes(r)));
```

改为：

```ts
// 端归属由服务端 /scj/portal/my 决定，前端不再复制角色→端映射（避免两处漂移）
const portal = computed(() => userStore.defaultPortal || 'student');
const isTeacher = computed(() => portal.value === 'teacher' || portal.value === 'admin');
```

- [ ] **Step 2: 端标识与切换条**

在模板首屏卡片头部（`:4-8` 的品牌描述段）加入端标识与多角色切换条：

```vue
        <el-tag class="mr10" size="small" :type="portalTagType">{{ portalLabel }}</el-tag>
        <el-button v-if="userStore.portals.length > 1" link type="primary" @click="cyclePortal">
          切换到{{ nextPortalLabel }}端
        </el-button>
```

脚本段补：

```ts
const portalLabels: Record<string, string> = { student: '学习中心', teacher: '教学管理', admin: '平台管理' };
const portalLabel = computed(() => portalLabels[portal.value] || portal.value);
const portalTagType = computed(() => (portal.value === 'admin' ? 'warning' : portal.value === 'teacher' ? 'success' : 'info'));
const nextPortalLabel = computed(() =>
  portalLabels[userStore.portals.find((p) => p !== portal.value) || ''] || '另一');
function cyclePortal() {
  const next = userStore.portals.find((p) => p !== portal.value);
  if (!next) return;
  userStore.defaultPortal = next;
  localStorage.setItem('scj-active-portal', next);
  router.go(0);
}
```

并在 `portal` 计算里优先读回用户选择：

```ts
const saved = localStorage.getItem('scj-active-portal') || '';
const portal = computed(() =>
  userStore.portals.includes(saved) ? saved : userStore.defaultPortal || 'student');
```

- [ ] **Step 3: 管理端首页组件**

`apps/web/src/views/scj/portal/AdminHome.vue`：只放三张**禁用态**入口卡（用户审核 / 模型与额度 / 评测资源），每张标注「由 R2/R3 计划实现」，不伪造任何数字。`index.vue` 在 `portal === 'admin'` 时渲染它：

```vue
    <AdminHome v-if="portal === 'admin'" />
    <template v-else>
      <!-- 原有学生/教师内容保持不动 -->
    </template>
```

- [ ] **Step 4: 手工验证三端外观**

```bash
MSYS_NO_PATHCONV=1 USER=teacher1 LOGIN_PW='Teacher@123' ROUTE='/index' SHOT=portal-teacher node .local/ui_shot.mjs
MSYS_NO_PATHCONV=1 USER=student1 LOGIN_PW='Student@123' ROUTE='/index' SHOT=portal-student node .local/ui_shot.mjs
```
Expected: 教师截图含「教学管理」端标识，学生截图含「学习中心」且**不含**「教学管理」；两者都不含框架名。管理端外观由 Plan C 完成后补图。

- [ ] **Step 5: 提交**

```bash
git add apps/web/src/views/index.vue apps/web/src/views/scj/portal
git commit -m "feat(portal): 首页按服务端端信息渲染并移除硬编码角色判定"
```

---

## Task 8: 全量回归与断言增量核对

**Files:**
- Modify: `.local/ui_e2e.mjs`（新增 4 条端相关断言）

**Interfaces:**
- Consumes: 运行中的前后端
- Produces: 套件规模 API 166、UI 38

- [ ] **Step 1: 加 UI 断言**

在 `ui_e2e.mjs` 教师登录段之后插入：

```js
    const portalText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('teacher landing shows 教学管理 portal', portalText.includes('教学管理'), portalText.slice(0, 160));
    log('teacher home has no admin-only data card', !portalText.includes('用户审核数据'), portalText.slice(0, 160));
```

在学生登录段之后插入：

```js
    const stuText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('student landing shows 学习中心 portal', stuText.includes('学习中心'), stuText.slice(0, 160));
    log('student sidebar hides teacher menus',
        !stuText.includes('题库管理') && !stuText.includes('监考台'), stuText.slice(0, 220));
```

- [ ] **Step 2: 跑 UI 套件**

Run: `python .local/refresh_tokens.py && python .local/ui_fixture.py && node .local/ui_e2e.mjs`
Expected: `UI RESULT: 38/38 passed`

- [ ] **Step 3: 变异注入验证 UI 断言不是摆设**

临时把 `PortalController.my()` 的 `vo.setPortals(list)` 改成固定返回三端，重启后跑 UI 套件。
Expected: **失败**（`student sidebar hides teacher menus` 变红）。随后还原。

- [ ] **Step 4: 复跑三套回归并记录读数**

```bash
python .local/chain_e2e.py                 # 期望 166/166
python .local/ui_fixture.py && node .local/ui_e2e.mjs   # 期望 38/38
python .local/live_demo.py                 # 期望监考台仍 8 行、告警口径不变
```
把三个读数写进 `docs/03-计划/实现进度与验证记录.md` §4.1/§4.2（含日期与"新增端边界断言"一句）。

- [ ] **Step 5: 提交**

```bash
git add docs/03-计划/实现进度与验证记录.md
git commit -m "docs: 记录三端骨架 R1 的回归读数"
```

---

## Task 9: 回写 spec 与文档

- [ ] **Step 1:** 在三端 spec §4.1 追加「实现偏离」小节，写明单根保留、URL 不变、端分组改由侧栏渲染，理由与影响面（见本计划「Spec 偏差」）。
- [ ] **Step 2:** `docs/03-计划/决策清单.md` 新增 DEC-15（端边界由服务端守卫承担，不做 URL 物理隔离）、DEC-17（平台超管复用 `superadmin`）。
- [ ] **Step 3:** `docs/02-设计/API接口规范.md` 增补 `GET /scj/portal/my` 契约与 `403 无权访问该端` 语义。
- [ ] **Step 4:** `README.md` / `docs/README.md` 状态行加"三端骨架已落地（R1）"。
- [ ] **Step 5:** `git add docs README.md && git commit -m "docs: 三端骨架决策与接口回写"`

---

## 依赖的后续计划（本计划不含，各自成文）

| 计划 | 覆盖 | 前置 |
|---|---|---|
| Plan B `2026-10-29-registration-approval.md` | R2 教师注册与审核、邀请码、批量建学生号 | Task 5（`scj_org_admin` 角色） |
| Plan C `2026-10-29-admin-console-r3.md` | R3 管理员端页面与报表、Worker 心跳 | Plan B |
| Plan D `2026-10-29-llm-gateway-m1.md` | LLM M1/R4：网关、目录、凭证、额度、台账、自定义大模型、评阅双模式 | Task 5 |
| Plan E `2026-10-29-student-ai-chat-m2.md` | LLM M2 学生答疑 | Plan D |
| Plan F `2026-10-29-teacher-ai-generate-m3.md` | LLM M3 教师出题 | Plan D |
