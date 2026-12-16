# 正式考试学生客户端：入场授权与监考契约（P0）

> 项目：智程云评（SmartCode Judge）
> 日期：2026-10-29
> 状态：P0 契约冻结，待实现
> 参考：PTA/OMS 公开的考试客户端与监考端流程（仅借鉴交互，不复制代码、题库、视觉资产或文案）

## 0. 结论与范围

正式考试不再只依赖浏览器页面。学生安装 Windows 考试客户端，通过以下**双通道**之一进入考试：

1. **监考端扫码授权**：客户端展示动态二维码，教师/监考用监考小程序扫码确认后，客户端进入考试。
2. **考前一次性密码**：教师在考前生成并线下发放考试密码，学生在客户端输入后进入。

两条通道都由服务端签发**短时客户端令牌**，并把考生、场次、座位、设备绑定在一起。客户端只在考试期间上报元数据事件，不采集屏幕、摄像头、麦克风、键盘输入、剪贴板内容或文件内容。

本文件冻结 P0 的接口、数据表、字段白名单、事件级别与同意文案。P0 交付后端骨架和测试；Tauri 客户端、监考小程序 UI、规则签名、实时推送分别在 P1–P3 落地。

## 1. 参考产品与取舍

PTA/OMS 的公开流程可归纳为：

- 考试入口提供考试码/二维码，考生用微信扫码发起登录请求；
- 考生机器上安装 OMS 客户端，客户端启动后显示二维码；
- 监考人员用监考端扫码，授权该考生在指定机器登录；
- 监考端可看到考生登录、登出、剪贴板异常、敏感程序运行等动态；
- 客户端启动后不得随意关闭或登出，违规行为会被记录为证据。

本项目沿用“客户端二维码 + 监考端扫码授权 + 考前密码兜底 + 敏感程序事件留痕”的骨架，但作三点调整：

1. **不采用摄像头/屏幕/双机位采集**，与现有合规边界一致；
2. **不做自动判作弊、不自动扣分、不自动交卷**，事件只供监考人员判断；
3. **不做强制杀进程/键盘钩子**，只做检测、提醒、遮罩与留痕；强管控交给机房组策略/AppLocker。

参考公开页面：
- <https://oms.pintia.cn/exams/1263336656293060608/landing>
- <https://pintia.cn/help>
- <https://apps.apple.com/cn/app/oms%E7%9B%91%E8%80%83%E5%AE%A2%E6%88%B7%E7%AB%AF/id1404362368>

## 2. 角色与端

| 角色/端 | 能做什么 | 不能做什么 |
|---|---|---|
| 学生考试客户端 | 环境自检、知情同意、展示二维码、输入考试密码、作答、上报元数据 | 查看其他考生、查看监考事件、修改成绩 |
| 监考小程序（教师/监考） | 选择场次、扫码预览、确认授权/拒绝、查看看板与事件、发送提醒 | 查看学生源码/答卷正文、自动改分 |
| 教师 Web 端 | 建场次、分座、发布、生成/重置考试密码、导出密码单、处理事件 | 代替学生作答、绕过客户端门禁 |
| 服务端 | 绑定考生/场次/设备、签发令牌、校验窗口、去重限流、落事件 | 根据自动信号直接改成绩 |

## 3. 端到端流程

### 3.1 考前准备

1. 教师创建活动（`kind=exam`）、考场、场次，完成分座并发布。
2. 教师调用“生成考试密码”，服务端为每个座位生成 8 位一次性密码，**明文只返回一次**；教师打印/密封发放。
3. 教师打开监考小程序，选择场次，进入扫码授权页。

### 3.2 学生入场（扫码通道）

1. 学生打开客户端，完成环境自检（Windows 版本、WebView2、网络、时钟、显示器）。
2. 阅读并勾选知情同意，客户端提交 `consentVersion`。
3. 客户端调用 `entry/start`，服务端校验活动、场次、座位、设备，创建 `pending` 会话并返回 `entryTicket` 与 60 秒有效的 `qrToken`。
4. 客户端展示二维码；每 45 秒调用 `refresh-qr` 轮换，旧码立即失效。
5. 监考小程序扫码，先调用 `entry/preview` 展示“姓名/座位/准考证/状态”，监考确认后调用 `entry/authorize`。
6. 服务端原子地把会话从 `pending` 改为 `authorized`，完成签到，签发 `clientToken`；客户端轮询 `entry/status` 拿到令牌后进入考试。

### 3.3 学生入场（密码通道）

1. 学生完成自检与同意，调用 `entry/start` 拿到 `entryTicket`。
2. 学生输入考前发放的 8 位密码，调用 `entry/password`。
3. 服务端按 `sessionId + userId` 找到密码哈希，校验窗口、次数、有效期；成功后签到、授权、签发 `clientToken`。
4. 密码一次性使用；同一设备重连可用 `clientToken` 恢复，不重复消耗密码。

### 3.4 考试中

- 客户端每 20–30 秒调用 `heartbeat`，携带全屏、显示器数量、前台类别、命中规则。
- 命中浏览器/聊天/远程工具时，客户端立即遮罩作答区并提示关闭；同时调用 `report` 上报事件。
- 服务端按 `activityId + userId + type + ruleId` 做 30 秒去重，写入 `scj_exam_incident`，并刷新 Redis 在线状态。
- 监考小程序/看板显示客户端在线、版本、风险级别和事件时间线。
- 自动事件不改变 `scj_attempt` 状态、不写 `scj_grade`。

### 3.5 交卷/离场

- 学生交卷后客户端调用 `client/end`，服务端标记 `ended`、删除在线状态与客户端令牌。
- 客户端清除本地事件缓冲，托盘“监考中”指示消失。
- 客户端崩溃：服务端 60 秒无心跳记 `client_offline`；学生重启后凭同一设备与 `clientToken` 恢复；令牌过期则重新扫码/输密码。

## 4. 接口契约

### 4.1 通用约定

- 基础路径：`/scj/proctor/client`（学生客户端）、`/scj/proctor/entry`（监考扫码）、`/scj/exam/session/{id}/entry-codes`（教师管理）。
- 学生入口接口使用普通登录令牌：`Authorization: Bearer <access_token>`。
- 客户端授权后的接口使用：`X-SCJ-Client-Token: <clientToken>`。
- 设备与版本头：`X-SCJ-Device-Id`、`X-SCJ-Client-Version`（`entry/start` 也放在请求体内，便于审计）。
- 时间：请求/响应中的 `occurredAt`、`expiresAt`、`serverTime` 一律用 **epoch 毫秒**；服务端时间才是权威。
- 响应沿用 `R<T>`：`code=200` 成功，失败用 `msg` 给出可展示文案。
- 入口状态：`pending / authorized / rejected / expired / ended`。
- 事件类型：`client_app / client_remote / client_vm / client_tamper / client_focus / client_multi_display / client_offline`。
- 事件级别：`info / warn / critical`；映射见 §7。

### 4.2 学生客户端：开始入场

`POST /scj/proctor/client/entry/start`

```json
{
  "activityId": 123,
  "deviceId": "64位十六进制",
  "clientVersion": "1.0.0",
  "osVersion": "Windows 11 23H2",
  "consentVersion": "2026-10-29-v1"
}
```

成功 `data`：

```json
{
  "entryTicket": "32位随机串",
  "qrToken": "32位随机串",
  "qrExpiresAt": 1760000000000,
  "status": "pending",
  "entryModes": ["qr", "password"],
  "activityId": 123,
  "sessionId": 45,
  "seatNo": "A01",
  "ticketNo": "20261029-45-001",
  "studentName": "张三",
  "serverTime": 1760000000000,
  "consentVersion": "2026-10-29-v1"
}
```

约束：

- 活动必须是 `exam`、已发布；必须存在已发布且未归档的场次和该生座位。
- 同一 `sessionId + userId` 只保留一条客户端会话；设备变化时重置为 `pending`，必须重新授权。
- `consentVersion` 必须等于服务端当前版本，否则拒绝。
- `entryTicket` 存 Redis，10 分钟有效；`qrToken` 60 秒有效，只存哈希/短键，不落明文库。

### 4.3 刷新二维码

`POST /scj/proctor/client/entry/refresh-qr`

```json
{ "entryTicket": "32位随机串" }
```

返回新的 `qrToken`、`qrExpiresAt`；仅 `pending` 状态可刷新。旧码立即删除。

### 4.4 轮询授权结果

`GET /scj/proctor/client/entry/status?entryTicket=...`

```json
{
  "status": "authorized",
  "clientToken": "48位随机串",
  "sessionId": 45,
  "serverTime": 1760000000000,
  "message": ""
}
```

`pending` 时不返回 `clientToken`；`rejected/expired` 返回可展示原因。客户端建议 2 秒轮询，最长 10 分钟。

### 4.5 一次性密码入场

`POST /scj/proctor/client/entry/password`

```json
{ "entryTicket": "32位随机串", "password": "ABCD2345" }
```

- 密码大小写不敏感，忽略空格与连字符；服务端规范化后校验。
- 5 次失败锁定 10 分钟（按 `sessionId + userId`）。
- 密码一次性；成功后 `status=authorized` 并返回 `clientToken`。
- 校验通过时调用现有签到逻辑，遵守“开考前 30 分钟开放、场次结束关闭”的窗口。

### 4.6 监考扫码预览/授权

`GET /scj/proctor/entry/preview?token=...`

返回：

```json
{
  "activityId": 123,
  "sessionId": 45,
  "userId": 9001,
  "studentName": "张三",
  "seatNo": "A01",
  "ticketNo": "20261029-45-001",
  "room": "实训楼 A301",
  "status": "pending",
  "expiresAt": 1760000000000
}
```

不消费二维码，不改变状态。教师必须能管理该活动（任课教师或超管）。

`POST /scj/proctor/entry/authorize`

```json
{ "token": "32位随机串", "action": "approve", "note": "" }
```

- `approve`：原子更新 `pending → authorized`，完成签到，签发客户端令牌。
- `reject`：`pending → rejected`，记录 `authorizedBy` 与备注。
- 同一二维码只能成功授权一次；重复扫码返回“已处理”。
- 教师端不返回学生源码、答卷或成绩。

### 4.7 生成/查看考试密码

`POST /scj/exam/session/{sessionId}/entry-codes`

```json
{ "reissue": false }
```

返回（明文只显示一次）：

```json
{
  "created": 30,
  "total": 30,
  "codes": [
    {
      "userId": 9001,
      "studentName": "张三",
      "seatNo": "A01",
      "ticketNo": "20261029-45-001",
      "code": "ABCD2345",
      "expiresAt": 1760000000000
    }
  ],
  "warning": "密码仅显示一次，请打印或密封发放；系统不提供二次查看"
}
```

`GET /scj/exam/session/{sessionId}/entry-codes` 只返回元数据：`userId/studentName/seatNo/status/issuedAt/usedAt/expiresAt`，不返回密码。

### 4.8 心跳

`POST /scj/proctor/client/heartbeat`

Header：`X-SCJ-Client-Token`

```json
{
  "seq": 12,
  "fullscreen": true,
  "monitorCount": 1,
  "foregroundCategory": "exam",
  "clockSkewMs": 120,
  "matchedRules": [
    { "ruleId": "chat.wechat", "processName": "WeChat.exe", "category": "chat" }
  ]
}
```

返回：

```json
{
  "serverTime": 1760000000000,
  "rulesVersion": "2026-10-29.1",
  "command": "none",
  "message": ""
}
```

- 只有 `authorized` 且未 `ended` 的会话可心跳。
- 心跳刷新 Redis 在线键（TTL 60 秒），并更新 `last_seen_at`。
- `matchedRules` 最多 20 条；服务端只接受已知 `ruleId` 和合法 `category`。

### 4.9 事件上报

`POST /scj/proctor/client/report`

```json
{
  "events": [
    {
      "type": "client_app",
      "ruleId": "chat.wechat",
      "processName": "WeChat.exe",
      "category": "chat",
      "occurredAt": 1760000000000,
      "count": 1
    }
  ]
}
```

- 单次最多 20 条；超限拒绝。
- 服务端做 30 秒去重，返回 `{accepted, suppressed}`。
- `detail` 只写 `ruleId/processName/category/count`，不写窗口标题、文件路径、命令行。
- 事件不改变作答状态和成绩。

### 4.10 结束会话

`POST /scj/proctor/client/end`

```json
{ "reason": "submit" }
```

`reason`：`submit / close / crash`。服务端标记 `ended`、删除 Redis 在线键与客户端令牌。

### 4.11 规则下发

`GET /scj/proctor/client/rules?version=...`

```json
{
  "version": "2026-10-29.1",
  "updatedAt": 1760000000000,
  "rules": [
    { "ruleId": "chat.wechat", "processName": "WeChat.exe", "category": "chat", "action": "flag" }
  ],
  "signature": ""
}
```

P0 返回静态规则和空签名；P2 接入服务端私钥签名，客户端验签后才更新本地规则。

### 4.12 教师查看客户端状态

`GET /scj/proctor/client/status?activityId=...`

返回每个考生的 `clientOnline/clientVersion/riskLevel/lastSeenAt/entryMode/authorizedAt`。P0 仅接口，P2 接入监考看板列。

## 5. 数据模型

### 5.1 `scj_exam_client_session`

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | VARCHAR(20) | 租户 |
| `activity_id` | BIGINT | 活动 |
| `session_id` | BIGINT | 场次 |
| `user_id` | BIGINT | 考生 |
| `device_id` | VARCHAR(64) | 安装实例哈希，不采集硬件序列号 |
| `client_version` | VARCHAR(32) | 客户端版本 |
| `os_version` | VARCHAR(64) | 操作系统版本 |
| `entry_mode` | VARCHAR(16) | `qr/password/resume` |
| `status` | VARCHAR(16) | `pending/authorized/rejected/ended/expired` |
| `consent_version` | VARCHAR(32) | 同意文案版本 |
| `consent_at` | DATETIME | 同意时间 |
| `authorized_by` | BIGINT | 授权教师/监考 |
| `authorized_at` | DATETIME | 授权时间 |
| `client_token_hash` | VARCHAR(128) | 令牌 SHA-256，不存明文 |
| `token_expires_at` | DATETIME | 令牌过期 |
| `qr_rotated_at` | DATETIME | 最近二维码轮换 |
| `last_seen_at` | DATETIME | 最近心跳 |
| `ended_at` | DATETIME | 结束时间 |
| `risk_level` | VARCHAR(16) | `none/info/warn/critical` |
| 审计列 | | `create_dept/create_by/create_time/update_by/update_time/del_flag` |

唯一键：`uk_scj_client_session (session_id, user_id)`；索引：`(activity_id, status)`、`(session_id, status)`。

### 5.2 `scj_exam_entry_code`

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | VARCHAR(20) | 租户 |
| `session_id` | BIGINT | 场次 |
| `activity_id` | BIGINT | 活动 |
| `user_id` | BIGINT | 考生 |
| `code_hash` | VARCHAR(128) | BCrypt 哈希 |
| `status` | VARCHAR(16) | `active/used/revoked/expired` |
| `attempts` | INT | 失败次数 |
| `issued_by` | BIGINT | 生成教师 |
| `issued_at` | DATETIME | 生成时间 |
| `used_at` | DATETIME | 使用时间 |
| `expires_at` | DATETIME | 过期时间（场次结束） |
| 审计列 | | 同上 |

唯一键：`uk_scj_entry_code (session_id, user_id)`。

### 5.3 既有表扩展

- `scj_exam_session.client_required CHAR(1) DEFAULT '0'`：为 `1` 时，`ActivityService.start` 必须检测到该用户已授权的客户端会话，否则拒绝开考。
- `scj_exam_incident.client_session_id BIGINT NULL`：事件可追溯到具体客户端会话。

迁移脚本：`apps/api/sql/scj_schema_v7.sql`（v5/v6 已预留给 LLM 与三端角色设计）。同时把新表并入 `scj_schema.sql` 全量脚本。

## 6. 设备绑定与令牌

1. 客户端首次启动生成 `deviceId`（安装实例随机 UUID 的 SHA-256），保存在本机，不采集 MAC/硬盘序列号。
2. `entry/start` 时服务端记录 `deviceId`；授权后 `clientToken` 只对该设备有效。
3. `clientToken` 为 48 位随机串，服务端只存 SHA-256；Redis 键 `scj:exam:client-token:{hash}` → `clientSessionId`，TTL 4 小时。
4. 心跳/上报/结束均校验令牌、会话状态、活动、用户、场次和考试窗口；任一不符返回 401/403。
5. 换设备必须重新扫码或输入密码；旧会话置为 `ended` 并记 `client_tamper`（`detail=device_changed`）。
6. 令牌不写入日志、不放入 URL；客户端退出时删除本地令牌。

## 7. 事件与风险

| 事件类型 | 级别 | 触发 | 说明 |
|---|---|---|---|
| `client_app` | warn | 命中浏览器/聊天/开发工具规则 | 客户端遮罩并提示关闭 |
| `client_remote` | critical | 命中远程控制/屏幕共享工具 | 监考优先处理 |
| `client_vm` | critical | 检测到虚拟机/远程桌面会话 | 仅标记，不自动处置 |
| `client_tamper` | critical | 调试器、双开、进程被杀、设备变更、时钟偏移 > 120 秒 | 需监考确认 |
| `client_focus` | info | 客户端失焦/退出全屏 | 与 Web 端 `blur` 去重 |
| `client_multi_display` | info | 显示器数量 > 1 | 按考试策略决定是否允许 |
| `client_offline` | warn | 60 秒无心跳 | 恢复后记 `reconnect` |

风险聚合：`critical > warn > info > none`，只用于排序和提醒，**不进入成绩计算**。

## 8. 字段白名单与隐私

**允许采集/上报：**

- 进程可执行文件名（如 `WeChat.exe`）；
- 规则 ID 与类别（`browser/chat/remote/devtool/vm/system`）；
- 是否全屏、显示器数量；
- 前台窗口类别（`exam/other`，不上传标题）；
- 远程桌面/虚拟机检测布尔值；
- 客户端版本、系统版本、设备实例哈希；
- 心跳时间、事件时间、计数。

**禁止采集/上报：**

- 屏幕截图/录屏、摄像头、麦克风、生物特征；
- 键盘输入、剪贴板内容、文件路径、命令行、窗口标题原文；
- 浏览历史、网络流量内容、其他进程内存；
- 学生源码、答卷正文、成绩（监考端也不可见）。

**保留与访问：**

- 事件与客户端会话保留 1 年；到期归档/删除；
- 仅任课教师、授权监考、平台超管可访问；
- 学生可在考后申请查询本人事件记录；
- 自动信号不得直接扣分、判作弊或改成绩。

## 9. 知情同意文案（v1）

> **正式考试客户端监考说明**
>
> 本场考试将启用作答客户端监考。客户端在考试期间仅采集并上报以下信息：
> 进程名称、前台窗口类别、是否全屏、显示器数量、远程桌面/虚拟机检测结果、客户端版本、系统版本、设备实例标识、心跳与事件时间。
>
> 客户端**不会**采集屏幕画面、摄像头、麦克风、键盘输入、剪贴板内容、文件内容、浏览历史或网络流量内容；不会读取你的源码或答卷正文；不会仅凭自动信号扣分、判作弊或修改成绩。
>
> 采集的信息仅用于本场考试监考与事后追溯，保留 1 年；仅任课教师、授权监考和平台管理员可访问。你可以在考后申请查询本人记录。
>
> 考试期间请保持客户端运行，不得关闭、登出或切换到其他程序。如遇设备或网络故障，请立即举手联系监考。点击“同意并继续”表示你已阅读并理解上述内容。

`consentVersion = 2026-10-29-v1`。文案变更必须升版本，旧版本客户端需重新同意。

## 10. 错误与边界

| 场景 | 服务端行为 | 客户端提示 |
|---|---|---|
| 活动不是正式考试 | 拒绝 `entry/start` | 本活动无需考试客户端 |
| 场次未发布/已归档 | 拒绝授权 | 考试尚未开放/已结束 |
| 无座位 | 拒绝 | 请联系监考分配座位 |
| 二维码过期 | `410` 语义，`status=expired` | 二维码已过期，请刷新 |
| 重复扫码 | 返回已处理，不重复授权 | 该考生已授权 |
| 密码错误 | 计数 +1，5 次锁定 10 分钟 | 密码错误，剩余次数提示 |
| 设备变更 | 旧会话结束，要求重新授权 | 检测到设备变更，请重新扫码 |
| 客户端离线 | 60 秒记 `client_offline` | 恢复后自动重连 |
| 客户端被关闭 | 服务端心跳停止，记离线 | 重新打开后可恢复 |

**能力边界**：用户态客户端无法阻止第二台设备、内核级工具、硬件作弊或恶意改机；本方案的目标是提高作弊成本、实时提醒和留下可追溯证据，不宣称“绝对防作弊”。

## 11. 测试计划（P0）

1. **纯逻辑单测**：事件类型白名单、级别映射、去重键、detail 截断、密码字符集/长度/规范化、报告批量上限、风险聚合。
2. **服务端集成**：`entry/start → preview → authorize → status → heartbeat → report → end` 全链路；密码通道；二维码过期；重复扫码；设备变更；未授权直接 `startActivity` 被拒。
3. **权限**：非任课教师不能 preview/authorize；学生不能调用教师接口；监考端看不到源码/答卷。
4. **回归**：现有 API 170/170、UI 34/34 不变；`client_required=0` 的场次仍可按原 Web 流程开考。
5. **隐私**：抓包断言上报体只含白名单字段，不含窗口标题/路径/剪贴板/源码。

## 12. 分阶段

| 阶段 | 交付 |
|---|---|
| **P0（本文件）** | 契约、同意文案、v7 迁移、domain/mapper、入口与心跳/上报骨架、纯逻辑测试 |
| P1 | Tauri 客户端外壳、环境自检、二维码展示/轮换、密码入口、进程检测、遮罩提醒 |
| P2 | 监考小程序扫码/授权/看板、客户端状态列、事件时间线、规则签名 |
| P3 | 安装包签名、机房部署、E2E、试点；强管控交给组策略/AppLocker |
