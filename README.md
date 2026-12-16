# 智程云评 · SmartCode Judge

高校程序设计实验、练习与考试平台。教师可以维护题目、参考解与测试用例，学生可以运行公开样例并提交程序。本仓库以教师提供的 RuoYi-Vue-Plus 5.6.2 工程为基础，保留平台代码、设计资料和回归脚本，供毕业设计协作开发。

[本地启动](#本地启动) · [题库质检入口](#题库质检入口) · [学生协作开发指南](docs/05-毕业设计/学生协作开发指南.md) · [平台文档](docs/README.md) · [原始基线说明](https://github.com/Lin-CcC/smartcode-judge/blob/7f2bc3c93cfa0664b82341c5866120ac836d151d/README.md)

> **仅限受控开发环境。** 现有 Worker 在宿主机执行程序，没有隔离沙箱。请只运行自己审查过的固定代码，勿接收外部提交或自动运行模型生成的代码。框架内置的示例密钥和默认账号均视为公开值。请勿把真实凭据、隐藏用例、学生源码或考试记录提交到本仓库。

## 先跑一个不需要数据库的测试

在仓库根目录运行，需要 Python 3.11 或 3.12，无需安装第三方库。

```sh
python -m unittest discover -s services/judge -v
```

[两项回归测试](services/judge/test_worker.py)直接调用现有 Worker 的 `execute`。题意是整数分数达到 60 分即及格。只测 59 和 61 分时，误写成 `> 60` 的程序也会通过。补测 60 分后，参考解输出 1，错误解输出 0。两个测试均应显示 `ok`。这一步不经过登录、Redis、回调或落库。

## 代码地图

| 要找什么 | 入口 |
| --- | --- |
| Java 17 / Spring Boot 启动模块 | [ruoyi-admin](apps/api/ruoyi-admin) · [开发配置](apps/api/ruoyi-admin/src/main/resources/application-dev.yml) |
| 题库、考试、成绩、评测与 LLM 网关 | [后端业务包](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj) · [Java 测试](apps/api/ruoyi-admin/src/test/java/org/dromara/test) |
| Vue 3 / TypeScript 前端 | [业务页面](apps/web/src/views/scj) · [请求封装](apps/web/src/api/scj) |
| 正式评测与非计分自测 | [Worker 说明](services/judge/README.md) · [执行器](services/judge/worker.py) |
| 可选的 Electron 考试客户端 | [客户端说明](apps/exam-client/README.md)，独立使用 npm |
| 平台设计与历史验证记录 | [需求](docs/01-需求) · [设计](docs/02-设计) · [历史验证记录](docs/03-计划/实现进度与验证记录.md) |
| 毕设协作 | [需求规格](docs/05-毕业设计/需求规格) · [实现骨架](docs/05-毕业设计/实现骨架/README.md) · [协作指南](docs/05-毕业设计/学生协作开发指南.md) |

`deploy/`、`packages/contracts/`、`services/llm-grader/` 等目录目前只有说明。根目录 [.local](.local) 保留了平台回归脚本，部分会写数据或修改账号，仅在隔离测试环境按需使用。UI 测试需要本地生成的 `ui_fixture.json`，由 `.local/ui_fixture.py` 生成，每个环境的记录 ID 都不同。

## 本地启动

准备 JDK 17、Maven 3.9+、Node.js 20.19+（本次使用 24）、pnpm 9+、Python 3.11 或 3.12、MySQL 8 和 Redis 7。先用 `mvn -v` 核对实际 Java 版本。C/C++ 评测另需 gcc/g++，Java 评测需能调用 javac 和 java。

### 1. 准备独立开发库

开发配置连接本机 MySQL **3307**、库 `ry-vue` 和 Redis **6380**。确认与本机配置一致。优先用环境变量覆盖本机差异，如 `SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD`。前端本地覆盖配置放在 `apps/web/.env.development.local`，所有 `VITE_*` 变量都可能出现在浏览器中。

首次安装使用**空库**。按[协作指南第 2.4 节](docs/05-毕业设计/学生协作开发指南.md)的导入顺序执行，下列文件相对仓库根目录。框架建表语句含普通 `CREATE TABLE`，已有数据库请先核对版本，切勿整套重跑。

1. [框架表与初始数据](apps/api/script/sql/ry_vue_5.X.sql)。
2. [业务基础表](apps/api/sql/scj_schema.sql)，随后按数字顺序执行 [apps/api/sql](apps/api/sql) 下的 `scj_schema_vN.sql`，N 依次取 `2, 3, 4, 7, 8, 9, 10, 11, 12, 13, 14`。其中 v8 建立参考解和自测表，v14 调整逐用例输出字段。
3. 在同一目录依次导入 `scj_menu.sql`、`scj_role_v6.sql`、`scj_menu_llm.sql`、`scj_menu_registration.sql`、`scj_config.sql`。可选运行 `scj_ui_cleanup.sql` 隐藏演示菜单。

毕业设计目录中的 SQL 是待评审的设计草案，跳过这些文件。不要复制他人的数据库目录、Redis 快照或登录状态。

### 2. 启动三个进程

以下每段使用一个新终端，均从仓库根目录开始。

**终端一** 启动 API，等待后端完成启动并监听 18080。

```sh
cd apps/api
mvn -B -pl ruoyi-admin -am -DskipTests package
java -jar ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev --server.address=127.0.0.1
```

**终端二** 在确认 Redis 仅承载可信开发任务后启动 Worker。

```sh
python services/judge/worker.py
```

**终端三** 启动 Web，默认访问 [本机 5180](http://127.0.0.1:5180)，`/dev-api` 由 Vite 代理到后端。

```sh
cd apps/web
pnpm install --frozen-lockfile
pnpm dev --host 127.0.0.1
```

联调时检查登录、评测资源页的 Worker 在线状态，再用自建题和固定参考解做一次教师自测，核对逐用例结果。检查正式提交时另用测试班级，勿把自测结果当作成绩。

## 题库质检入口

旧资料中的“课题一 / A / qa”对应现在的**基于对抗变异测试的编程题库质检智能体**。检索时按功能和包名定位。原“虚拟考生 / vexam”可供试题对抗测试参考，原“边界审计 / learn”与掌握度估计和知识图谱推荐的范围有差异，需重新核对数据和接口。保留原编号便于追溯。

1. 从[题库页面](apps/web/src/views/scj/problem/index.vue)和[前端请求](apps/web/src/api/scj/problem.ts)找到教师自测。后端 [SelftestController](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/selftest/controller/SelftestController.java) 接收 `POST /scj/problem/{id}/selftest`。
2. [SelftestService.startByTeacher](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/selftest/service/SelftestService.java) 校验题目归属，取已保存的全部用例。它允许传源码，未传时查参考解。[SelftestBo](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/selftest/domain/SelftestBo.java) 没有临时用例参数。
3. [JudgeRunQueue](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/common/JudgeRunQueue.java) 负责入队。非计分通道为 `scj:judge:selftest:queue`，结果经 [selftest-callback](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/selftest/controller/SelftestCallbackController.java) 回写。正式提交使用另一条队列。
4. **联调前需确认** [协作指南第 3.1 节](docs/05-毕业设计/学生协作开发指南.md)拟由教师提供的 `startForAgent` 在当前基线尚未实现。先与平台维护者约定临时用例 ID、输入与预期输出的留存、权限和任务预算。质检运行需与教师自测通过标记隔离，候选用例由教师复核后再采纳。

参考 [质检需求](docs/05-毕业设计/需求规格/01-课题一-对抗式题库质检智能体-需求规格说明书.md)、[质检设计](docs/05-毕业设计/需求规格/01-课题一-对抗式题库质检智能体-软件设计说明书.md) 和 [QA 增强接口草案](docs/05-毕业设计/实现骨架/api/qa-api-contract.yaml)。共享接口调整先记录契约、影响范围与验收方法，沿用已有判题通道和 [LLM 网关](apps/api/ruoyi-modules/scj/src/main/java/org/dromara/scj/llm/service/LlmGateway.java)。

## 提交前验证

本仓库默认分支是 `main`。原指南中的 Gitee 地址、分支名和旧课题编号请按实际仓库核对。改动对应模块后，在表中目录执行命令。涉及共享接口时，说明字段变化、兼容方式和联调结果。

| 目录 | 检查命令 |
| --- | --- |
| 仓库根目录 | `python -m unittest discover -s services/judge -v` |
| `apps/api` | `mvn -B -pl ruoyi-admin -am "-DskipTests=false" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dtest=JudgeRunQueueTest,SelftestFlowTest,SelftestBadgeTest,SelftestSweepTest,ProblemSolutionTest,FunctionHarnessTest" test` |
| `apps/web` | `pnpm install --frozen-lockfile` 后执行 `pnpm build:prod` |
| `apps/exam-client` | `npm ci` 后依次执行 `npm test`、`npm run typecheck` 和 `npm run build` |

框架许可见 [后端 LICENSE](apps/api/LICENSE)、[前端 LICENSE](apps/web/LICENSE)。平台资料使用范围见[合规与安全边界](docs/00-知识库/06-合规与安全边界.md)。
