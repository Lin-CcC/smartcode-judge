# services/judge — 评测 Worker

> 状态：**开发版已实现并验证**（`worker.py`，2026-10-28）；生产沙箱执行器**未实现**  
> 技术：Python 3.11 标准库（内置极简 RESP 客户端，无需 redis-py）

## 当前实现（开发版）

- 消费两个 Redis 列表（`BRPOP` 多键阻塞）：
  - `scj:judge:queue`：正式评测，载荷由后端 `SubmissionService.create` 一次性下发（源码、时限、内存限、全部测试用例）。
  - `scj:judge:selftest:queue`：非计分自测，载荷带 `kind=selftest` 与 `selftestRunId`（`scj_selftest_run` 自增主键）。学生「运行样例」（`actorRole=student`、只含 `sampleFlag=Y`）与教师出题自测（`actorRole=teacher`、含隐藏点）共用这一条队列，结果落同一张表。
- 按语言编译/运行：Python 用当前解释器，C/C++ 调 `gcc`/`g++`（**本机未装则判 `CE`**），Java 用 `javac`/`java`。
- 逐用例比对输出（忽略行尾空白差异），聚合最坏判定；正式评测 `POST /scj/judge/callback`，非计分自测 `POST /scj/judge/selftest-callback`，请求头均为 `X-SCJ-Judge-Token`。
- 逐用例上报真实峰值内存 `memoryKb`：Windows 读进程 `PeakWorkingSetSize`，Linux 读 `/proc/<pid>/status` 的 `VmHWM`，10ms 采样；读数含解释器/JVM 自身基线（Python 约 9MB、JVM 更大），读数失败回落 0 且不影响判定。**这不是内存限的执行者**——Windows 下没有等价 cgroup/RLIMIT，超限需靠沙箱。
- 自测在 AC/WA 时**回传实际输出**（落表截断 2000 字符）供学生对照；正式评测不回传，避免泄题。
- 心跳：每 10 秒 `SET scj:judge:worker:heartbeat <json> EX 30`（独立线程与连接，长任务不会饿死心跳），后端「评测资源」卡按它判断在线/离线。
- 断线自动重连；单条任务异常不影响队列。自测走独立队列，积压时不会拖慢正式判题。

## 运行

```bash
# 依赖：后端 :18080、Redis :6380 已启动
python services/judge/worker.py

# 可覆盖的环境变量
SCJ_REDIS_HOST / SCJ_REDIS_PORT / SCJ_JUDGE_QUEUE
SCJ_JUDGE_SELFTEST_QUEUE / SCJ_JUDGE_HEARTBEAT_KEY
SCJ_JUDGE_CALLBACK / SCJ_JUDGE_SELFTEST_CALLBACK
SCJ_JUDGE_TOKEN / SCJ_PYTHON

# 不连 Redis 的自检：正式载荷 / 自测载荷 / 内存读数
python services/judge/worker.py --test
python services/judge/worker.py --test-selftest
python services/judge/worker.py --test-memory
```

## 与目标形态的差距

| 目标（M1+） | 现状 |
|---|---|
| 领取任务带租约 + 心跳，可从内部 API 拉取 | 直接消费队列载荷，无租约、无重投 |
| go-judge / isolate 隔离执行 | **在宿主机直接执行学生代码** |
| 幂等回传（评测任务表 + 重试） | 仅回调侧判 `finished` 跳过，无 `scj_judge_task` |

## 安全红线

- **禁止把当前 `worker.py` 部署到任何对外环境**：它在宿主机无隔离地执行学生代码，只允许在受控开发机运行。
- 禁止 `shell=True` 拼接用户输入。
- 禁止在生产使用 `local_process` 执行器。
- 沙箱必须无网络、非 root、限定 CPU/内存/进程/输出。
- 评测节点无公网出站。
- `SCJ_JUDGE_TOKEN` 生产必须由密钥管理注入，回调仅限内网来源。

## 关联文档

- [沙箱调研](../../docs/00-知识库/03-评测沙箱技术调研.md)
- [SDD](../../docs/02-设计/软件详细设计说明书.md) 第 6 章
- [API 规范](../../docs/02-设计/API接口规范.md) 第 12 章
