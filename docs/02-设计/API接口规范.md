# API 接口规范

> 项目：智程云评（SCJ）  
> 版本：v0.3（2026-10-28）  
> 风格：REST + JSON；业务接口统一 `/scj` 前缀；内部接口 `/internal`  
> 基础框架：RuoYi-Vue-Plus 5.x（`/auth/**`、`/system/**`、`/monitor/**` 复用）  
> 契约源：`packages/contracts/openapi/scj-api.yaml`（待生成）  
> 关联：[SRS](../01-需求/软件需求规格说明书.md)、[SDD](软件详细设计说明书.md)、[数据库设计](数据库设计.md)

---

## 1. 通用约定

### 1.1 基础

| 项 | 约定 |
|---|---|
| Base URL | 开发 `http://localhost:18080`（`application-dev.yml` 中 `server.port`，为避开本机其他服务而改用非默认端口）；生产经 Nginx 统一前缀（如 `/prod-api`）转发 |
| 路由分组 | 框架 `/auth/**` `/system/**` `/monitor/**` `/resource/**`；业务 `/scj/**`；内部 `/internal/**` |
| 编码 | UTF-8；`Content-Type: application/json` |
| 时间 | ISO-8601 UTC，毫秒精度，如 `2026-10-28T07:19:51.000Z` |
| ID | 字符串化整数（避免 JS 精度问题） |
| 认证 | `Authorization: Bearer <token>`（Sa-Token 会话令牌） |
| 请求 ID | 响应头 `X-Request-Id`；客户端可传 `X-Request-Id` |
| 幂等 | 写接口支持 `Idempotency-Key` 或业务幂等键 |
| 追踪 | 支持 W3C `traceparent` |

> **路径约定**：第 4–11 节为了可读性省略统一前缀 `/scj`。例如 `GET /activities` 的实际路径是 `GET /scj/activities`；`GET /system/user` 属于框架接口，不加前缀。

### 1.2 响应包裹（沿用 RuoYi `R`）

成功：

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": { }
}
```

失败：

```json
{
  "code": 40905,
  "msg": "考试已结束，无法提交",
  "data": { "deadlineAt": "2026-10-28T08:00:00.000Z" }
}
```

- `code=200` 为成功；非 200 为业务错误码（5 位数字，见第 2 节），HTTP 状态码同时按语义返回。
- `data` 允许为 `null`；错误详情放 `data`，不塞进 `msg`。
- 不在响应体重复 `requestId`；统一使用响应头 `X-Request-Id`。
- 下文业务接口示例默认只展示 `data` 内容；分页与错误示例展示完整包裹。

### 1.3 分页（沿用 RuoYi `TableDataInfo`）

请求：`?pageNum=1&pageSize=20`（`pageSize` 最大 100）。

响应：

```json
{
  "code": 200,
  "msg": "查询成功",
  "rows": [],
  "total": 69
}
```

> 列表接口统一返回 `rows/total`，前端直接复用 `startPage` 与分页组件；不使用 `items/page/pageSize`。

### 1.4 排序与筛选

- 列表默认按 `createdAt DESC`；排名按业务规则。
- 筛选用扁平参数：`?status=published&type=exam&keyword=接口`。
- 排序参数沿用框架 `orderByColumn` / `isAsc`，仅允许白名单字段。

### 1.5 版本与兼容

- 业务接口以 `/scj` 分组；破坏性变更通过新增版本号字段或新端点过渡，不轻易改路径。
- 新增字段向后兼容；删除/改语义需在契约中标注 `deprecated` 并保留一个学期。
- 前端类型由 OpenAPI 生成，禁止手写重复类型。

### 1.6 已实现端点清单（M1，经端到端验证）

下表是**当前代码里真实存在并已跑通**的端点；本文其余章节仍含 M2/M3 的设计目标，未实现者不在此列。

| 域 | 端点 | 权限 |
|---|---|---|
| 课程/班级 | `GET /scj/course/list`、`GET /scj/course/my`、`GET /scj/course/{id}`、`POST/PUT /scj/course`、`DELETE /scj/course/{ids}`、`GET/POST /scj/course/{id}/class`、`POST /scj/class/join`、`GET/POST /scj/class/{id}/member` | 建课需 `scj:course:edit`；入群仅需登录 |
| 题库 | `GET /scj/problem/list`、`GET /scj/problem/{id}`、`GET /scj/problem/{id}/samples`、`GET /scj/problem/{id}/cases`、`POST/PUT /scj/problem`、`POST /scj/problem/{id}/publish`、`DELETE /scj/problem/{ids}` | 写与隐藏用例需 `scj:problem:edit` + 属主 |
| 活动 | `GET /scj/activity/list`、`GET /scj/activity/my`、`GET /scj/activity/{id}`、`GET /scj/activity/{id}/problems`、`POST/PUT /scj/activity`、`POST /scj/activity/{id}/publish`、`POST /scj/activity/{id}/close`、`DELETE /scj/activity/{id}`、`POST /scj/activity/{id}/start`、`GET /scj/activity/{id}/my-attempt`、`POST /scj/activity/attempt/{attemptId}/submit`、`GET /scj/activity/attempt/{attemptId}` | 写需 `scj:activity:edit`；列表需 `scj:activity:list` |
| 提交与评测 | `POST /scj/submission`、`GET /scj/submission/{id}`、`GET /scj/submission/{id}/cases`、`GET /scj/submission/{id}/detail`、`GET /scj/submission/list?attemptId=`、`GET /scj/submission/my`、`GET /scj/submission/activity/{activityId}`、`POST /scj/submission/{id}/rejudge`、`POST /scj/judge/callback` | 读为本人/该活动教师/管理员；全班列表需 `scj:activity:list`；重测需 `scj:activity:edit`；回调走 `X-SCJ-Judge-Token` |
| 成绩 | `GET /scj/grade/my`、`GET /scj/grade/activity/{activityId}`、`POST /scj/grade/activity/{activityId}/publish` | 发布需 `scj:grade:publish` + 该活动教师 |
| 统计分析 | `GET /scj/stats/activity/{activityId}/overview`、`GET /scj/stats/activity/{activityId}/ranking`、`POST /scj/stats/activity/{activityId}/recompute`、`GET /scj/stats/problem?ids=` | 前三者需 `scj:activity:list` 且通过 `requireTeacher`；通过率仅需登录 |

与本文设计稿的口径差异（以实现为准，待评审回写）：分页参数沿用框架 `pageNum/pageSize/orderByColumn/isAsc`；`TableDataInfo` 的 `rows/total` 在响应**顶层**而非 `data` 内；布尔位（`sample_flag`、`published`）用 `Y`/`N` 而非 `0`/`1`；评测回调为**同步入队 + 异步回调**，尚无 `internal` 前缀与租约接口。

---

## 2. 错误码

业务码为 5 位数字：前 3 位对齐 HTTP 状态，后 2 位为序号。客户端按 `code` 分支，不解析 `msg`。

| 业务码 | HTTP | 名称 | 含义 | 客户端处理 |
|---|---|---|---|---|
| 200 | 200 | `OK` | 成功 | — |
| 40001 | 400 | `VALIDATION_FAILED` | 参数校验失败 | 展示字段错误 |
| 40101 | 401 | `AUTH_INVALID_CREDENTIALS` | 账号或密码错误 | 提示，不区分账号是否存在 |
| 40102 | 401 | `AUTH_TOKEN_INVALID` | 令牌无效/过期/被踢下线 | 清会话并跳登录 |
| 42301 | 423 | `AUTH_ACCOUNT_LOCKED` | 账号锁定 | 提示剩余时间 |
| 40301 | 403 | `AUTH_FORBIDDEN` | 无权限 | 提示无权限 |
| 40401 | 404 | `RESOURCE_NOT_FOUND` | 资源不存在或无权限 | 提示不存在 |
| 40901 | 409 | `CONFLICT_VERSION` | 乐观锁冲突 | 拉取最新版本 |
| 40902 | 409 | `CONFLICT_DUPLICATE` | 重复提交/重复资源 | 返回已有结果 |
| 40903 | 409 | `ACT_NOT_OPEN` | 活动未开放 | 展示开放时间 |
| 40904 | 409 | `ACT_CLOSED` | 活动已关闭 | 禁止提交 |
| 40905 | 409 | `ACT_TIME_UP` | 超过截止时间 | 自动交卷提示 |
| 40302 | 403 | `ACT_NOT_ASSIGNED` | 未被授权 | 提示联系教师 |
| 40906 | 409 | `ACT_ATTEMPT_LIMIT` | 作答次数用尽 | 禁止再开始 |
| 42901 | 429 | `SUB_LIMIT_EXCEEDED` | 提交次数/频率超限 | 展示剩余冷却 |
| 41301 | 413 | `SUB_CODE_TOO_LARGE` | 代码超过大小限制 | 提示上限 |
| 42201 | 422 | `SUB_LANGUAGE_NOT_ALLOWED` | 语言不允许 | 仅显示可选语言 |
| 50301 | 503 | `JUDGE_UNAVAILABLE` | 评测节点全部不可用 | 提示稍后重试/已入队 |
| 40907 | 409 | `GRD_ALREADY_PUBLISHED` | 成绩已发布 | 先取消发布 |
| 40908 | 409 | `EXAM_SCHEDULE_CONFLICT` | 排考冲突 | 展示 `conflicts[]` 并定位 |
| 40909 | 409 | `EXAM_SESSION_PUBLISHED` | 场次已发布，座位/准考证已固化 | 走变更流程 |
| 40303 | 403 | `PROCTOR_NOT_ASSIGNED` | 非本场次监考员 | 提示无权限 |
| 50302 | 503 | `LLM_DISABLED` | LLM 功能未开启 | 隐藏入口 |
| 50201 | 502 | `LLM_FAILED` | 模型调用/校验失败 | 稍后重试或人工 |
| 42902 | 429 | `RATE_LIMITED` | 通用限流 | 退避 |
| 50000 | 500 | `SYS_INTERNAL` | 未预期错误 | 展示 requestId |

> 安全要求：`40301` 与 `40401` 不得泄露资源是否存在。

---

## 3. 认证与账户（复用框架）

### 3.1 登录

```http
POST /auth/login
Content-Type: application/json
```

```json
{
  "clientId": "e5cd7e4891bf95d1d19206ce24a7b32e",
  "grantType": "password",
  "tenantId": "000000",
  "username": "2500413124",
  "password": "********"
}
```

> `clientId` 对应框架 `sys_client.client_id`。Web 与监考小程序各用一条客户端记录（如 `web`、`miniapp`），由管理员在框架内配置；小程序令牌与 Web 令牌互不通用。

响应：

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "access_token": "eyJ...",
    "expire_in": 43200
  }
}
```

> 字段名沿用框架 `LoginVo`（`access_token` / `expire_in`）。前端登录后立即调用 `GET /system/user/getInfo` 获取用户、角色与权限。

### 3.2 登出

```http
POST /auth/logout
Authorization: Bearer ...
```

服务端删除会话并返回 200；无刷新令牌流程。

### 3.3 当前用户（框架）

```http
GET /system/user/getInfo
Authorization: Bearer ...
```

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "user": { "userId": 10001, "userName": "2500413124", "nickName": "张三", "deptId": 103 },
    "roles": ["student"],
    "permissions": ["scj:activity:read", "scj:submission:submit"]
  }
}
```

### 3.4 修改密码（框架）

```http
PUT /system/user/profile/updatePwd
{ "oldPassword": "...", "newPassword": "..." }
```

规则：长度 ≥ 10，包含大小写/数字/符号中的 3 类；不得与旧密码相同。首次登录强制改密由前端依据 `pwdUpdateDate` 判断并拦截。

### 3.5 SCJ 用户上下文

```http
GET /scj/me/context
```

```json
{
  "mustChangePassword": false,
  "courses": [{ "id": "2001", "name": "程序设计基础", "role": "student" }],
  "teacherPermissions": []
}
```

### 3.6 服务端时间

```http
GET /scj/system/time
```

```json
{ "serverTime": "2026-10-28T07:19:51.000Z", "timezone": "Asia/Shanghai" }
```

> 学生端每 60 秒校准一次；倒计时以此为准。

---

## 4. 课程与班级

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| GET | `/courses` | 我参与的课程 | 全部 |
| POST | `/courses` | 创建课程 | 教师 |
| GET | `/courses/{id}` | 课程详情 | 成员 |
| PATCH | `/courses/{id}` | 修改课程 | 负责人 |
| GET | `/courses/{id}/classes` | 班级列表 | 教师 |
| POST | `/courses/{id}/classes` | 创建班级 | 教师 |
| GET | `/classes/{id}/members` | 成员列表 | 教师 |
| POST | `/classes/{id}/members/import` | CSV 导入 | 教师 |
| DELETE | `/classes/{id}/members/{userId}` | 移除成员 | 教师 |
| POST | `/courses/{id}/teachers` | 添加助教 | 负责人 |

**CSV 导入**：

```http
POST /classes/{id}/members/import
Content-Type: multipart/form-data
file=@students.csv
```

CSV 列：`student_no,name`（可选 `initial_password`）。响应：

```json
{
  "total": 35,
  "created": 30,
  "updated": 3,
  "failed": 2,
  "errors": [
    { "line": 12, "studentNo": "2500413000", "reason": "学号重复" }
  ]
}
```

---

## 5. 题目与测试点

### 5.1 列表/创建

```http
GET /problems?type=PROGRAMMING&keyword=接口&pageNum=1&pageSize=20
```

```json
{
  "code": 200,
  "msg": "查询成功",
  "rows": [
    {
      "id": "3001",
      "type": "PROGRAMMING",
      "title": "构造 Vehicle 与 Car 类",
      "difficulty": 3,
      "status": "published",
      "currentVersionNo": 2,
      "tags": ["类与对象", "继承"],
      "updatedAt": "2026-10-28T06:00:00.000Z"
    }
  ],
  "total": 43
}
```

```http
POST /problems
```

```json
{
  "type": "PROGRAMMING",
  "title": "A+B Problem",
  "difficulty": 1,
  "tags": ["入门"]
}
```

### 5.2 详情与编辑

```http
GET /problems/{id}
```

返回当前版本完整内容（教师可见隐藏测试点）。

```http
PUT /problems/{id}
```

```json
{
  "baseVersionNo": 2,
  "statementMd": "...",
  "inputSpecMd": "...",
  "outputSpecMd": "...",
  "constraintsMd": "...",
  "timeLimitMs": 1000,
  "memoryLimitMb": 256,
  "languages": ["c", "cpp", "python", "java"],
  "judgeMode": "standard",
  "comparatorConfig": { "ignoreTrailingSpaces": true },
  "partialScoring": true,
  "samples": [
    { "input": "1 2\n", "output": "3\n", "explanation": "" }
  ],
  "referenceSolutionMd": "..."
}
```

行为：

- 草稿：原地更新。
- 已发布：**创建新版本**，返回 `{ "versionNo": 3 }`；`baseVersionNo` 不匹配 → 409。

### 5.3 测试点

```http
PUT /problem-versions/{vid}/testcases
```

```json
{
  "testCases": [
    { "ordinal": 1, "name": "sample1", "input": "1 2\n", "output": "3\n", "score": 0, "isSample": true },
    { "ordinal": 2, "name": "t1", "input": "...", "output": "...", "score": 20, "isSample": false }
  ]
}
```

- 整组替换（草稿版本）；已发布版本禁止修改。
- 大文件使用 `inputRef/outputRef`（先调 `/files/presign` 上传）。

### 5.4 试运行

```http
POST /problems/{id}/dry-run
```

```json
{ "language": "cpp", "sourceCode": "#include...", "stdin": "1 2\n" }
```

返回：`{ "verdict": "AC", "stdout": "3\n", "timeMs": 12, "memoryKb": 3200, "stderr": "" }`。

- 仅教师；同步执行，超时 10s；不落提交表。
- 若 `stdin` 为空，使用第一个样例输入。

### 5.5 发布/归档

```http
POST /problems/{id}/publish
```

校验：题面非空、编程题至少 1 个启用测试点、样例输出不违反格式。

```http
POST /problems/{id}/archive
```

归档后不可被新活动引用；历史活动不受影响。

---

## 6. 活动管理

### 6.1 创建/编辑

```http
POST /activities
```

```json
{
  "courseId": "2001",
  "type": "exam",
  "title": "期中考试",
  "description": "闭卷，允许查阅语言文档",
  "startAt": "2026-11-10T01:00:00.000Z",
  "endAt": "2026-11-10T03:00:00.000Z",
  "durationMinutes": 90,
  "latePolicy": "deny",
  "attemptLimit": 1,
  "maxSubmissionsPerProblem": 20,
  "scoringPolicy": "best",
  "resultVisibility": "after_close",
  "allowSelfTest": true
}
```

### 6.2 组卷

```http
POST /activities/{id}/problems
```

```json
{
  "items": [
    { "problemId": "3001", "score": 10, "ordinal": 1 },
    { "problemVersionId": "3105", "score": 15, "ordinal": 2 }
  ]
}
```

- 传 `problemId` 时使用其当前版本；活动发布后锁定版本。
- 返回 `activityProblemId` 列表。

### 6.3 授权

```http
POST /activities/{id}/assignments
```

```json
{ "targetType": "class", "targetId": "4001" }
```

或：

```json
{ "targetType": "access_code", "accessCode": "JAVA-2026", "expiresAt": "2026-11-10T03:00:00.000Z" }
```

> 访问码只存哈希；响应中仅返回一次明文。

### 6.4 发布/关闭/复制

```http
POST /activities/{id}/publish
POST /activities/{id}/close
POST /activities/{id}/duplicate
```

发布校验失败返回 422 + `details.violations[]`：

```json
{
  "violations": [
    { "code": "NO_TEST_CASE", "problemId": "3001", "message": "编程题至少需要 1 个启用测试点" },
    { "code": "NO_ASSIGNMENT", "message": "至少绑定 1 个班级或访问码" }
  ]
}
```

### 6.5 教师视图

```http
GET /activities/{id}/stats
```

```json
{
  "problemCount": 43,
  "totalScore": 610,
  "assignedCount": 69,
  "startedCount": 66,
  "submittedCount": 61,
  "averageScore": 78.4,
  "highestScore": 100,
  "lowestScore": 12,
  "problemStats": [
    { "problemId": "3001", "title": "A+B", "attempted": 60, "passed": 52, "passRate": 0.867, "avgAttempts": 2.3 }
  ]
}
```

> 通过率口径：`passed = 至少一次 AC 的人数`；`attempted = 至少一次提交的人数`。

### 6.6 考试安排（EXM）

**考场**

```http
POST /exam/rooms
GET  /exam/rooms?status=active&pageNum=1&pageSize=20
PUT  /exam/rooms/{id}
```

```json
{
  "campus": "主校区",
  "building": "计算机楼",
  "roomNo": "A305",
  "capacity": 60,
  "equipment": "60 台 PC，已装浏览器",
  "status": "active"
}
```

**场次**

```http
POST /exam/sessions
GET  /exam/sessions?activityId=5001&pageNum=1&pageSize=20
GET  /exam/sessions/{id}
```

```json
{
  "activityId": "5001",
  "roomId": "9001",
  "startAt": "2026-11-10T01:00:00.000Z",
  "endAt": "2026-11-10T03:00:00.000Z",
  "capacity": 60
}
```

**分座与监考员**

```http
POST /exam/sessions/{id}/seats:auto
PUT  /exam/sessions/{id}/seats
POST /exam/sessions/{id}/invigilators
```

```json
{ "strategy": "student_no_snake" }
```

```json
{
  "items": [
    { "userId": "1001", "seatNo": "A-01" },
    { "userId": "1002", "seatNo": "A-02" }
  ]
}
```

```json
{
  "items": [
    { "userId": "2001", "role": "chief" },
    { "userId": "2002", "role": "patrol" }
  ]
}
```

**冲突检查与发布**

```http
GET  /exam/sessions/{id}/conflicts
POST /exam/sessions/{id}/publish
POST /exam/sessions/{id}/close
```

冲突返回 `40908`：

```json
{
  "code": 40908,
  "msg": "排考冲突",
  "data": {
    "conflicts": [
      { "type": "student_overlap", "userId": "1001", "sessionIds": ["9101", "9102"] },
      { "type": "room_overlap", "roomId": "9001", "sessionIds": ["9101", "9103"] },
      { "type": "capacity_exceeded", "sessionId": "9101", "capacity": 60, "assigned": 63 }
    ]
  }
}
```

- 发布前允许调整；发布后调用 `PUT /seats` 返回 `40909`，必须走变更接口（P1）。
- 发布成功写 `scj_outbox_event`，通知学生与监考员。

### 6.7 监考（PRC）

**我的监考场次**

```http
GET /proctor/sessions
```

```json
{
  "rows": [
    {
      "sessionId": "9101",
      "activityTitle": "程序设计期中考试",
      "room": "计算机楼 A305",
      "startAt": "2026-11-10T01:00:00.000Z",
      "endAt": "2026-11-10T03:00:00.000Z",
      "role": "chief",
      "checkedIn": false
    }
  ],
  "total": 1
}
```

**监考看板**

```http
GET /proctor/sessions/{id}/board
```

```json
{
  "sessionId": "9101",
  "counts": { "total": 60, "inProgress": 52, "submitted": 5, "disconnected": 2, "absent": 1 },
  "students": [
    {
      "userId": "1001",
      "name": "张三",
      "studentNo": "2500413124",
      "seatNo": "A-12",
      "status": "in_progress",
      "lastHeartbeatAt": "2026-11-10T01:32:10.000Z"
    }
  ]
}
```

- `status`：`not_started` / `in_progress` / `disconnected` / `submitted` / `late` / `absent`。
- 看板不返回考生代码、答案、提交内容。

**事件流（SSE，fetch + ReadableStream）**

```http
GET /proctor/sessions/{id}/events?lastEventId=12
Accept: text/event-stream
Authorization: Bearer ...
```

事件类型：`board.snapshot`、`student.status`、`incident.created`、`incident.updated`。
断线降级为 10 秒轮询 `GET /board`。

**签到 / 核验 / 上报**

```http
POST  /proctor/sessions/{id}/checkin
POST  /proctor/sessions/{id}/students/{userId}/verify
POST  /proctor/sessions/{id}/incidents
PATCH /proctor/incidents/{id}
```

```json
{ "method": "scan", "code": "TKT-8f3c..." }
```

```json
{
  "userId": "1001",
  "type": "disconnect",
  "severity": "warn",
  "description": "考生反映网络中断，已现场确认"
}
```

```json
{ "status": "closed", "resolution": "恢复网络后继续作答，未超时" }
```

**考生心跳**

```http
POST /attempts/{id}/heartbeat
```

- 每 20 秒一次；服务端写 Redis（TTL 60s），不写库。
- 心跳失败不阻断答题；前端仅在连续 3 次失败时提示“网络异常”。

> 小程序调用同一组 `/scj/proctor/**` 接口，仅 `clientId` 不同；不额外提供小程序专用业务接口。

---

## 7. 学生答题

### 7.1 活动列表/详情

```http
GET /student/activities?status=open&pageNum=1&pageSize=20
```

```json
{
  "rows": [
    {
      "id": "5001",
      "type": "exam",
      "title": "期中考试",
      "status": "published",
      "startAt": "...",
      "endAt": "...",
      "durationMinutes": 90,
      "problemCount": 20,
      "totalScore": 100,
      "myScore": null,
      "attemptStatus": "not_started"
    }
  ],
  "total": 3
}
```

### 7.1.1 我的考试安排

```http
GET /student/exams?status=upcoming&pageNum=1&pageSize=20
```

```json
{
  "rows": [
    {
      "sessionId": "9101",
      "activityId": "5001",
      "title": "程序设计期中考试",
      "room": "计算机楼 A305",
      "seatNo": "A-12",
      "ticketNo": "2026F-CS101-012",
      "startAt": "2026-11-10T01:00:00.000Z",
      "endAt": "2026-11-10T03:00:00.000Z",
      "checkInAt": "2026-11-10T01:00:00.000Z"
    }
  ],
  "total": 1
}
```

```http
GET /student/exams/{sessionId}/ticket
```

```json
{
  "ticketNo": "2026F-CS101-012",
  "qrPayload": "signed-opaque-token",
  "expiresAt": "2026-11-10T03:00:00.000Z"
}
```

- `qrPayload` 为服务端签名的短期令牌，不含学号/姓名；监考小程序扫码后由后端解析并做场次校验。
- 学生只能看到自己的场次；未发布场次不返回。

### 7.2 开始作答

```http
POST /activities/{id}/attempts
```

```json
{
  "attemptId": "6001",
  "deadlineAt": "2026-11-10T02:30:00.000Z",
  "serverTime": "2026-11-10T01:00:00.000Z",
  "problems": [
    {
      "problemId": "3001",
      "versionId": "3105",
      "ordinal": 1,
      "type": "PROGRAMMING",
      "title": "A+B",
      "score": 10,
      "statementMd": "...",
      "samples": [{ "input": "1 2\n", "output": "3\n" }],
      "languages": ["c", "cpp", "python", "java"],
      "timeLimitMs": 1000,
      "memoryLimitMb": 256
    }
  ],
  "savedAnswers": [
    { "problemId": "3001", "payload": { "code": "...", "language": "cpp" }, "version": 3 }
  ]
}
```

> 返回中**不含**隐藏测试点；`deadlineAt` 已按服务端计算。

### 7.3 自动保存

```http
PUT /attempts/{id}/answers/{problemId}
```

```json
{ "payload": { "code": "...", "language": "cpp" }, "version": 3 }
```

响应：

```json
{ "version": 4, "savedAt": "2026-11-10T01:05:00.000Z" }
```

冲突（409）：

```json
{
  "code": "CONFLICT_VERSION",
  "details": {
    "serverVersion": 5,
    "serverPayload": { "code": "...", "language": "cpp" },
    "savedAt": "..."
  }
}
```

### 7.4 自测

```http
POST /attempts/{id}/problems/{problemId}/run
```

```json
{ "language": "cpp", "sourceCode": "...", "stdin": "1 2\n" }
```

- 仅使用题目样例输入，或允许自定义输入（活动开关）；**不消耗提交次数**。
- 同步返回，超时 10s；不允许访问隐藏测试点。

### 7.5 交卷

```http
POST /attempts/{id}/submit
```

```json
{ "confirm": true }
```

- 交卷后不可再改答案；客观题按已保存答案计分。
- 返回 `{ "status": "submitted", "autoScore": 88 }`（若结果可见策略允许）。

---

## 8. 提交与评测

### 8.1 创建提交

```http
POST /attempts/{id}/problems/{problemId}/submissions
Idempotency-Key: 01J...
```

```json
{
  "language": "cpp",
  "sourceCode": "#include <iostream>\nint main(){int a,b;std::cin>>a>>b;std::cout<<a+b;}",
  "clientSubmitId": "c-1730000000-1"
}
```

响应（202）：

```json
{
  "submissionId": "7001",
  "status": "queued",
  "streamUrl": "/scj/submissions/7001/events"
}
```

错误：

- `SUB_LIMIT_EXCEEDED`（429，含 `retryAfterSeconds`）
- `SUB_CODE_TOO_LARGE`（413）
- `SUB_LANGUAGE_NOT_ALLOWED`（422）
- `ACT_TIME_UP`（409）
- `CONFLICT_DUPLICATE`（409，返回已有 `submissionId`）

### 8.2 提交详情

```http
GET /submissions/{id}
```

```json
{
  "id": "7001",
  "problemId": "3001",
  "problemTitle": "A+B",
  "language": "cpp",
  "status": "finished",
  "verdict": "PC",
  "score": 80,
  "maxScore": 100,
  "timeMs": 45,
  "memoryKb": 1200,
  "submittedAt": "2026-11-10T01:20:00.000Z",
  "judgedAt": "2026-11-10T01:20:02.000Z",
  "compileOutput": "",
  "testCases": [
    { "ordinal": 1, "name": "sample1", "verdict": "AC", "timeMs": 10, "memoryKb": 900, "score": 0 },
    { "ordinal": 2, "name": "t1", "verdict": "WA", "timeMs": 12, "memoryKb": 950, "score": 0, "message": "输出不一致" }
  ],
  "sourceCode": "..."
}
```

**可见性**：

- 学生：仅自己的提交；隐藏测试点只显示序号与判定，不回显输入/期望输出。
- 教师：授权活动内全部；可见完整测试点与源码。
- `resultVisibility=score_only` 时，学生只看到分数，不显示测试点明细。

### 8.3 评测事件流（SSE）

```http
GET /submissions/{id}/events?lastEventId=3
Accept: text/event-stream
Authorization: Bearer ...
```

> 浏览器原生 `EventSource` 不能设置 `Authorization` 头，前端必须用 `fetch` + `ReadableStream` 读取事件流；断线重连时通过 `lastEventId` 查询参数补发，不使用 `Last-Event-ID` 请求头。

```text
id: 1
event: status
data: {"status":"queued","queuePosition":3}

id: 2
event: status
data: {"status":"running","completed":4,"total":12}

id: 3
event: finished
data: {"verdict":"AC","score":100,"timeMs":59,"memoryKb":1200}
```

- 心跳：每 15s 发送 `: ping`。
- 断线：客户端带 `lastEventId` 重连；服务端补发最近 20 条。
- 降级：`GET /submissions/{id}` 每 2s 轮询。
- 仅提交者本人与授权教师/管理员可订阅；订阅时做对象级鉴权。

### 8.4 提交列表（教师）

```http
GET /activities/{id}/submissions?problemId=&userId=&status=&pageNum=1&pageSize=50
```

列：提交时间、状态、分数、题目、编译器、内存、用时、提交者、详情。

### 8.5 重判

```http
POST /activities/{id}/rejudge
```

```json
{ "scope": { "problemId": "3001", "submissionIds": [] }, "reason": "测试点修正" }
```

- 异步；返回 `rejudgeBatchId`。
- 仅教师/管理员；二次确认；写审计。

```http
GET /rejudge-batches/{id}
```

```json
{ "status": "running", "total": 120, "done": 45, "failed": 0 }
```

---

## 9. 成绩、排名与导出

### 9.1 成绩表

```http
GET /activities/{id}/grades?classId=&pageNum=1&pageSize=100
```

```json
{
  "rows": [
    {
      "userId": "10001",
      "studentNo": "2500413124",
      "name": "张三",
      "finalScore": 92,
      "autoScore": 90,
      "manualAdjustment": 2,
      "status": "published",
      "lastSubmitAt": "2026-11-10T02:10:00.000Z",
      "problems": [
        { "problemId": "3001", "score": 10, "maxScore": 10, "verdict": "AC" },
        { "problemId": "3002", "score": 8, "maxScore": 10, "verdict": "PC" }
      ]
    }
  ],
  "total": 69
}
```

### 9.2 调分

```http
PATCH /grades/{gradeId}
```

```json
{ "problemId": "3002", "delta": 2, "reason": "边界条件处理正确，补 2 分" }
```

- `problemId` 为空表示活动级调整。
- 已发布成绩：需先取消发布，或允许“发布后修订”并通知学生（默认禁止）。

### 9.3 发布成绩

```http
POST /activities/{id}/grades/publish
```

```json
{ "notify": true }
```

### 9.4 排名

```http
GET /activities/{id}/rankings?pageNum=1&pageSize=50
```

```json
{
  "rows": [
    { "rank": 1, "userId": "10001", "name": "张三", "score": 100, "startedAt": "...", "problems": [{ "problemId": "3001", "score": 10 }] }
  ],
  "total": 69,
  "generatedAt": "2026-10-28T07:00:00.000Z"
}
```

```http
POST /activities/{id}/rankings/rebuild
```

异步重建；返回 `jobId`；写审计。

### 9.5 导出

```http
GET /activities/{id}/grades/export?format=csv
```

```http
Content-Type: text/csv; charset=utf-8
Content-Disposition: attachment; filename="grades-5001.csv"
```

列：`studentNo,name,class,finalScore,autoScore,manualAdjustment,problem_3001,...,status`。

- 导出写审计；文件 24 小时后删除。

---

## 10. LLM 评阅

### 10.1 发起建议

```http
POST /submissions/{id}/llm-review
```

```json
{ "mode": "code_review" }
```

响应（202）：

```json
{ "reviewId": "8001", "status": "queued" }
```

### 10.2 查询

```http
GET /llm-reviews/{id}
```

```json
{
  "id": "8001",
  "status": "succeeded",
  "model": "qwen2.5-coder-7b",
  "promptVersion": "code_review_v1",
  "confidence": 0.72,
  "needsHumanReview": true,
  "result": {
    "dimensions": [
      { "code": "algorithm", "score": 24, "max": 30, "reason": "思路正确", "evidence": ["L12-L20"] },
      { "code": "complexity", "score": 16, "max": 20, "reason": "O(n log n)", "evidence": ["L18"] },
      { "code": "robustness", "score": 14, "max": 20, "reason": "缺少空输入处理", "evidence": ["L25"] },
      { "code": "readability", "score": 12, "max": 20, "reason": "命名清晰", "evidence": ["L3-L30"] },
      { "code": "explanation", "score": 8, "max": 10, "reason": "注释偏少", "evidence": [] }
    ],
    "total": 74,
    "feedback": "……"
  }
}
```

### 10.3 人工决策

```http
POST /llm-reviews/{id}/decision
```

```json
{
  "decision": "override",
  "finalScore": 82,
  "dimensions": [{ "code": "algorithm", "score": 26, "max": 30 }],
  "comment": "补充了边界处理分"
}
```

- 仅授权教师；写审计；同一 review 只允许一个最终决策（重复返回 409）。

---

## 11. 管理接口（复用优先）

### 11.1 框架已提供（直接使用，不重写）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET/POST/PUT/DELETE | `/system/user/**` | 用户列表、新增、修改、启停、重置密码 |
| POST | `/system/user/importData` + `/system/user/importTemplate` | Excel 导入用户与模板下载 |
| GET/POST/PUT/DELETE | `/system/role/**` | 角色与菜单授权 |
| GET/POST/PUT/DELETE | `/system/menu/**` | 菜单与按钮权限（含 `scj:*` 权限串） |
| GET/POST/PUT/DELETE | `/system/dept/**` | 院系/部门 |
| GET/POST/PUT/DELETE | `/system/dict/**` | 字典类型与数据 |
| GET/PUT | `/system/config/**` | 系统参数（如 LLM 开关、提交频率） |
| GET | `/monitor/operlog/**` | 操作日志查询与导出 |
| GET | `/monitor/logininfor/**` | 登录日志 |
| POST/GET | `/resource/oss/**` | 文件上传与访问 |
| GET/POST/PUT | `/monitor/job/**` | 定时任务（到时交卷、成绩重建） |

### 11.2 SCJ 补充

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/admin/judge-nodes` | 节点状态、并发、最近心跳 |
| POST | `/scj/admin/judge-nodes` | 注册节点（返回一次节点令牌） |
| POST | `/scj/admin/judge-nodes/{id}/rotate-token` | 轮换节点令牌 |
| GET | `/scj/admin/judge-tasks` | 评测任务与积压查询 |
| GET | `/scj/admin/capacity` | 队列深度、节点可用槽位 |

**审计查询**：使用 `/monitor/operlog` 的 `title`、`operName`、`operTime`、`status` 过滤；SCJ 明细通过 `request_id` 关联。

### 11.3 端信息（三端骨架 R1）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/portal/my` | 当前登录用户可进入哪些端、默认落地端与昵称 |

- 权限：`@SaCheckLogin`；类级 `@ScjPortal({STUDENT, TEACHER, ADMIN})` 表示三端共用，登录即可读。不属于任何端的账号（只有框架演示角色等）`portals` 为空、`defaultPortal` 为 `null`，其调用会被端守卫拒绝为 `403`（注解要求三端之一，而拦截器算出的可用端为空）——这条按拦截器逻辑与 `PortalResolverTest` 的"未知角色不给任何端"断言登记，尚无该形态的现成账号做端到端复现。
- `portals` 值域为小写 `student|teacher|admin`，按 `ADMIN > TEACHER > STUDENT` 排序；`defaultPortal` 取同一顺序的第一项，无可用端时为 `null`。
- 角色映射：`superadmin → [admin, teacher]`、`scj_org_admin → [admin]`、`scj_teacher → [teacher]`、`scj_student → [student]`；未知角色（框架演示角色等）为空数组。
- 前端只消费本接口决定落地页与侧栏分组，**不在 TypeScript 里复制角色→端映射**；端边界仍由服务端拦截器强制，越权请求返回 `403 无权访问该端`（HTTP 200 + body `code=403`）。

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "portals": ["admin", "teacher"],
    "defaultPortal": "admin",
    "nickname": "平台管理员"
  }
}
```

### 11.4 管理端聚合统计（spec §8 / DEC-18，R3 首块）

管理端只读的统计面。教师端的 `/scj/stats/**` 及其导出**不向院系管理员开放**，两者口径同源（同一个 `StatsService`），差别只在可见范围。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/admin/stats/activities?pageNum=1&pageSize=20` | 可见范围内题目集的聚合行（分页：`pageNum` 默认 1，`pageSize` 默认 20 上限 100）：题目集/教学班/类型/状态/应交/参加/已交/总分/均分/及格率 |
| GET | `/scj/admin/stats/activities/export` | 导出可见范围内的活动统计 CSV（UTF-8 带 BOM，上限 5000 行） |
| GET | `/scj/admin/stats/activity/{activityId}/overview` | 活动概览，与教师端口径一致 |
| GET | `/scj/admin/stats/activity/{activityId}/ranking` | 排名：名次、考生、总分、逐题分值；**`submissionId` 一律为 `null`** |
| GET | `/scj/admin/stats/activity/{activityId}/paper` | 试卷分析：逐题难度系数、得分率、区分度、判定与选项分布 |

- 权限：类级 `@ScjPortal({ADMIN})` + `@SaCheckLogin`，端守卫是唯一门；`admin` 端包含平台超管与 `scj_org_admin`。教师、学生调用返回 `403 无权访问该端`（HTTP 200 + body `code=403`）。
- 不做任课关系校验（院系看全院），因此没有 `@SaCheckPermission("scj:activity:list")`。
- 下发的东西里不含：题面与参考答案、测试用例、学生源码、答卷正文、`detailJson`、提交句柄。CSV 导出只含上表 12 列聚合值。详情类接口维持既有 `requireTeacher()`，院系管理员即使拿到 `submissionId` 也读不到源码。
- 可见范围：平台超管看全量；`scj_org_admin` 按活动 `create_dept` ∈ 本部门及全部下级部门过滤。查不到可见部门时返回空集，不退化成全量（失败关闭）。
- 分页：`pageNum/pageSize`，返回框架 `TableDataInfo`（`rows` + `total`），按 `id` 倒序。导出不走分页，用同一可见范围取前 5000 行。
- 导出格式：`text/csv;charset=UTF-8`，`Content-Disposition: attachment; filename=admin-stats.csv`；字段按 RFC 4180 转义，首字符为 `= + - @` 或制表/回车时前置 `'` 防公式注入。

```json
{
  "code": 200,
  "msg": "查询成功",
  "total": 1,
  "rows": [
    {
      "activityId": 232,
      "title": "界面评测练习",
      "kind": "practice",
      "status": "published",
      "classId": 6,
      "className": "2026级1班",
      "startAt": null,
      "endAt": null,
      "memberCount": 1,
      "startedCount": 1,
      "submittedCount": 1,
      "totalScore": 100.00,
      "avgScore": 100.00,
      "passRate": 100.00
    }
  ]
}
```

---

### 11.5 注册与审核（spec §5.3 / §5.4，R2）

三组接口：公开注册（无登录）、管理端审核与邀请码、教师端批量建号。

#### 11.5.1 公开（`@SaIgnore`）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/register/config` | `{enabled}`，读 `scj.register.enabled`（缺省视为开） |
| GET | `/scj/register/captcha` | `{uuid, img}`（img 为 base64）；**不受框架全局 captcha 开关影响**，注册场景恒开；同 IP 20 次/60 秒限流；答案写 Redis `global:captcha_codes:<uuid>`，TTL 2 分钟，校验即删 |
| POST | `/scj/register/teacher` | 提交教师申请 → `{applyNo, status}`；同 IP 每小时 5 次（`scj.register.ip-apply-limit`）；校验顺序：开关 → 限流 → 验证码 → 手机/邮箱至少一项 → 登录名未占用 → 同名/同工号无在途申请 → 邀请码可用（若填）；密码在服务端 BCrypt 后存 `password_hash`，明文不落库 |
| GET | `/scj/register/status?applyNo=RA20261031-0001&staffNoTail=1234` | 查进度；`staffNoTail` 至少 4 位；单号与工号不匹配统一返回「单号与工号后四位不匹配」（不区分单号不存在/工号错，防枚举）；`reviewNote` 只在 `rejected` 时下发 |

- 单号格式 `RAyyyymmdd-nnnn`，当日序号来自 Redis `scj:reg:seq:<day>`。
- 填了可用邀请码且 `scj.register.invite-auto-approve`（缺省 true）时，提交即自动建号并返回 `status=approved`；自动通过失败（如邀请码被并发抢满）**不丢申请**，留在 `pending` 由人工处理。
- 申请有效期 `scj.register.apply-valid-days`（缺省 30 天）：审核队列每次查询先把超期 `pending` 置 `expired`；过期申请不能再通过。

```json
{ "code": 200, "msg": "操作成功", "data": { "applyNo": "RA20261031-0001", "status": "pending" } }
```

#### 11.5.2 管理端（`@ScjPortal({ADMIN})` + `@SaCheckLogin`）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/scj/application/list?status=pending&deptId=&keyword=&pageNum=1&pageSize=20` | `scj:user:audit` | 审核队列，`TableDataInfo`；`keyword` 匹配登录名/姓名/工号；`passwordHash` 一律置空 |
| GET | `/scj/application/pending-count` | 同上 | 待办数 |
| POST | `/scj/application/{id}/approve` | 同上 | 建号并返回 `userId` |
| POST | `/scj/application/{id}/reject` | 同上 | body `{note}`，`note` trim 后 ≥4 字 |
| POST | `/scj/application/batch` | 同上 | `{ids, action: "approve"\|"reject", note?}`；逐条处理**不回滚整批**，返回 `[{id, ok, userId?, message?}]` |
| GET | `/scj/invite-code/list?status=&deptId=&pageNum=&pageSize=` | `scj:invite:manage` | 邀请码列表 |
| POST | `/scj/invite-code` | 同上 | `{code?, roleKey?, deptId?, maxUses?, validUntil?, remark?}`；`code` 空则生成 `INV`+8 位；默认 `roleKey=scj_teacher`、`deptId=操作人部门`、`maxUses=1`；重复码拒绝 |
| POST | `/scj/invite-code/{id}/revoke` | 同上 | 单向；已吊销再吊销报错 |

- 院系可见范围：非超管看 `dept_id ∈ 本部门子树` **或 `dept_id` 为空**（申请单没填院系的不能没人管）；超管全量；无可见部门返回空集。
- 建号规则：角色取邀请码 `role_key`（无邀请码默认 `scj_teacher`）；院系取申请单 `dept_id`，为空时回落到**审核人院系**（避免建出无部门账号而在院系统计里消失）；自动通过（无登录态）两级都为空时留空。
- 邀请码次数只在审核通过时原子递增（`consume` 返回 1 才算成功），抢满即失败，不会超发。
- 菜单与权限种子：`apps/api/sql/scj_menu_registration.sql`（幂等 `INSERT IGNORE`），授予 `scj_org_admin` 注册审核/邀请码菜单、`scj_teacher` 批量建学生按钮。权限在登录时嵌入 `LoginUser`，**新授权需重新登录**才生效。

#### 11.5.3 教师端（`@ScjPortal({TEACHER})` + `@SaCheckLogin`）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/scj/student/batch-import` | `scj:user:student` | `{classId, students: [{userName, nickName, password?}]}`；单次最多 200 行；逐条返回 `[{userName, ok, userId?, message?}]` |

- 只能给自己任课的班级导入（超管例外）：班级所属课程 `create_by` 必须是本人。
- 学号按 `scj.student.username-rule` 逐条校验（规则写坏一律拒绝）；角色强制 `scj_student`；院系取班级 `create_dept`，缺省为操作人院系；密码缺省用 `sys.user.initPassword`（缺省 `123456`）；建号后立即写入 `scj_class_member`。

### 11.6 LLM 模型目录、自带 KEY、同意与用量（v13 实装）

> §10 保留为流程草案（`/submissions/{id}/llm-review` 这类路径**未实装**）；线上评阅入口是 `POST /scj/llm/review*`，见下表。

#### 11.6.1 模型目录

| 方法 | 路径 | 权限 / 端 | 说明 |
|---|---|---|---|
| GET | `/scj/llm/model/list` | 登录 | 列 `enabled='Y'` 的模型；学生额外要求 `allow_student='Y'`；响应**不含任何 KEY** |
| GET | `/scj/llm/model/admin/list` | `scj:llm:manage` + ADMIN | 含停用行与 probe 状态 |
| GET | `/scj/llm/model/{id}` | 同上 | 详情 |
| POST | `/scj/llm/model` | 同上 | 创建，返回新 `id`；`priceIn/priceOut` 单位为**分/千 token**，≥0；`baseUrl` 过端点策略 |
| PUT | `/scj/llm/model/{id}` | 同上 | 更新；`baseUrl`/`networkZone`/`modelName` 变化后 `probe_status` 回落 `unprobed` |
| DELETE | `/scj/llm/model/{id}` | 同上 | 逻辑删除（`del_flag`） |
| POST | `/scj/llm/model/{id}/probe` | 同上 | 连通测试，返回 `{reachable, status, latencyMs, authRequired, error?}`；401/403 视为「可达但需鉴权」 |
| POST | `/scj/llm/model/{id}/enable` | 同上 | `probe_status<>'passed'` 拒绝（`msg=请先通过连通测试`） |
| POST | `/scj/llm/model/{id}/disable` | 同上 | 停用 |
| POST | `/scj/llm/model/{id}/key` | 同上 | `{apiKey}` 单独设置平台 KEY，写库加密、永不回显 |

- `LlmModelBo` 字段：`code, displayName, baseUrl, protocol, networkZone, defaultForScenes, modelName, priceIn, priceOut, supportsByok, allowStudent, maxOutputTokens, enabled, remark`。
- `networkZone` 取 `internet` / `campus`；`campus` 允许 http，`internet` 强制 https（`scj.llm.allow-insecure-hosts` 可放行白名单主机）。

#### 11.6.2 本人的 KEY / 同意 / 配额（三端共用，一律按登录人过滤）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/llm/credential` | 本人凭证列表，只回 `modelName/label/keyTail/status/lastCheckAt/lastError` |
| POST | `/scj/llm/credential` | `{modelId, apiKey, label?}`；模型须 `supports_byok='Y'`；**入库前先做一次连通测试**，失败不入库 |
| POST | `/scj/llm/credential/{id}/test` | 重测，回写 `status/lastCheckAt/lastError` |
| DELETE | `/scj/llm/credential/{id}` | 物理删除；只能删自己的 |
| GET | `/scj/llm/policy` | `{version, scenes:{review,chat,generate}}`，`true` 表示当前人该场景已同意 |
| POST | `/scj/llm/consent` | `{scene}`；服务端记录政策版本、IP、UA、时间 |
| GET | `/scj/llm/quota/mine` | `{month, usedFen, promptTokens, completionTokens, limitFen, remainingFen}`；`limitFen=0` 表示不限，此时 `remainingFen=-1` |

- 新增与重测**共用**限流 scope `llm-credential-test`：10 次/小时/人（新增也要连通测试，所以同样计数）。

#### 11.6.3 管理员：额度覆盖与全局用量

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/scj/llm/admin/quota/list?userId=&period=` | 额度覆盖列表；`period` 为 `yyyy-MM` 或 `*` |
| POST | `/scj/llm/admin/quota` | `{userId?, period?, limitFen}`；`period` 缺省 `*`；同键 upsert |
| DELETE | `/scj/llm/admin/quota/{id}` | 删除覆盖 |
| GET | `/scj/llm/usage/summary` | 本自然月按 `modelCode/scene/source` 聚合：`calls, promptTokens, completionTokens, costFen, estimatedCalls` |

- 额度优先级：本月行（`yyyy-MM`）> 通配行（`*`）> 全局额度；0 一律表示不限。
- 用量只统计 `source='platform'` 且 `status<>'blocked'` 的金额；自带 KEY 的调用不进平台额度，但仍进 token 汇总。

#### 11.6.4 评阅入口（实装路径）

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/scj/llm/config` | 登录 | `{enabled, provider, model, allowRemote, confidenceThreshold, sources:[local,platform,byok]}` |
| POST | `/scj/llm/review` | `scj:grade:publish` + 该活动教师 | `{activityId, problemId, userId, source, modelId?, credentialId?}` |
| POST | `/scj/llm/review/batch` | 同上 | 同上去掉 `userId`，返回处理条数 |
| GET | `/scj/llm/review/list?activityId=&problemId=` | `scj:activity:list` + 该活动教师 | 建议列表（含 `source/errorCode`） |
| POST | `/scj/llm/decide` | `scj:grade:publish` + 该活动教师 | `{reviewId, decision, finalScore?, comment?}` |

- `source=platform` 未带 `modelId` 时按 `default_for_scenes` 选默认模型，再回落到 `scj.llm.default-model-code`；`source=byok` 必须带 `modelId`（或由 `credentialId` 推出）。
- 网关顺序：**总闸 → 数据外发同意 → 考试/课程守卫 → 限流 → 平台配额 → 目录解析 → 凭证解密 → HTTP → 台账**。
- 同意、限流、配额、台账都记**发起人**（教师）；被评学生只写 `scj_llm_review.user_id`。
- 成本 `ceil(prompt×priceIn/1000) + ceil(completion×priceOut/1000)`；缺 usage 时按字符估算，`token_estimated='Y'` 仍照常计费并在报表 `estimatedCalls` 中单独可见。

---

## 12. 内部接口（Judge / LLM）

> 仅内网；`Authorization: Bearer <nodeToken>`；不经过公网网关。

### 12.1 领取任务

```http
POST /internal/judge/tasks/lease
```

```json
{ "nodeId": "judge-01", "capacity": 4, "labels": ["c", "java"] }
```

```json
{
  "tasks": [
    {
      "taskId": "9001",
      "submissionId": "7001",
      "language": "cpp",
      "sourceUrl": "https://minio.internal/...signature...",
      "timeLimitMs": 1000,
      "memoryLimitMb": 256,
      "judgeMode": "standard",
      "comparatorConfig": {},
      "partialScoring": true,
      "maxScore": 100,
      "testCases": [
        { "id": "1", "ordinal": 1, "input": "1 2\n", "output": "3\n", "score": 0, "isSample": true },
        { "id": "2", "ordinal": 2, "input": "...", "output": "...", "score": 20 }
      ]
    }
  ],
  "leaseSeconds": 60
}
```

### 12.2 心跳

```http
POST /internal/judge/tasks/{taskId}/heartbeat
{ "nodeId": "judge-01", "completed": 4 }
```

### 12.3 回传结果

```http
POST /internal/judge/tasks/{taskId}/results
Idempotency-Key: 9001:0
```

```json
{
  "final": {
    "verdict": "PC",
    "score": 80,
    "timeMs": 59,
    "memoryKb": 22812,
    "compileOutput": "",
    "errorCode": null
  },
  "testCases": [
    { "testCaseId": "1", "ordinal": 1, "verdict": "AC", "timeMs": 12, "memoryKb": 3200, "score": 0, "message": null },
    { "testCaseId": "2", "ordinal": 2, "verdict": "WA", "timeMs": 15, "memoryKb": 3300, "score": 0, "message": "输出不一致" }
  ]
}
```

- 重复回传返回首次结果（200），不重复计分。
- `final.verdict=SE` 时不计入最高分。

### 12.4 任务失败

```http
POST /internal/judge/tasks/{taskId}/fail
{ "nodeId": "judge-01", "code": "SANDBOX_ERROR", "message": "cgroup unavailable", "retryable": true }
```

### 12.5 LLM 调用

```http
POST /internal/llm/review
```

```json
{
  "reviewId": "8001",
  "mode": "code_review",
  "promptVersion": "code_review_v1",
  "context": {
    "problemTitle": "...",
    "statement": "...",
    "rubric": [{ "code": "algorithm", "max": 30 }],
    "answer": { "language": "cpp", "code": "..." },
    "testSummary": { "passed": 9, "total": 12 }
  }
}
```

响应：结构化 JSON（见 SDD 7.3）；失败返回 `{ "errorCode": "LLM_TIMEOUT" }`。

---

## 13. 限流与配额

| 接口 | 限制 | 维度 |
|---|---|---|
| `POST /auth/login` | 5 次/分钟 | IP + 账号 |
| `POST /scj/attempts/{id}/problems/{pid}/submissions` | 1 次/5 秒；60 次/小时 | 用户 |
| `POST /scj/attempts/{id}/problems/{pid}/run` | 1 次/3 秒；100 次/小时 | 用户 |
| `POST /scj/submissions/{id}/llm-review` | 10 次/小时 | 教师 |
| `GET /scj/activities/{id}/rankings` | 30 次/分钟 | 用户 |
| `POST /scj/attempts/{id}/heartbeat` | 1 次/15 秒 | 用户 |
| `GET /scj/proctor/sessions/{id}/board` | 12 次/分钟（轮询降级时） | 用户 |
| `POST /scj/proctor/sessions/{id}/incidents` | 30 次/分钟 | 用户 |
| `POST /scj/llm/review`、`/scj/llm/review/batch` | **未设限流**（仅平台额度与 `maxBatch=50` 兜底） | 教师 |
| `POST /scj/llm/credential`、`POST /scj/llm/credential/{id}/test` | 10 次/小时（两接口共用 scope `llm-credential-test`） | 用户 |
| `POST /scj/llm/chat/ask`（M2，`scene=chat`） | 20 次/小时 | 用户 |
| `POST /scj/llm/generate`（M2，`scene=generate`） | 10 次/小时 | 教师 |

超限返回业务错误 `rate_limited: 操作过于频繁，请 N 秒后再试`（沿用 `UserRateGuard`，非 HTTP 429）。

> 注：`UserRateGuard` 用 Redisson `RRateLimiter`，状态键为 `{scj:rl:<scope>:<userId>}` 及其 `:permits`/`:value` 子键；清理限流状态必须按前缀删，裸键 `DEL` 无效。

---

## 14. 安全与兼容

1. 所有对象访问必须做资源级鉴权；禁止“只凭 ID”。
2. 学生接口不得返回隐藏测试点、他人姓名/学号、参考答案（除非策略允许）。
3. 错误响应不得包含堆栈；日志保留 `requestId`。
4. 文件下载使用 5 分钟预签名 URL；禁止公开 bucket。
5. 客户端时间仅用于展示；服务端时间为准。
6. OpenAPI 变更需更新 `packages/contracts` 并重新生成前端类型。
7. 监考接口必须先校验场次归属（`scj_exam_invigilator`），再校验功能权限；错误统一返回 `40303`/`40401`，不泄露考生是否存在。
8. 监考看板与事件流不得返回考生代码、答案、隐藏测试点、成绩明细；仅返回身份与状态。
9. 小程序令牌与 Web 令牌隔离；小程序请求不得携带 `Origin` 之外的浏览器凭据。

---

## 15. 待补充

- 大测试点的 OSS 预签名上传/下载细节（复用 `/resource/oss` 或内部签名服务）。
- 申诉（appeal）接口（P1）。
- 题目导入/导出接口（P1）。
- 相似度报告接口（P1）。
- Webhook（成绩发布/考试结束）接口（P2）。
- 监考广播接口（P1，`POST /scj/proctor/sessions/{id}/broadcasts`）。
- 场次变更/补时审批接口（P1）。
