# apps/exam-client — 正式考试学生客户端（P1）

> 状态：P1 实现中。Electron 外壳 + 原生 TS 渲染层；`core/` 与 `probes/` 不依赖 Electron。
>
> 契约来源：[考试客户端入场与监考契约](../../docs/superpowers/specs/2026-10-29-exam-client-entry-and-proctoring-design.md)（P0 已冻结）。

## 运行

```bash
cd apps/exam-client
npm install --registry=https://registry.npmmirror.com
npm test                 # core / probes / main 单测
npm run typecheck
npm run build
npx electron .           # 连接 SCJ_BASE_URL，默认 http://127.0.0.1:18080
```

环境变量：

- `SCJ_BASE_URL`：后端地址，默认 `http://127.0.0.1:18080`。
- `SCJ_WEB_URL`：内嵌答题台的前端地址，默认 `http://127.0.0.1:5180`（`apps/web` 的 Vite dev server）。

## 考试流程（P1）

1. 登录后进入自检 → 扫码或考场密码入场，服务端返回场次起止时间。
2. **等待室**：显示考试名称、开考/结束时间、座位号、票号与倒计时。倒计时按 `serverTime - 本地时间` 偏移计算，改本地时钟不能提前开考。
3. **到点自动进入答题**：到 `sessionStartAt` 后自动打开内嵌答题台（同一 Electron 窗口，地址 `SCJ_WEB_URL/scj/my-activity?activityId=…&auto=1`）；登录令牌由 preload 通过同步 IPC 注入 Web 的 `Admin-Token`，不进 URL、不写日志。
4. 答题台内保留原有签到、编程题编译/提交与「运行样例」；样例自测只跑公开用例，不计分、不生成提交记录（过渡实现，待持久化自测上线后替换）。
5. 交卷或结束考试后关闭答题窗口，回到客户端。

开发期可用 `npm run mock` 启动假后端（只实现登录与密码入场），再用
`SCJ_BASE_URL=<mock 地址> npx electron . --remote-debugging-port=9333` 联调界面。

## 边界

- 只采集 spec §8 白名单字段：进程可执行文件名、规则 ID/类别、是否全屏、显示器数量、前台类别、远程桌面/虚拟机布尔值、客户端版本、系统版本、设备实例哈希、心跳与事件时间。
- 不采集屏幕画面、摄像头、麦克风、键盘输入、剪贴板、文件路径、窗口标题、命令行、源码与答卷正文。
- 自动信号只用于提醒与追溯，不进入成绩计算。
- `access_token` / `clientToken` 不写日志、不进 URL；结束会话后清除 `clientToken`。

## 与 spec 的已知偏差

- P1 外壳由 Tauri 改为 Electron：本机无 Rust 工具链与 MSVC 构建工具，Tauri 无法编译。
  `core/`、`probes/`、`renderer/` 与外壳解耦，后续若获批安装 Rust，仅需重写 `main/` 薄壳。
- 自检项不再检测 WebView2（Electron 自带内核），改为记录内嵌 Chromium 版本。

## 开发账号

`student1 / Student@123`（本地 `ry-vue` 库），`clientid` 见 `main/config.ts`。
