# 智程云评（SmartCode Judge）

面向高校程序设计类课程的**实验、练习与在线考试平台**：支持 C/C++、Python、Java 的在线编写、编译、评测、作业与考试，并在测试点自动判分之外提供**基于 LLM 的辅助评阅 + 人工复核**。

> **当前状态：四轮完善 + 三端骨架 R1 + 管理端聚合统计已落地（v0.8，2026-10-30）**
> RuoYi-Vue-Plus v5.6.2 已落地为 `apps/api`，业务代码集中在单模块 `ruoyi-modules/scj`。已实现并验证：六类题型（编程/判断/单选/多选/程序填空/主观）与客观题自动判分、练习/作业/考试三类活动、服务端计时与超时自动交卷、成绩统计与试卷分析（难度/区分度/得分率/选项分布）、成绩与排名 CSV 导出、主观题「LLM 建议 + 人工终审 + 调分留痕」、考试安排（考场/场次/自动分座/准考证/冲突校验）、**考场签到入场（学生自助 + 监考代签，未签到不得开考）**、**座位名册驱动的监考看板（缺考与签到未开考均显式可见）**与实时预警、按用户限流与并发补偿、**学生/教师/管理员三端首页（`GET /scj/portal/my` 服务端算端 + 跨端一律 403）**、**院系管理员只读聚合统计（`GET /scj/admin/stats/**`，排名剥提交句柄，题面/源码/详情仍 403）**。
> 验证：API 链式断言 **173/173**、端越权矩阵 **111 条（全部通过 / 0 缺口）**、界面断言 **46/46**、24 人并发压测 0 错（1 Worker 4.81 提交/秒、3 Worker 6.72 提交/秒）、**8 人现场考试走查**（每类告警各有真实触发者，见验证记录 §4.4b）。
> 仍缺：监考小程序客户端、真实模型接入（当前默认本地启发式建议器）、集中评测、沙箱执行器（评测仍在本机直跑，生产必须替换）、院系范围过滤与管理端报表导出（R3 其余）。
> 明细与复现步骤：[实现进度与验证记录](docs/03-计划/实现进度与验证记录.md)。
> 技术基线：**RuoYi-Vue-Plus 5.x 二次开发**（DEC-11=A）：通用系统能力复用框架，教学与评测业务自建。

---

## 1. 建设目标

| 目标 | 说明 |
|---|---|
| 教与学闭环 | 课程 → 班级 → 题目集/作业 → 提交 → 评测 → 成绩 → 学情分析 |
| 多语言评测 | 首期 C17 / C++17 / Python 3.11 / Java 17；架构可扩展到 Go、Rust、SQL |
| 在线考试 | 时间窗、自动保存、断线续考、服务端计时、强制交卷 |
| 考试安排与监考 | 场次/考场/座位/准考证/监考员排考与冲突校验；Web 监考台与监考小程序（签到/核验/上报） |
| LLM 评阅 | 对主观题、代码质量与思路给结构化建议；证据可追溯、默认本地模型、人工终审 |
| 私有化 | 默认数据不出校；单机 Compose 试点，K8s 作为后续演进 |
| 安全 | 不可信代码只在隔离沙箱执行；最小权限、全链路审计 |
| 少写通用代码 | 复用 RuoYi 的登录、RBAC、菜单、字典、OSS、日志、Excel、代码生成 |

## 2. 文档导航

| 文档 | 内容 |
|---|---|
| [文档总索引](docs/README.md) | 阅读顺序、文档状态、ID 约定 |
| [竞品分析：PTA / pintia.cn](docs/00-知识库/01-竞品分析-PTA.md) | 公开页面证据 + 授权账号只读走查、功能矩阵、可借鉴与差异点 |
| [领域术语表](docs/00-知识库/02-领域术语表.md) | 统一术语，避免“题目/试题/任务”混用 |
| [评测沙箱技术调研](docs/00-知识库/03-评测沙箱技术调研.md) | 隔离方案对比、资源限制、语言配置、容量模型 |
| [LLM 评阅方案](docs/00-知识库/04-LLM评阅方案.md) | Rubric、证据链、防注入、元评估、隐私 |
| [技术选型与 ADR](docs/00-知识库/05-技术选型与ADR.md) | 架构与关键选型的决策记录 |
| [合规与安全边界](docs/00-知识库/06-合规与安全边界.md) | 知识产权、个人信息、学术诚信、逆向边界 |
| [软件需求规格说明书（SRS）](docs/01-需求/软件需求规格说明书.md) | 角色、功能需求 ID、非功能需求、验收标准 |
| [软件详细设计说明书（SDD）](docs/02-设计/软件详细设计说明书.md) | C4 架构、模块、时序、状态机、安全、部署 |
| [数据库设计](docs/02-设计/数据库设计.md) | 表清单、核心 DDL、索引与租户隔离 |
| [API 接口规范](docs/02-设计/API接口规范.md) | REST 约定、端点清单、SSE、错误码 |
| [项目目录结构](docs/02-设计/项目目录结构.md) | monorepo 边界、命名、依赖规则 |
| [里程碑与实施路线](docs/03-计划/里程碑与实施路线.md) | M0–M4、估算、风险、验收门 |
| [实现进度与验证记录](docs/03-计划/实现进度与验证记录.md) | **已实现/已验证清单**、口径、复现步骤、与设计差异、上线前风险 |
| [决策清单](docs/03-计划/决策清单.md) | 待拍板的 A/B/C 选项与推荐 |

## 3. 建议技术基线

| 层 | 选型 | 说明 |
|---|---|---|
| **基础框架** | **RuoYi-Vue-Plus 5.x**（锁定 tag） | 复用登录、Sa-Token、RBAC、菜单、部门、字典、参数、OSS、操作日志、Excel、定时任务、代码生成 |
| Web | RuoYi-Vue-Plus `plus-ui`：Vue 3 + TypeScript + Vite + Pinia + Element Plus + Monaco Editor | 学生端 / 教师端 / 监考台 / 管理端同一工程，菜单与按钮权限沿用 `v-hasPermi` |
| 监考小程序 | uni-app（Vue 3 + TS）→ 微信小程序 | 只做签到/核验/上报；与 Web 共用 `/scj/proctor/**` |
| 业务 API | Java 17 + Spring Boot 3.x + Sa-Token + MyBatis-Plus + Redisson | 模块化单体；框架模块不改，业务模块 `scj-*` |
| 数据 | MySQL 8.0 + Redis 7 + MinIO（S3 兼容） | 事务数据 / 会话与缓存 / 代码与测试数据对象 |
| 评测 | Python 3.11 Worker + Linux 沙箱（go-judge / isolate / nsjail） | 与业务 API 解耦，按队列水平扩展 |
| LLM 评阅 | Python 3.11 + FastAPI + 本地 OpenAI 兼容模型（vLLM/Ollama） | 云端模型仅显式开启，默认不出校 |
| 查重 | Python token/AST 归一化 + Winnowing | P1，不进入首期 |
| 可观测 | OpenTelemetry + Prometheus + Grafana + Loki | 提交链路、评测队列、LLM 调用全链路 |
| 部署 | Docker Compose（开发/试点）/ Kubernetes（后续） | 评测节点独立池、默认无外网 |

> 选型理由、复用边界与替代方案见 [技术选型与 ADR](docs/00-知识库/05-技术选型与ADR.md)（ADR-003 / ADR-015）。
> **许可状态**：已拉取 RuoYi-Vue-Plus `v5.6.2`（commit `8136a01`），根 `LICENSE` 为 **MIT**；仍需保留版权声明、核对第三方 `NOTICE`，不删除框架文件头。详见 [合规与安全边界](docs/00-知识库/06-合规与安全边界.md)。
> 前端配套 `plus-ui` 的匹配 tag 为 `v5.6.2-v2.6.2`。
> 当前机器已有 Node 24.18、Python 3.11、JDK 17、Maven、Docker CLI；**Docker daemon 未启动、无 WSL 发行版、无本机 gcc/g++**，评测运行时需先补齐（见第 6 节）。

## 4. 目录结构（骨架）

```text
智能程序设计实验练习与考试平台/
├─ README.md
├─ .gitignore
├─ .editorconfig
├─ docs/                     # 设计基线与知识库（当前阶段的主产物）
│  ├─ 00-知识库/
│  ├─ 01-需求/
│  ├─ 02-设计/
│  └─ 03-计划/
├─ apps/
│  ├─ web/                   # plus-ui（Vue 3 前端：学生/教师/监考台）
│  ├─ proctor-miniapp/       # 监考小程序（uni-app，M3）
│  └─ api/                   # RuoYi 多模块后端
│     ├─ ruoyi-admin/
│     ├─ ruoyi-common/
│     ├─ ruoyi-modules/      # ruoyi-system/job/generator + **scj/**（M1：单模块，按域分包 course/problem/activity/submission/grade）
│     ├─ ruoyi-api/
│     └─ sql/                # scj_schema.sql + scj_menu.sql + scj_config.sql（+ v2/v3/v4/v7 升级脚本）
├─ services/
│  ├─ judge/                 # 评测 Worker + 沙箱适配
│  ├─ llm-grader/            # LLM 评阅服务
│  └─ similarity/            # 代码/文本查重（P1）
├─ packages/
│  └─ contracts/             # OpenAPI、JSON Schema、事件契约
├─ deploy/
│  ├─ compose/               # 本地/试点编排
│  └─ k8s/                   # 后续演进
├─ tests/
│  └─ e2e/                   # Playwright 端到端与验收脚本
└─ scripts/                  # 开发、迁移、压测、运维脚本
```

详细边界与命名规则见 [项目目录结构](docs/02-设计/项目目录结构.md)。

## 5. 首期范围（MVP）

- 框架落地：RuoYi-Vue-Plus 初始化、登录/角色/菜单/字典/OSS 跑通。
- 账户/组织、课程/班级、题库（判断/单选/多选/程序填空/编程/主观）、题目集与作业/考试。
- C/C++/Python/Java 在线编辑、样例自测、提交、异步评测、结果回放。
- 考试：时间窗、自动保存、断线续考、服务端计时、强制交卷。
- 考试安排：场次/考场/座位/准考证/监考员，自动分座与冲突校验（M2）。
- 监考：Web 监考台（状态/事件/签到核验）+ 监考小程序（签到/核验/上报，M3）；不做摄像头/人脸/录屏。
- 自动判分 + 教师复核 + LLM 评阅建议（人工终审）。
- 基础学情统计与审计日志；代码相似度作为 P1，不进入首期。
- 单机 Docker Compose 试点部署。

**明确不在 MVP**：多文件编程、数据库编程、交互题、ICPC 滚榜、摄像头/人脸/录屏监考、原生 App（监考小程序除外）、公开题库市场。完整边界见 SRS 第 8 章。

## 6. 环境前置（运行阶段）

| 依赖 | 当前状态 | 说明 |
|---|---|---|
| Node.js ≥ 20 | 已装 v24.18.0 | 前端与契约工具 |
| Python 3.11 | 已装 3.11.9 | 评测 Worker / LLM 服务 |
| JDK 17 + Maven | 已装 17.0.18 / 3.9.12 | 业务 API |
| Docker CLI | 已装 29.2.1 | **daemon 未运行**；M1 未依赖 Docker（DEC-10 偏离，待拍板） |
| WSL2 + Linux 发行版 | **未安装** | 引入 Linux 沙箱评测节点时才需要 |
| gcc/g++ | **未安装** | 因此 C/C++ 提交在本机判 `CE`；Python 已全链验证 |
| MySQL 8 | 本机实例，端口 **3307**，库 `ry-vue` | 未用 Docker，端口刻意避开默认 3306 |
| Redis 7 | 本机实例，端口 **6380** | 评测队列 `scj:judge:queue` |
| MinIO | 未部署 | 代码与测试数据暂存库字段 |
| RuoYi-Vue-Plus 源码 | **已获取** v5.6.2（commit `8136a01`）→ `apps/api`；plus-ui `v5.6.2-v2.6.2` → `apps/web` | 框架模块未改源码 |

### 本地启动（M1 实测路径）

```powershell
# 依赖：MySQL 3307（库 ry-vue）、Redis 6380
# 建库顺序（首次部署）：
#   1) apps/api/script/sql/ry_vue_5.X.sql        框架表与初始账号
#   2) apps/api/sql/scj_schema.sql               SCJ 业务表（已含 v2~v4、v7 的全部列与新表）
#   3) apps/api/sql/scj_menu.sql                 SCJ 菜单、scj_teacher/scj_student 角色与授权
#   4) apps/api/sql/scj_config.sql               会话有效期（12h / 空闲 2h）
#   5) apps/api/sql/scj_ui_cleanup.sql           隐藏框架演示菜单（可选，试点环境建议执行）
#   以上文件均幂等，可重复执行；老库升级按 scj_schema_v2.sql → v3 → v4 → v7 顺序补齐
#   （v5/v6 为 LLM 与三端角色设计预留，当前无对应脚本）。
cd apps/api; mvn -B -pl ruoyi-admin -am -DskipTests package
java -jar ruoyi-admin/target/ruoyi-admin.jar --spring.profiles.active=dev   # 后端 :18080
python services/judge/worker.py                                            # 评测 Worker
cd apps/web; npm run dev                                                   # 前端 :5180
```

开发档为跑通链路关闭了多租户、API 加密、验证码、Boot Admin、SnailJob；这些开关在生产前必须逐项评估恢复。
**在补齐沙箱、考试安排与监考之前，本系统只可用于内部开发与试评，不具备正式监考条件。**

## 7. 合规声明

- 本项目是**独立实现**，不复制 pintia.cn/PTA 的源码、题库、视觉资产或文案；竞品分析基于公开页面、公开产品描述，以及账号所有者授权的**只读**教师端走查。
- 不绕过登录、不批量抓取、不破解读者验证码、不抓取受版权保护的题目内容；走查中未执行任何新增/删除/修改/发布/重测/提交操作，文档不包含学生姓名、学号或源码。
- 学生代码与考试数据默认不出校；启用云端 LLM 必须由管理员显式开启并告知用户。
- LLM 评阅只提供建议，最终成绩由教师确认；保留模型版本、提示词版本、证据与人工覆盖记录。

详见 [合规与安全边界](docs/00-知识库/06-合规与安全边界.md)。

## 8. 下一步

1. 在 [决策清单](docs/03-计划/决策清单.md) 中确认 **DEC-11 基础框架**（建议 A：RuoYi-Vue-Plus）及部署/LLM 边界。
2. 评审 [SRS](docs/01-需求/软件需求规格说明书.md) 与 [SDD](docs/02-设计/软件详细设计说明书.md)。
3. 拉取并锁定 RuoYi-Vue-Plus tag，核对 `LICENSE`/`NOTICE`，初始化 MySQL/Redis，跑通框架登录。
4. 补齐 Docker/WSL2 或准备 Linux 评测节点，进入 M1“走通一条提交链路”。
