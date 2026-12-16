# 考试客户端 P1（外壳 / 自检 / 双入口 / 进程检测 / 遮罩）Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付可本机运行的 Windows 考试客户端 P1：环境自检 → 知情同意 → 双入口（扫码 / 密码）→ 考试中进程检测与遮罩提醒 → 心跳/事件上报 → 正常结束或断线恢复。

**Architecture:** 新建 `apps/exam-client`，分四层：`core/`（纯 TypeScript，零 I/O：状态机、规则匹配、二维码轮换、事件白名单/批量）、`probes/`（Node 侧 PowerShell 探针 + 纯解析函数）、`main/`（Electron 主进程：API 客户端、设备与令牌存储、心跳/上报循环、窗口与遮罩）、`renderer/`（Vite + 原生 TS 界面）。所有与后端交互的契约来自已冻结的 P0 spec，**不新增后端接口**；`core/` 与 `probes/` 不依赖 Electron，便于单测与将来换壳。

**Tech Stack:** Node.js 24、Electron（Chromium 内嵌，无需 Rust / MSVC）、Vite 7 + TypeScript 5、Vitest、PowerShell 5.1（`Get-CimInstance` / `Add-Type` P/Invoke）、qrcode-generator（渲染二维码）、后端 :18080。

**Spec:** [docs/superpowers/specs/2026-10-29-exam-client-entry-and-proctoring-design.md](../specs/2026-10-29-exam-client-entry-and-proctoring-design.md) §3、§4、§6~§10、§12。

## Global Constraints

- **只改 `apps/exam-client`**；不改 `apps/api`、`apps/web`、`apps/proctor-miniapp`。后端契约若确有缺口，停止并在计划外单独提出，不顺手改 P0 代码。
- **隐私白名单**（spec §8）：上报体只允许 `type / ruleId / processName / category / occurredAt / count`；**绝不**采集或写入日志：窗口标题、文件路径、命令行、剪贴板、按键、屏幕/摄像头/麦克风、源码与答卷正文。
- **令牌安全**：`access_token` 与 `clientToken` 只存本机状态文件与内存，不写日志、不进 URL、不截图；退出/结束会话后清除 `clientToken`。
- **自动信号不改成绩**：客户端只上报与遮罩提醒，不调用任何作答/评分接口。
- **知情同意**：`consentVersion` 固定 `2026-10-29-v1`，文案逐字取自 spec §9；未勾选不得 `entry/start`。
- **双入口等价**：扫码通道与密码通道任一路径成功都必须进入同一 `authorized` 状态；密码一次性，重连走 `clientToken`。
- **回归底线**：`.local/chain_e2e.py` 现有 173 条断言、`.local/ui_e2e.mjs` 现有 34 条断言保持全绿，本计划不改动这两个脚本与任何后端/前端页面。
- **本机环境**（已实测）：`rustc`/`cargo`/VS BuildTools/`~/.cargo` **均不存在**；Node v24.13.0、npm 11.6.2；npm 镜像可达；仓库内无任何二维码库。
- **不可逆动作**：安装 Rust/MSVC、修改全局环境变量、改后端配置均需人类伙伴批准；npm 本地依赖安装视为可逆的局部动作。

## 与 Spec 的偏差（必须先读）

| Spec | 本计划 | 理由 |
|---|---|---|
| P1 外壳 = Tauri | P1 外壳 = **Electron** | 本机无 Rust 工具链与 MSVC 构建工具（已实测），Tauri 无法编译；Electron 仅需 npm 预编译二进制，能力覆盖托盘/置顶遮罩/进程检测。`core/`、`probes/`、`renderer/` 与壳解耦，日后获批安装 Rust 后换 Tauri 只需重写 `main/` 薄壳 |
| 自检项含 WebView2 | 自检项改为「内嵌 Chromium 版本」 | Electron 自带内核，不依赖系统 WebView2 |
| 二维码由客户端库渲染 | 同左，使用 `qrcode-generator`（无依赖单文件） | 后端不返回图片，新增后端接口超出 P1 范围 |
| P2 规则签名 | P1 只做「版本比对 + 空签名放行」 | 与 P0 `GET /rules` 的 `signature: ""` 一致；验签在 P2 |

## 环境事实（已实测，不是推断）

| 项 | 事实 | 验证命令 |
|---|---|---|
| 无 Rust | `command -v rustc cargo` 无输出；`~/.cargo` 不存在 | `command -v rustc cargo; ls ~/.cargo` |
| 无 MSVC | `vswhere.exe`、`C:\Program Files\Microsoft Visual Studio` 均不存在 | `ls "/c/Program Files (x86)/Microsoft Visual Studio/Installer/vswhere.exe"` |
| Node 可用 | v24.13.0 / npm 11.6.2 | `node -v; npm -v` |
| 镜像可达 | `npm view qrcode version` → `1.5.4` | `npm view qrcode version --registry=https://registry.npmmirror.com` |
| 无二维码库 | `apps/web/node_modules` 无 `qrcode*` | `ls apps/web/node_modules \| grep -i qr` |
| 现有 UI 测试驱动 | `.local/ui_e2e.mjs` 用 headless Edge + CDP 抓真实渲染 | 复用其 `CDP` 类思路，不修改该文件 |
| 后端入口 | `POST /auth/login`（`clientid` 头）、`/scj/proctor/client/**` 已上线并通过 34 步冒烟 | `.local/client_entry_smoke.py` |

**客户端登录请求（沿用框架，不新增接口）：**

```http
POST /auth/login
clientid: e5cd7e4891bf95d1d19206ce24a7b32e
Content-Type: application/json

{"clientId":"e5cd7e4891bf95d1d19206ce24a7b32e","grantType":"password","username":"student1","password":"Student@123","tenantId":"000000"}
```

成功后 `data.access_token` 用于 `Authorization: Bearer`。开发环境 `BASE_URL=http://127.0.0.1:18080`。

## 文件结构（任务分解依据）

```text
apps/exam-client/
├─ package.json                 # scripts: dev/build/typecheck/test/smoke:probes/e2e
├─ tsconfig.json                # 主进程 + core + probes（NodeNext）
├─ tsconfig.renderer.json       # renderer（DOM）
├─ vitest.config.ts
├─ README.md                    # 运行、打包、隐私边界
├─ core/
│  ├─ consent.ts                # CONSENT_VERSION / 文案常量
│  ├─ rules.ts                  # matchRules
│  ├─ qr.ts                     # QrRotation（45s 轮换 / 60s 过期）
│  ├─ events.ts                 # sanitizeEvent / EventBuffer / 批量上限 20
│  ├─ entry.ts                  # resolvePollDelay / canRefreshQr / 状态收敛
│  └─ *.test.ts
├─ probes/
│  ├─ ps/processes.ps1          # Win32_Process → JSON
│  ├─ ps/session.ps1            # 全屏 + 前台类别 + 显示器数 + 远程会话
│  ├─ ps/system.ps1             # OS 版本 + 机型（VM 启发式）
│  ├─ parse.ts                  # 纯解析（严禁信任 PowerShell 输出形状）
│  ├─ runner.ts                 # child_process 执行，超时 3s，无 shell 拼接
│  ├─ index.ts                  # collectSnapshot(): ProbeSnapshot
│  └─ *.test.ts
├─ main/
│  ├─ config.ts                 # BASE_URL / CLIENT_ID / 版本号
│  ├─ api.ts                    # login/start/refreshQr/status/password/heartbeat/report/end/rules
│  ├─ store.ts                  # deviceId、accessToken、clientToken、consentAccepted
│  ├─ engine.ts                 # 自检→同意→入场→考试 状态推进（纯依赖注入，可测）
│  ├─ windows.ts                # 主窗口 / 遮罩窗口 / 托盘
│  └─ index.ts                  # Electron 入口
├─ renderer/
│  ├─ index.html
│  ├─ overlay.html
│  └─ src/{main.ts,overlay.ts,ui.css}
├─ scripts/
│  ├─ probe-smoke.mjs           # 真机探针冒烟（不回显进程标题/路径）
│  └─ mock-api.mjs              # 本地假后端（单测/E2E 用）
└─ .gitignore                   # node_modules/ dist/ release/ .data/
```

---

### Task 1: 脚手架 + 工具链闸门

**Files:**
- Create: `apps/exam-client/package.json`, `tsconfig.json`, `tsconfig.renderer.json`, `vitest.config.ts`, `.gitignore`, `README.md`
- Test: `apps/exam-client/core/smoke.test.ts`

**Interfaces:**
- Consumes: 无
- Produces: `npm test`（vitest run）、`npm run typecheck`、目录骨架

- [ ] **Step 1: 建目录与配置**

`package.json`：

```json
{
  "name": "scj-exam-client",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "main": "dist/main/index.js",
  "scripts": {
    "build:main": "tsc -p tsconfig.json",
    "build:renderer": "vite build renderer",
    "build": "npm run build:main && npm run build:renderer",
    "dev": "npm run build && electron .",
    "typecheck": "tsc -p tsconfig.json --noEmit && tsc -p tsconfig.renderer.json --noEmit",
    "test": "vitest run",
    "smoke:probes": "node scripts/probe-smoke.mjs",
    "mock": "node scripts/mock-api.mjs"
  },
  "devDependencies": {
    "electron": "38.2.2",
    "typescript": "5.9.3",
    "vite": "7.1.5",
    "vitest": "4.0.18"
  },
  "dependencies": {
    "qrcode-generator": "1.5.0"
  }
}
```

`tsconfig.json`（主进程/core/probes）：`module: NodeNext`、`target: ES2022`、`outDir: dist`、`rootDir: .`、`strict: true`、`include: ["core/**/*.ts","probes/**/*.ts","main/**/*.ts"]`，`exclude` 掉 `**/*.test.ts`。
`tsconfig.renderer.json`：`lib: ["ES2022","DOM"]`、`module: ESNext`、`moduleResolution: Bundler`、`noEmit`。
`vitest.config.ts`：`test.include = ["core/**/*.test.ts","probes/**/*.test.ts","main/**/*.test.ts"]`、`environment: "node"`。
`.gitignore`：`node_modules/`、`dist/`、`release/`、`.data/`。

- [ ] **Step 2: 安装依赖（工具链闸门）**

Run: `cd apps/exam-client && npm install --registry=https://registry.npmmirror.com`

Expected: `node_modules/electron/dist/electron.exe` 存在。

**若 Electron 二进制下载被拦截**：立刻停止，向人类伙伴报告，并给出两条备选（A：改走 headless Edge `--app=` 外壳；B：批准安装 Rust+MSVC 后改 Tauri），**不得**自行安装系统级组件或静默降级为“纯网页”。

- [ ] **Step 3: 写冒烟测试并看到红**

```ts
import { describe, expect, it } from 'vitest';
import { CONSENT_VERSION } from './consent';

describe('scaffold', () => {
  it('consent version is frozen', () => {
    expect(CONSENT_VERSION).toBe('2026-10-29-v1');
  });
});
```

Run: `npm test -- core/smoke.test.ts`
Expected: FAIL（`Cannot find module './consent'`）。

- [ ] **Step 4: 最小实现**

`core/consent.ts`：

```ts
export const CONSENT_VERSION = '2026-10-29-v1';

export const CONSENT_TEXT = [
  '本场考试将启用作答客户端监考。客户端在考试期间仅采集并上报以下信息：',
  '进程名称、前台窗口类别、是否全屏、显示器数量、远程桌面/虚拟机检测结果、客户端版本、系统版本、设备实例标识、心跳与事件时间。',
  '客户端不会采集屏幕画面、摄像头、麦克风、键盘输入、剪贴板内容、文件内容、浏览历史或网络流量内容；不会读取你的源码或答卷正文；不会仅凭自动信号扣分、判作弊或修改成绩。',
  '采集的信息仅用于本场考试监考与事后追溯，保留 1 年；仅任课教师、授权监考和平台管理员可访问。你可以在考后申请查询本人记录。',
  '考试期间请保持客户端运行，不得关闭、登出或切换到其他程序。如遇设备或网络故障，请立即举手联系监考。'
] as const;

export function consentSatisfied(stored: string | null | undefined): boolean {
  return stored === CONSENT_VERSION;
}
```

Run: `npm test -- core/smoke.test.ts` → PASS；`npm run typecheck` → 0 error。

- [ ] **Step 5: 提交**

```bash
git add apps/exam-client
git commit -m "chore(exam-client): scaffold Electron client with frozen consent text"
```

---

### Task 2: 规则匹配（进程白名单匹配）

**Files:**
- Create: `apps/exam-client/core/rules.ts`, `core/rules.test.ts`

**Interfaces:**
- Consumes: 无
- Produces:
  - `type RuleCategory = 'browser'|'chat'|'remote'|'devtool'|'vm'|'system'`
  - `type Rule = { ruleId: string; processName: string; category: RuleCategory; action: 'flag'|'block' }`
  - `type ProcLike = { name: string; pid: number; parentPid?: number }`
  - `type RuleMatch = { ruleId: string; processName: string; category: RuleCategory; pid: number }`
  - `matchRules(rules: Rule[], procs: ProcLike[], opts?: { selfNames?: string[]; selfPids?: number[] }): RuleMatch[]`
  - `matchRules` 语义：名称大小写不敏感、`ruleId` 去重（保留最小 pid）、排除自身进程名/PID 及其子进程、忽略空 `ruleId` 或非法 `category`。

- [ ] **Step 1: 写失败测试**

```ts
import { describe, expect, it } from 'vitest';
import { matchRules, type Rule } from './rules';

const rules: Rule[] = [
  { ruleId: 'chat.wechat', processName: 'WeChat.exe', category: 'chat', action: 'flag' },
  { ruleId: 'remote.todesk', processName: 'ToDesk.exe', category: 'remote', action: 'flag' }
];

describe('matchRules', () => {
  it('matches exe names case-insensitively and is stable per rule', () => {
    const m = matchRules(rules, [
      { name: 'wechat.exe', pid: 900 },
      { name: 'WECHAT.EXE', pid: 500 }
    ]);
    expect(m).toEqual([{ ruleId: 'chat.wechat', processName: 'wechat.exe', category: 'chat', pid: 500 }]);
  });

  it('never matches the client itself or its children', () => {
    const m = matchRules(
      [{ ruleId: 'self', processName: 'electron.exe', category: 'browser', action: 'flag' }],
      [{ name: 'electron.exe', pid: 100 }, { name: 'electron.exe', pid: 101, parentPid: 100 }],
      { selfNames: ['electron.exe'], selfPids: [100] }
    );
    expect(m).toEqual([]);
  });

  it('drops rules with empty id or unknown category', () => {
    const m = matchRules(
      [
        { ruleId: '', processName: 'chrome.exe', category: 'browser', action: 'flag' },
        { ruleId: 'x', processName: 'chrome.exe', category: 'unknown' as never, action: 'flag' }
      ],
      [{ name: 'chrome.exe', pid: 1 }]
    );
    expect(m).toEqual([]);
  });
});
```

Run: `npm test -- core/rules.test.ts` → FAIL（模块不存在）。

- [ ] **Step 2: 实现**

```ts
export type RuleCategory = 'browser' | 'chat' | 'remote' | 'devtool' | 'vm' | 'system';
export type Rule = { ruleId: string; processName: string; category: RuleCategory; action: 'flag' | 'block' };
export type ProcLike = { name: string; pid: number; parentPid?: number };
export type RuleMatch = { ruleId: string; processName: string; category: RuleCategory; pid: number };

const CATEGORIES = new Set<string>(['browser', 'chat', 'remote', 'devtool', 'vm', 'system']);

export function matchRules(
  rules: Rule[],
  procs: ProcLike[],
  opts: { selfNames?: string[]; selfPids?: number[] } = {}
): RuleMatch[] {
  const selfNames = new Set((opts.selfNames ?? []).map((n) => n.toLowerCase()));
  const selfPids = new Set(opts.selfPids ?? []);
  for (const p of procs) {
    if (p.parentPid !== undefined && selfPids.has(p.parentPid)) selfPids.add(p.pid);
  }
  const byName = new Map<string, ProcLike>();
  for (const p of procs) {
    if (selfPids.has(p.pid) || selfNames.has(p.name.toLowerCase())) continue;
    const key = p.name.toLowerCase();
    const prev = byName.get(key);
    if (!prev || p.pid < prev.pid) byName.set(key, p);
  }
  const seen = new Set<string>();
  const out: RuleMatch[] = [];
  for (const r of rules) {
    if (!r.ruleId || !CATEGORIES.has(r.category) || seen.has(r.ruleId)) continue;
    const hit = byName.get(r.processName.toLowerCase());
    if (!hit) continue;
    seen.add(r.ruleId);
    out.push({ ruleId: r.ruleId, processName: hit.name, category: r.category, pid: hit.pid });
  }
  return out;
}
```

Run: `npm test -- core/rules.test.ts` → 3 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/core
git commit -m "feat(exam-client): rule matching with self-process exclusion"
```

---

### Task 3: 二维码轮换与轮询节奏

**Files:**
- Create: `apps/exam-client/core/qr.ts`, `core/entry.ts`, `core/qr.test.ts`, `core/entry.test.ts`

**Interfaces:**
- Consumes: spec §4.3/§4.4 的时间语义（`qrExpiresAt` 为 epoch 毫秒）
- Produces:
  - `class QrRotation { constructor(expiresAt: number); tick(now: number): 'none' | 'refresh' | 'expired'; reset(expiresAt: number): void }`
  - `resolvePollDelay(status: string): number | null`（`pending` → 2000，其余 → null）
  - `canRefreshQr(status: string): boolean`（仅 `pending`）

- [ ] **Step 1: 写失败测试**

```ts
import { describe, expect, it } from 'vitest';
import { QrRotation } from './qr';
import { canRefreshQr, resolvePollDelay } from './entry';

const T0 = 1_760_000_000_000;

describe('QrRotation', () => {
  it('asks for refresh at 45s and expires at 60s', () => {
    const q = new QrRotation(T0 + 60_000);
    expect(q.tick(T0 + 44_999)).toBe('none');
    expect(q.tick(T0 + 45_000)).toBe('refresh');
  });
  it('expires when ttl elapsed', () => {
    const q = new QrRotation(T0 + 60_000);
    expect(q.tick(T0 + 60_000)).toBe('expired');
  });
  it('refreshes at most once per ttl and resets cleanly', () => {
    const q = new QrRotation(T0 + 60_000);
    expect(q.tick(T0 + 45_000)).toBe('refresh');
    expect(q.tick(T0 + 45_100)).toBe('none');
    q.reset(T0 + 60_000 + 60_000);
    expect(q.tick(T0 + 60_000 + 44_000)).toBe('none');
    expect(q.tick(T0 + 60_000 + 45_000)).toBe('refresh');
  });
});

describe('entry pacing', () => {
  it('polls every 2s while pending, stops otherwise', () => {
    expect(resolvePollDelay('pending')).toBe(2000);
    for (const s of ['authorized', 'rejected', 'expired', 'ended']) expect(resolvePollDelay(s)).toBeNull();
  });
  it('only pending can refresh qr', () => {
    expect(canRefreshQr('pending')).toBe(true);
    expect(canRefreshQr('authorized')).toBe(false);
  });
});
```

Run: `npm test -- core/qr.test.ts core/entry.test.ts` → FAIL。

- [ ] **Step 2: 实现**

```ts
// core/qr.ts
export const QR_TTL_MS = 60_000;
export const QR_REFRESH_MS = 45_000;

export class QrRotation {
  private expiresAt: number;
  private refreshed = false;
  constructor(expiresAt: number) { this.expiresAt = expiresAt; }
  reset(expiresAt: number): void { this.expiresAt = expiresAt; this.refreshed = false; }
  tick(now: number): 'none' | 'refresh' | 'expired' {
    if (now >= this.expiresAt) return 'expired';
    if (!this.refreshed && now >= this.expiresAt - (QR_TTL_MS - QR_REFRESH_MS)) {
      this.refreshed = true;
      return 'refresh';
    }
    return 'none';
  }
}
```

```ts
// core/entry.ts
export const POLL_MS = 2000;

export function resolvePollDelay(status: string): number | null {
  return status === 'pending' ? POLL_MS : null;
}

export function canRefreshQr(status: string): boolean {
  return status === 'pending';
}

export function entryErrorText(status: string, message: string): string {
  if (message) return message;
  if (status === 'rejected') return '监考已拒绝入场，请联系监考';
  if (status === 'expired') return '二维码已过期，请刷新';
  if (status === 'ended') return '本场客户端会话已结束，请重新入场';
  return '入场未完成，请稍后重试';
}
```

Run: `npm test -- core/qr.test.ts core/entry.test.ts` → 5 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/core
git commit -m "feat(exam-client): qr rotation and entry polling pace"
```

---

### Task 4: 事件白名单、批量与心跳载荷

**Files:**
- Create: `apps/exam-client/core/events.ts`, `core/events.test.ts`

**Interfaces:**
- Consumes: Task 2 的 `Rule`/`RuleCategory`
- Produces:
  - `type ClientEventType = 'client_app'|'client_remote'|'client_vm'|'client_tamper'|'client_focus'|'client_multi_display'|'client_offline'`
  - `type ClientEvent = { type: ClientEventType; ruleId: string; processName: string; category: RuleCategory; occurredAt: number; count: number }`
  - `sanitizeEvent(input: unknown): ClientEvent | null`（丢弃非法 type、非白名单字段、截断 `processName` 到 64、`count` 夹到 1..999）
  - `class EventBuffer { push(events: ClientEvent[]): void; take(max?: number): ClientEvent[]; size(): number; clear(): void }`
  - `buildHeartbeat(state: { seq: number; fullscreen: boolean; monitorCount: number; foregroundCategory: 'exam'|'other'; clockSkewMs: number; matches: RuleMatch[] }): object`（`matchedRules` ≤ 20，只含 `ruleId/processName/category`）
  - `MAX_BATCH = 20`

- [ ] **Step 1: 写失败测试**

```ts
import { describe, expect, it } from 'vitest';
import { EventBuffer, MAX_BATCH, buildHeartbeat, sanitizeEvent } from './events';

describe('sanitizeEvent', () => {
  it('keeps only whitelisted fields', () => {
    const e = sanitizeEvent({
      type: 'client_app', ruleId: 'chat.wechat', processName: 'WeChat.exe', category: 'chat',
      occurredAt: 1, count: 2, windowTitle: 'secret', path: 'C:\\x', clipboard: 'abc'
    });
    expect(e).toEqual({ type: 'client_app', ruleId: 'chat.wechat', processName: 'WeChat.exe', category: 'chat', occurredAt: 1, count: 2 });
    expect(Object.keys(e!).sort()).toEqual(['category', 'count', 'occurredAt', 'processName', 'ruleId', 'type']);
  });
  it('rejects unknown types and clamps values', () => {
    expect(sanitizeEvent({ type: 'hack', ruleId: 'r', processName: 'p', category: 'chat', occurredAt: 1, count: 1 })).toBeNull();
    const e = sanitizeEvent({ type: 'client_focus', ruleId: 'focus.blur', processName: 'x'.repeat(90), category: 'system', occurredAt: 1, count: 5000 })!;
    expect(e.processName.length).toBe(64);
    expect(e.count).toBe(999);
  });
});

describe('EventBuffer', () => {
  it('caps batches at MAX_BATCH', () => {
    const b = new EventBuffer();
    for (let i = 0; i < 25; i++) b.push([{ type: 'client_focus', ruleId: 'r', processName: 'p', category: 'system', occurredAt: i, count: 1 }]);
    expect(b.take()).toHaveLength(MAX_BATCH);
    expect(b.size()).toBe(5);
  });
});

describe('buildHeartbeat', () => {
  it('caps matchedRules at 20 and strips pid', () => {
    const matches = Array.from({ length: 25 }, (_, i) => ({ ruleId: 'r' + i, processName: 'p.exe', category: 'chat' as const, pid: i }));
    const hb = buildHeartbeat({ seq: 3, fullscreen: true, monitorCount: 2, foregroundCategory: 'exam', clockSkewMs: 12, matches }) as any;
    expect(hb.matchedRules).toHaveLength(20);
    expect(hb.matchedRules[0]).toEqual({ ruleId: 'r0', processName: 'p.exe', category: 'chat' });
    expect(hb.seq).toBe(3);
  });
});
```

Run: `npm test -- core/events.test.ts` → FAIL。

- [ ] **Step 2: 实现**

```ts
import type { RuleCategory, RuleMatch } from './rules';

export const MAX_BATCH = 20;
export const MAX_MATCHED_RULES = 20;

export type ClientEventType =
  | 'client_app' | 'client_remote' | 'client_vm'
  | 'client_tamper' | 'client_focus' | 'client_multi_display' | 'client_offline';

export type ClientEvent = {
  type: ClientEventType;
  ruleId: string;
  processName: string;
  category: RuleCategory;
  occurredAt: number;
  count: number;
};

const TYPES = new Set<ClientEventType>([
  'client_app', 'client_remote', 'client_vm', 'client_tamper', 'client_focus', 'client_multi_display', 'client_offline'
]);
const CATS = new Set<string>(['browser', 'chat', 'remote', 'devtool', 'vm', 'system']);

export function sanitizeEvent(input: unknown): ClientEvent | null {
  if (!input || typeof input !== 'object') return null;
  const v = input as Record<string, unknown>;
  if (typeof v.type !== 'string' || !TYPES.has(v.type as ClientEventType)) return null;
  if (typeof v.ruleId !== 'string' || !v.ruleId) return null;
  if (typeof v.processName !== 'string') return null;
  if (typeof v.category !== 'string' || !CATS.has(v.category)) return null;
  if (typeof v.occurredAt !== 'number' || !Number.isFinite(v.occurredAt)) return null;
  const rawCount = typeof v.count === 'number' && Number.isFinite(v.count) ? Math.floor(v.count) : 1;
  return {
    type: v.type as ClientEventType,
    ruleId: v.ruleId.slice(0, 64),
    processName: v.processName.slice(0, 64),
    category: v.category as RuleCategory,
    occurredAt: v.occurredAt,
    count: Math.min(999, Math.max(1, rawCount))
  };
}

export class EventBuffer {
  private items: ClientEvent[] = [];
  push(events: ClientEvent[]): void { this.items.push(...events); }
  size(): number { return this.items.length; }
  clear(): void { this.items = []; }
  take(max = MAX_BATCH): ClientEvent[] { return this.items.splice(0, max); }
}

export function buildHeartbeat(state: {
  seq: number; fullscreen: boolean; monitorCount: number;
  foregroundCategory: 'exam' | 'other'; clockSkewMs: number; matches: RuleMatch[];
}) {
  return {
    seq: state.seq,
    fullscreen: state.fullscreen,
    monitorCount: state.monitorCount,
    foregroundCategory: state.foregroundCategory,
    clockSkewMs: state.clockSkewMs,
    matchedRules: state.matches.slice(0, MAX_MATCHED_RULES).map((m) => ({
      ruleId: m.ruleId, processName: m.processName, category: m.category
    }))
  };
}
```

Run: `npm test -- core/events.test.ts` → 4 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/core
git commit -m "feat(exam-client): whitelisted event buffer and heartbeat payload"
```

---

### Task 5: PowerShell 探针（进程 / 会话 / 系统）

**Files:**
- Create: `apps/exam-client/probes/ps/processes.ps1`, `probes/ps/session.ps1`, `probes/ps/system.ps1`
- Create: `apps/exam-client/probes/parse.ts`, `probes/parse.test.ts`

**Interfaces:**
- Consumes: Task 2 的 `ProcLike`
- Produces:
  - `parseProcessList(raw: string): ProcLike[]`（`Get-CimInstance` → JSON 数组；容忍 BOM、空数组、单对象）
  - `parseSessionInfo(raw: string): { fullscreen: boolean; monitorCount: number; foregroundCategory: 'exam' | 'other'; remoteSession: boolean }`
  - `parseSystemInfo(raw: string): { osVersion: string; vmSuspect: boolean; model: string }`
  - PowerShell 脚本必须以 `ConvertTo-Json -Compress` 输出**单行** JSON，并**只输出白名单字段**

- [ ] **Step 1: 写失败测试（固定样例，不依赖真机）**

```ts
import { describe, expect, it } from 'vitest';
import { parseProcessList, parseSessionInfo, parseSystemInfo } from './parse';

describe('parseProcessList', () => {
  it('reads CIM JSON and strips non-whitelisted fields', () => {
    const raw = '\uFEFF[{"Name":"WeChat.exe","ProcessId":900,"ParentProcessId":1,"CommandLine":"--secret"}]';
    expect(parseProcessList(raw)).toEqual([{ name: 'WeChat.exe', pid: 900, parentPid: 1 }]);
  });
  it('tolerates a single object and empty output', () => {
    expect(parseProcessList('{"Name":"a.exe","ProcessId":2,"ParentProcessId":0}')).toHaveLength(1);
    expect(parseProcessList('')).toEqual([]);
  });
});

describe('parseSessionInfo', () => {
  it('parses fullscreen/monitor/remote booleans', () => {
    expect(parseSessionInfo('{"fullscreen":true,"monitorCount":2,"foregroundCategory":"exam","remoteSession":false}'))
      .toEqual({ fullscreen: true, monitorCount: 2, foregroundCategory: 'exam', remoteSession: false });
  });
  it('falls back safely on garbage', () => {
    expect(parseSessionInfo('not json')).toEqual({ fullscreen: false, monitorCount: 1, foregroundCategory: 'other', remoteSession: false });
  });
});

describe('parseSystemInfo', () => {
  it('marks vm vendors', () => {
    expect(parseSystemInfo('{"osVersion":"Windows 11 23H2","model":"VirtualBox"}').vmSuspect).toBe(true);
    expect(parseSystemInfo('{"osVersion":"Windows 11 23H2","model":"XPS 15"}').vmSuspect).toBe(false);
  });
});
```

Run: `npm test -- probes/parse.test.ts` → FAIL。

- [ ] **Step 2: 实现解析（严格白名单）**

```ts
import type { ProcLike } from '../core/rules';

const VM_HINTS = ['virtualbox', 'vmware', 'qemu', 'hyper-v', 'parallels', 'xen'];

export function parseProcessList(raw: string): ProcLike[] {
  if (!raw) return [];
  let data: unknown;
  try { data = JSON.parse(raw.replace(/^\uFEFF/, '')); } catch { return []; }
  const arr = Array.isArray(data) ? data : [data];
  const out: ProcLike[] = [];
  for (const item of arr) {
    if (!item || typeof item !== 'object') continue;
    const v = item as Record<string, unknown>;
    if (typeof v.Name !== 'string' || typeof v.ProcessId !== 'number') continue;
    out.push({ name: v.Name, pid: v.ProcessId, parentPid: typeof v.ParentProcessId === 'number' ? v.ParentProcessId : undefined });
  }
  return out;
}

export function parseSessionInfo(raw: string) {
  const fallback = { fullscreen: false, monitorCount: 1, foregroundCategory: 'other' as const, remoteSession: false };
  if (!raw) return fallback;
  try {
    const v = JSON.parse(raw.replace(/^\uFEFF/, '')) as Record<string, unknown>;
    return {
      fullscreen: v.fullscreen === true,
      monitorCount: typeof v.monitorCount === 'number' && v.monitorCount > 0 ? Math.floor(v.monitorCount) : 1,
      foregroundCategory: v.foregroundCategory === 'exam' ? ('exam' as const) : ('other' as const),
      remoteSession: v.remoteSession === true
    };
  } catch { return fallback; }
}

export function parseSystemInfo(raw: string) {
  if (!raw) return { osVersion: 'unknown', vmSuspect: false, model: 'unknown' };
  try {
    const v = JSON.parse(raw.replace(/^\uFEFF/, '')) as Record<string, unknown>;
    const model = typeof v.model === 'string' ? v.model.slice(0, 80) : 'unknown';
    const osVersion = typeof v.osVersion === 'string' ? v.osVersion.slice(0, 80) : 'unknown';
    const lower = model.toLowerCase();
    return { osVersion, model, vmSuspect: VM_HINTS.some((h) => lower.includes(h)) };
  } catch {
    return { osVersion: 'unknown', vmSuspect: false, model: 'unknown' };
  }
}
```

- [ ] **Step 3: 写三个 PS 脚本（只输出白名单字段）**

`processes.ps1`：

```powershell
$ErrorActionPreference = 'SilentlyContinue'
Get-CimInstance Win32_Process | Select-Object Name, ProcessId, ParentProcessId |
  ConvertTo-Json -Compress
```

`session.ps1`：

```powershell
$ErrorActionPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class ScjWin {
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern IntPtr GetShellWindow();
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
}
"@
$screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
$hwnd = [ScjWin]::GetForegroundWindow()
$r = New-Object ScjWin+RECT
[void][ScjWin]::GetWindowRect($hwnd, [ref]$r)
$fullscreen = ($r.Left -le $screen.Left) -and ($r.Top -le $screen.Top) -and
              ($r.Right -ge $screen.Right) -and ($r.Bottom -ge $screen.Bottom)
$remote = [bool]((Get-Process -Id $PID).SessionId -ne (Get-Process -Id (Get-Process -Name explorer | Select-Object -First 1).Id).SessionId)
$fgCat = if ($hwnd -ne [IntPtr]::Zero -and $hwnd -ne [ScjWin]::GetShellWindow()) { 'exam' } else { 'other' }
[pscustomobject]@{
  fullscreen = [bool]$fullscreen
  monitorCount = [int]([System.Windows.Forms.Screen]::AllScreens.Count)
  foregroundCategory = $fgCat
  remoteSession = $remote
} | ConvertTo-Json -Compress
```

`system.ps1`：

```powershell
$ErrorActionPreference = 'SilentlyContinue'
$os = Get-CimInstance Win32_OperatingSystem
$cs = Get-CimInstance Win32_ComputerSystem
[pscustomobject]@{
  osVersion = "$($os.Caption) $($os.Version)"
  model = [string]$cs.Model
} | ConvertTo-Json -Compress
```

Run: `npm test -- probes/parse.test.ts` → 5 passed。

- [ ] **Step 4: 提交**

```bash
git add apps/exam-client/probes
git commit -m "feat(exam-client): windows probes with strict whitelist parsing"
```

---

### Task 6: 探针执行器与真机冒烟

**Files:**
- Create: `apps/exam-client/probes/runner.ts`, `probes/runner.test.ts`, `probes/index.ts`, `apps/exam-client/scripts/probe-smoke.mjs`

**Interfaces:**
- Consumes: Task 2/5
- Produces:
  - `runScript(name: 'processes'|'session'|'system', timeoutMs = 3000): Promise<string>`（`execFile` + `-NoProfile -NonInteractive -ExecutionPolicy Bypass -File`，**不经 shell**，超时杀进程，stdout 上限 2MB）
  - `collectSnapshot(deps?: { run?: typeof runScript }): Promise<ProbeSnapshot>`，其中
    `ProbeSnapshot = { procs: ProcLike[]; fullscreen: boolean; monitorCount: number; foregroundCategory: 'exam'|'other'; remoteSession: boolean; osVersion: string; vmSuspect: boolean; takenAt: number }`
  - 冒烟脚本输出**只含计数与布尔值**，绝不打印进程名以外字段（也绝不打印其他进程名列表全文）

- [ ] **Step 1: 测试执行器接口（注入假 runner）**

```ts
import { describe, expect, it } from 'vitest';
import { collectSnapshot } from './index';

describe('collectSnapshot', () => {
  it('merges probe outputs and defaults on failure', async () => {
    const run = async (name: string) => {
      if (name === 'processes') return '[{"Name":"a.exe","ProcessId":1,"ParentProcessId":0}]';
      if (name === 'session') return '{"fullscreen":true,"monitorCount":1,"foregroundCategory":"exam","remoteSession":false}';
      if (name === 'system') return '{"osVersion":"Windows 11","model":"XPS"}';
      throw new Error('unexpected');
    };
    const s = await collectSnapshot({ run });
    expect(s.procs).toHaveLength(1);
    expect(s.fullscreen).toBe(true);
    expect(s.vmSuspect).toBe(false);
    expect(typeof s.takenAt).toBe('number');
  });

  it('degrades to safe defaults when a probe throws', async () => {
    const s = await collectSnapshot({ run: async () => { throw new Error('timeout'); } });
    expect(s.procs).toEqual([]);
    expect(s.fullscreen).toBe(false);
    expect(s.monitorCount).toBe(1);
    expect(s.osVersion).toBe('unknown');
  });
});
```

Run: `npm test -- probes/runner.test.ts` → FAIL。

- [ ] **Step 2: 实现**

```ts
// probes/runner.ts
import { execFile } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));

export function runScript(name: 'processes' | 'session' | 'system', timeoutMs = 3000): Promise<string> {
  const script = join(here, 'ps', `${name}.ps1`);
  return new Promise((resolve, reject) => {
    execFile(
      'powershell.exe',
      ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', script],
      { timeout: timeoutMs, windowsHide: true, maxBuffer: 2 * 1024 * 1024 },
      (err, stdout) => (err ? reject(err) : resolve(stdout))
    );
  });
}
```

```ts
// probes/index.ts
import { parseProcessList, parseSessionInfo, parseSystemInfo } from './parse';
import { runScript } from './runner';
import type { ProcLike } from '../core/rules';

export type ProbeSnapshot = {
  procs: ProcLike[]; fullscreen: boolean; monitorCount: number;
  foregroundCategory: 'exam' | 'other'; remoteSession: boolean;
  osVersion: string; vmSuspect: boolean; takenAt: number;
};

export async function collectSnapshot(deps: { run?: typeof runScript } = {}): Promise<ProbeSnapshot> {
  const run = deps.run ?? runScript;
  const safe = async (n: 'processes' | 'session' | 'system') => { try { return await run(n); } catch { return ''; } };
  const [p, s, y] = await Promise.all([safe('processes'), safe('session'), safe('system')]);
  const session = parseSessionInfo(s);
  const system = parseSystemInfo(y);
  return {
    procs: parseProcessList(p),
    ...session,
    osVersion: system.osVersion,
    vmSuspect: system.vmSuspect,
    takenAt: Date.now()
  };
}
```

`scripts/probe-smoke.mjs`：调用 `collectSnapshot`，输出 `{ ok, processCount, fullscreen, monitorCount, remoteSession, vmSuspect, osVersion }`，并对 `processCount > 0`、`monitorCount >= 1` 断言；失败时 `process.exit(1)`。

- [ ] **Step 3: 跑单测与真机冒烟**

Run: `npm test -- probes/runner.test.ts` → 2 passed
Run: `npm run smoke:probes`
Expected（真机）：`processCount > 0`，`monitorCount >= 1`，退出码 0。

- [ ] **Step 4: 提交**

```bash
git add apps/exam-client/probes apps/exam-client/scripts
git commit -m "feat(exam-client): probe runner and live smoke"
```

---

### Task 7: API 客户端（登录 / 入场 / 心跳 / 上报 / 结束 / 规则）

**Files:**
- Create: `apps/exam-client/main/config.ts`, `main/api.ts`, `main/api.test.ts`, `scripts/mock-api.mjs`

**Interfaces:**
- Consumes: P0 spec §4 契约
- Produces:
  - `createApi(baseUrl: string, fetchImpl = fetch)` →
    `login({username,password}): Promise<string>`（返回 accessToken）
    `start({activityId, deviceId, clientVersion, osVersion, consentVersion}, token)`
    `refreshQr(entryTicket, token)`
    `entryStatus(entryTicket, token)`
    `entryPassword(entryTicket, password, token)`
    `heartbeat(body, clientToken)`
    `report(events, clientToken)`
    `end(reason, clientToken)`
    `rules(version?): Promise<{ data: unknown; serverTime: number }>`
  - `rules()` 的 `serverTime` 取自响应头 `Date`（秒级精度，足以支撑 120 秒阈值），缺失时回退本机 `Date.now()`；这是自检阶段唯一可用的服务端时间源（`entry/start` 的 `serverTime` 在入场后才拿到，用于复核）
  - 统一行为：`R.code !== 200` 抛 `ApiError(code, message)`；网络错误抛 `ApiError(0, '网络不可用，请检查网络或联系监考')`；**不重试有副作用的 `entry/password`**
  - `ApiError` 携带可直接展示的中文 `message`

- [ ] **Step 1: 写失败测试（真实 HTTP 于 127.0.0.1，假后端脚本）**

```ts
import { beforeAll, describe, expect, it } from 'vitest';
import { spawn } from 'node:child_process';
import { createApi, ApiError } from './api';

let base = '';
const token = 'tok';

beforeAll(async () => {
  const p = spawn(process.execPath, ['scripts/mock-api.mjs'], { stdio: ['ignore', 'pipe', 'inherit'] });
  base = await new Promise<string>((resolve, reject) => {
    p.stdout.on('data', (d) => { const m = /LISTEN (\d+)/.exec(String(d)); if (m) resolve(`http://127.0.0.1:${m[1]}`); });
    setTimeout(() => reject(new Error('mock api timeout')), 5000);
  });
});

describe('api', () => {
  it('logs in and returns access token', async () => {
    const api = createApi(base);
    await expect(api.login({ username: 'student1', password: 'Student@123' })).resolves.toBe(token);
  });
  it('sends bearer token and client-token header', async () => {
    const api = createApi(base, async (url, init) => {
      expect(url).toBe(base + '/scj/proctor/client/heartbeat');
      expect((init!.headers as any)['X-SCJ-Client-Token']).toBe('c'.repeat(48));
      expect((init!.headers as any).Authorization).toBe('Bearer tok');
      return new Response(JSON.stringify({ code: 200, data: { seq: 1 } }), { status: 200 });
    });
    await api.heartbeat({ seq: 1 }, 'c'.repeat(48), 'tok');
  });
  it('maps business failure to ApiError with msg', async () => {
    const api = createApi(base);
    await expect(api.entryPassword('t'.repeat(32), 'WRONG123', token))
      .rejects.toMatchObject({ code: 500, message: '密码错误，剩余 4 次' });
  });
});
```

Run: `npm test -- main/api.test.ts` → FAIL。

- [ ] **Step 2: 实现 mock 后端 + API 客户端**

`scripts/mock-api.mjs`：`http.createServer`，路由 `POST /auth/login`（回 `{code:200,data:{access_token:'tok'}}`）、`POST /scj/proctor/client/entry/password`（密码 `ABCD2345` 成功，其余 `{code:500,msg:'密码错误，剩余 4 次'}`），其余路由回 `{code:200,data:{}}`；监听 0 端口并 `console.log('LISTEN ' + port)`。

`main/api.ts` 关键结构：

```ts
export class ApiError extends Error {
  constructor(public code: number, message: string) { super(message); }
}

type R<T> = { code: number; msg?: string; data: T };

export function createApi(baseUrl: string, fetchImpl: typeof fetch = fetch) {
  async function call<T>(path: string, init: RequestInit & { token?: string; clientToken?: string } = {}): Promise<T> {
    const headers: Record<string, string> = { 'Content-Type': 'application/json', clientid: CLIENT_ID };
    if (init.token) headers.Authorization = `Bearer ${init.token}`;
    if (init.clientToken) headers['X-SCJ-Client-Token'] = init.clientToken;
    let res: Response;
    try {
      res = await fetchImpl(baseUrl + path, { ...init, headers, signal: AbortSignal.timeout(8000) });
    } catch {
      throw new ApiError(0, '网络不可用，请检查网络或联系监考');
    }
    let body: R<T>;
    try { body = (await res.json()) as R<T>; } catch { throw new ApiError(res.status, '服务返回异常，请联系监考'); }
    if (body.code !== 200) throw new ApiError(body.code, body.msg || '操作失败');
    return body.data;
  }
  return {
    async login(p: { username: string; password: string }) {
      const d = await call<{ access_token: string }>('/auth/login', {
        method: 'POST',
        body: JSON.stringify({ clientId: CLIENT_ID, grantType: 'password', tenantId: '000000', ...p })
      });
      return d.access_token;
    },
    start: (b: object, token: string) => call('/scj/proctor/client/entry/start', { method: 'POST', body: JSON.stringify(b), token }),
    refreshQr: (entryTicket: string, token: string) => call('/scj/proctor/client/entry/refresh-qr', { method: 'POST', body: JSON.stringify({ entryTicket }), token }),
    entryStatus: (entryTicket: string, token: string) => call(`/scj/proctor/client/entry/status?entryTicket=${encodeURIComponent(entryTicket)}`, { token }),
    entryPassword: (entryTicket: string, password: string, token: string) => call('/scj/proctor/client/entry/password', { method: 'POST', body: JSON.stringify({ entryTicket, password }), token }),
    heartbeat: (b: object, clientToken: string, token?: string) => call('/scj/proctor/client/heartbeat', { method: 'POST', body: JSON.stringify(b), clientToken, token }),
    report: (events: object[], clientToken: string, token?: string) => call('/scj/proctor/client/report', { method: 'POST', body: JSON.stringify({ events }), clientToken, token }),
    end: (reason: 'submit' | 'close' | 'crash', clientToken: string, token?: string) => call('/scj/proctor/client/end', { method: 'POST', body: JSON.stringify({ reason }), clientToken, token }),
    rules: async (version?: string) => {
      const res = await fetchImpl(`${baseUrl}/scj/proctor/client/rules${version ? `?version=${encodeURIComponent(version)}` : ''}`, {
        headers: { clientid: CLIENT_ID }
      });
      const body = (await res.json()) as R<unknown>;
      if (body.code !== 200) throw new ApiError(body.code, body.msg || '操作失败');
      const header = res.headers.get('date');
      const parsed = header ? Date.parse(header) : NaN;
      return { data: body.data, serverTime: Number.isFinite(parsed) ? parsed : Date.now() };
    }
  };
}
```

`main/config.ts`：`BASE_URL`（env `SCJ_BASE_URL` 默认 `http://127.0.0.1:18080`）、`CLIENT_ID = 'e5cd7e4891bf95d1d19206ce24a7b32e'`、`CLIENT_VERSION = '1.0.0'`。

Run: `npm test -- main/api.test.ts` → 3 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/main apps/exam-client/scripts
git commit -m "feat(exam-client): backend api client with error mapping"
```

---

### Task 8: 设备标识与本地状态

**Files:**
- Create: `apps/exam-client/main/store.ts`, `main/store.test.ts`

**Interfaces:**
- Consumes: 无
- Produces:
  - `type ClientState = { deviceId: string; consentVersion: string | null; accessToken: string | null; clientToken: string | null; entryTicket: string | null }`
  - `ensureDeviceId(existing: string | null, randomBytes: (n: number) => Buffer): string`（64 位小写十六进制 SHA-256）
  - `loadState(file: string): ClientState` / `saveState(file: string, s: ClientState): void`（目录不存在则创建；文件权限失败时降级为仅内存并返回警告，不抛）
  - `redact(state: ClientState): Record<string, string>`（日志用：令牌只显示长度）

- [ ] **Step 1: 写失败测试**

```ts
import { describe, expect, it } from 'vitest';
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { ensureDeviceId, loadState, redact, saveState } from './store';

describe('device id', () => {
  it('keeps a valid 64-hex id, otherwise derives from random bytes', () => {
    const valid = 'a'.repeat(64);
    expect(ensureDeviceId(valid, () => Buffer.alloc(32))).toBe(valid);
    const id = ensureDeviceId(null, () => Buffer.alloc(32, 7));
    expect(id).toMatch(/^[0-9a-f]{64}$/);
    expect(id).toBe(ensureDeviceId(null, () => Buffer.alloc(32, 7)));
  });
});

describe('state', () => {
  it('round-trips and never persists plaintext tokens in logs', () => {
    const dir = mkdtempSync(join(tmpdir(), 'scj-'));
    const file = join(dir, 'state.json');
    const st = { deviceId: 'b'.repeat(64), consentVersion: '2026-10-29-v1', accessToken: 'x'.repeat(20), clientToken: null, entryTicket: null };
    saveState(file, st);
    expect(loadState(file)).toEqual(st);
    const logged = JSON.stringify(redact(st));
    expect(logged).not.toContain('x'.repeat(20));
    expect(logged).toContain('len=20');
    expect(readFileSync(file, 'utf8')).toContain('2026-10-29-v1');
  });
});
```

Run: `npm test -- main/store.test.ts` → FAIL。

- [ ] **Step 2: 实现**

```ts
import { createHash } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';

export type ClientState = {
  deviceId: string; consentVersion: string | null;
  accessToken: string | null; clientToken: string | null; entryTicket: string | null;
};

const EMPTY: ClientState = { deviceId: '', consentVersion: null, accessToken: null, clientToken: null, entryTicket: null };

export function ensureDeviceId(existing: string | null, randomBytes: (n: number) => Buffer): string {
  if (existing && /^[0-9a-f]{64}$/.test(existing)) return existing;
  return createHash('sha256').update(randomBytes(32)).digest('hex');
}

export function loadState(file: string): ClientState {
  try {
    const parsed = JSON.parse(readFileSync(file, 'utf8')) as Partial<ClientState>;
    return { ...EMPTY, ...parsed, deviceId: parsed.deviceId ?? '' };
  } catch { return { ...EMPTY }; }
}

export function saveState(file: string, state: ClientState): void {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, JSON.stringify(state, null, 2), { encoding: 'utf8' });
}

export function redact(state: ClientState): Record<string, unknown> {
  const len = (v: string | null) => (v ? `len=${v.length}` : 'none');
  return {
    deviceId: state.deviceId ? `${state.deviceId.slice(0, 8)}…` : 'none',
    consentVersion: state.consentVersion,
    accessToken: len(state.accessToken),
    clientToken: len(state.clientToken),
    entryTicket: len(state.entryTicket)
  };
}
```

Run: `npm test -- main/store.test.ts` → 2 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/main
git commit -m "feat(exam-client): device identity and local state with redaction"
```

---

### Task 9: 入场引擎（自检 → 同意 → 双入口 → 授权）

**Files:**
- Create: `apps/exam-client/main/engine.ts`, `main/engine.test.ts`

**Interfaces:**
- Consumes: `core/entry.ts`、`core/consent.ts`、Task 7 的 `createApi` 返回值、Task 6 的 `ProbeSnapshot`
- Produces:
  - `evaluateSelfCheck(s: ProbeSnapshot, serverTime: number, now: number): SelfCheckResult`
    `SelfCheckResult = { ok: boolean; items: { key: string; label: string; ok: boolean; detail: string }[] }`，`key ∈ os/network/clock/monitor/vm`
  - `class EntryEngine`（只注入 `api` 与 `clientVersion`；设备标识与访问令牌作为显式参数传入，探针类型不受污染）：
    `start(activityId, snap, consent, ctx: { deviceId, accessToken })`
    `poll(entryTicket, accessToken)`
    `submitPassword(entryTicket, password, accessToken)`
  - 时钟偏差 `clockSkewMs = serverTime - now`；`|skew| > 120_000` 判自检失败（spec §7 的 client_tamper 阈值）

- [ ] **Step 1: 写失败测试**

```ts
import { describe, expect, it } from 'vitest';
import { EntryEngine, evaluateSelfCheck } from './engine';

const snap = {
  procs: [], fullscreen: true, monitorCount: 1, foregroundCategory: 'exam' as const,
  remoteSession: false, osVersion: 'Windows 11 23H2', vmSuspect: false, takenAt: 1
};

describe('evaluateSelfCheck', () => {
  it('passes a healthy machine and flags clock drift', () => {
    expect(evaluateSelfCheck(snap, 1_000_000, 1_000_000).ok).toBe(true);
    const bad = evaluateSelfCheck(snap, 1_000_000, 1_400_000);
    expect(bad.ok).toBe(false);
    expect(bad.items.find((i) => i.key === 'clock')!.ok).toBe(false);
  });
  it('flags non-windows and multi-monitor as warnings only', () => {
    const r = evaluateSelfCheck({ ...snap, osVersion: 'unknown', monitorCount: 2 }, 0, 0);
    expect(r.ok).toBe(true);
    expect(r.items.find((i) => i.key === 'monitor')!.ok).toBe(false);
  });
});

describe('EntryEngine', () => {
  const api = {
    start: async () => ({ entryTicket: 't'.repeat(32), qrToken: 'q'.repeat(32), qrExpiresAt: 999, seatNo: 'A01', ticketNo: 'T-1', entryModes: ['qr', 'password'] }),
    entryStatus: async () => ({ status: 'authorized', clientToken: 'c'.repeat(48) }),
    entryPassword: async () => ({ status: 'authorized', clientToken: 'c'.repeat(48) })
  } as any;

  it('starts only with consent and returns ticket', async () => {
    const e = new EntryEngine(api, '1.0.0');
    const ctx = { deviceId: 'a'.repeat(64), accessToken: 'tok' };
    await expect(e.start(1, snap, null, ctx)).rejects.toThrow('请先阅读并同意监考说明');
    const r = await e.start(1, snap, '2026-10-29-v1', ctx);
    expect(r.entryTicket).toHaveLength(32);
  });

  it('rejects a malformed client token', async () => {
    const bad = { ...api, entryStatus: async () => ({ status: 'authorized', clientToken: 'short' }) } as any;
    await expect(new EntryEngine(bad, '1.0.0').poll('t'.repeat(32), 'tok')).rejects.toThrow('授权返回异常');
  });
});
```

Run: `npm test -- main/engine.test.ts` → FAIL。

- [ ] **Step 2: 实现**

```ts
import { CONSENT_VERSION, consentSatisfied } from '../core/consent';
import type { ProbeSnapshot } from '../probes';
import type { ApiError } from './api';

const HEX64 = /^[0-9a-f]{64}$/;

export function evaluateSelfCheck(s: ProbeSnapshot, serverTime: number, now: number) {
  const skew = serverTime - now;
  const items = [
    { key: 'os', label: '操作系统', ok: s.osVersion !== 'unknown', detail: s.osVersion },
    { key: 'clock', label: '本机时间', ok: Math.abs(skew) <= 120_000, detail: `偏差 ${skew} ms` },
    { key: 'monitor', label: '显示器', ok: s.monitorCount === 1, detail: `${s.monitorCount} 台（多屏将计入监考提示）` },
    { key: 'vm', label: '运行环境', ok: !s.vmSuspect, detail: s.vmSuspect ? '疑似虚拟机（仅提示，不处置）' : '正常' }
  ];
  return { ok: items.every((i) => i.ok), items };
}

export class EntryEngine {
  constructor(private api: any, private clientVersion: string) {}

  async start(
    activityId: number,
    snap: ProbeSnapshot,
    consent: string | null,
    ctx: { deviceId: string; accessToken: string }
  ) {
    if (!consentSatisfied(consent)) throw new Error('请先阅读并同意监考说明');
    if (!HEX64.test(ctx.deviceId)) throw new Error('设备标识异常，请重启客户端');
    const data = await this.api.start({
      activityId, deviceId: ctx.deviceId, clientVersion: this.clientVersion,
      osVersion: snap.osVersion, consentVersion: CONSENT_VERSION
    }, ctx.accessToken);
    return {
      entryTicket: String(data.entryTicket),
      qrToken: String(data.qrToken),
      qrExpiresAt: Number(data.qrExpiresAt),
      seatNo: String(data.seatNo ?? ''),
      ticketNo: String(data.ticketNo ?? ''),
      entryModes: (data.entryModes ?? ['qr', 'password']) as string[]
    };
  }

  async poll(entryTicket: string, accessToken: string) {
    const d = await this.api.entryStatus(entryTicket, accessToken);
    if (d.status === 'authorized') {
      if (typeof d.clientToken !== 'string' || !/^[0-9a-f]{48}$/i.test(d.clientToken)) {
        throw new Error('授权返回异常，请联系监考');
      }
      return { status: 'authorized' as const, clientToken: d.clientToken };
    }
    return { status: String(d.status), message: String(d.message ?? '') };
  }

  async submitPassword(entryTicket: string, password: string, accessToken: string) {
    const d = await this.api.entryPassword(entryTicket, password, accessToken);
    if (typeof d.clientToken !== 'string' || !/^[0-9a-f]{48}$/i.test(d.clientToken)) {
      throw new Error('授权返回异常，请联系监考');
    }
    return { status: 'authorized' as const, clientToken: d.clientToken };
  }
}
```

Run: `npm test -- main/engine.test.ts` → 4 passed。

- [ ] **Step 3: 提交**

```bash
git add apps/exam-client/main
git commit -m "feat(exam-client): self-check and dual-entry engine"
```

---

### Task 10: Electron 外壳（登录 / 自检 / 同意 / 二维码 / 密码 / 考试窗 / 遮罩 / 托盘）

**Files:**
- Create: `apps/exam-client/main/index.ts`, `main/windows.ts`, `main/overlay.ts`, `main/heartbeat.ts`
- Create: `apps/exam-client/renderer/index.html`, `renderer/overlay.html`, `renderer/src/main.ts`, `renderer/src/overlay.ts`, `renderer/src/ui.css`

**Interfaces:**
- Consumes: Task 7~9；`window.scj` 预加载 API（`contextIsolation: true`、无 `nodeIntegration`）
- Produces:
  - IPC 统一格式 `{ id: number; ok: boolean; data?: unknown; error?: string }`，渲染进程只通过 `window.scj.invoke(channel, payload)` 调主进程
  - 遮罩窗口：`BrowserWindow({ fullscreen: true, alwaysOnTop: true, frame: false, focusable: true, skipTaskbar: true })`，命中 `chat/remote/devtool/browser` 且考试进行中时显示；关闭条件：命中消失 **或** 监考下发 `command=resume`
  - 心跳循环：每 25 秒；连续 2 次失败转为「网络异常」横幅并继续重试；`report` 在命中后 500ms 内发出
  - 结束：`end('submit'|'close')` 后清除 `clientToken`、停止心跳、隐藏遮罩

- [ ] **Step 1: 主进程状态机骨架（可测部分先测）**

`main/heartbeat.ts` 暴露 `class HeartbeatLoop { constructor(deps); start(clientToken); stop(); status(): 'idle'|'running'|'degraded' }`，用假 timer 测试：25s 间隔、失败 2 次进入 degraded、成功后回到 running、`stop()` 清定时器。

```ts
// main/heartbeat.test.ts 关键断言
it('degrades after two consecutive failures and recovers', async () => {
  let fail = true;
  const loop = new HeartbeatLoop({ intervalMs: 25_000, tick: async () => { if (fail) throw new Error('x'); }, onStatus: () => {} });
  loop.start('c'.repeat(48));
  await loop.runOnce(); await loop.runOnce();
  expect(loop.status()).toBe('degraded');
  fail = false; await loop.runOnce();
  expect(loop.status()).toBe('running');
  loop.stop();
});
```

Run: `npm test -- main/heartbeat.test.ts` → FAIL → 实现 → PASS。

- [ ] **Step 2: 渲染进程页面（原生 TS + Vite）**

`renderer/index.html` 单页五步：`login → selfcheck → consent → entry → exam`，每步一个 `<section data-step>`，用 `hidden` 切换。二维码用 `qrcode-generator`：

```ts
import qrcode from 'qrcode-generator';

export function renderQr(el: HTMLElement, payload: string) {
  const qr = qrcode(0, 'M');
  qr.addData(payload);
  qr.make();
  el.innerHTML = qr.createSvgTag({ cellSize: 6, margin: 2 });
}
```

`payload` 用 `scj-exam://entry?token=<qrToken>`（与 P2 小程序 `scanCode` 约定一致，写入 README）。按钮文案：`同意并继续`、`打开扫码授权`、`使用密码入场`、`刷新二维码`；错误区固定 `role="alert"`。

`renderer/overlay.html`：整屏半透明深色遮罩 + 「请关闭以下程序后继续：<进程名>」+ 倒计时；不含任何答题内容。

- [ ] **Step 3: 主进程装配**

`main/index.ts` 顺序：
1. `app.whenReady()` → 建主窗口（1280×800，禁止 DevTools 快捷键）、托盘「监考中」。
2. IPC：`selfcheck`（`collectSnapshot` + `api.rules()` 的 `serverTime`）、`consent`（写 `state.consentVersion`）、`login`、`entry:start`、`entry:refresh`、`entry:poll`、`entry:password`、`end`。
3. 入场成功后：启动 `HeartbeatLoop`（每 tick：`collectSnapshot` → `matchRules(rules, procs, {selfNames:['exam-client.exe','electron.exe'], selfPids: ownPids()})` → `buildHeartbeat`），命中立即 `api.report(sanitizeEvent(...))` 并 `showOverlay(matches)`。
4. 遮罩显示期间仍心跳；`end` 或窗口关闭时调用 `end('close')`（尽力而为，失败忽略）。
5. 崩溃恢复：启动时若 `state.clientToken` 存在，先 `heartbeat` 探测，成功直接回考试态。

`ownPids()`：`process.pid` + `app.getAppMetrics().map(p => p.pid)` + 这些 PID 的子进程（探针返回 `parentPid`，`matchRules` 已处理）。

- [ ] **Step 4: 构建与手动/自动 UI 验证**

Run: `npm run build`（tsc + vite）→ 产出 `dist/` 无错误
Run: `npm run mock`（终端 A）
Run: `SCJ_BASE_URL=<mock 地址> npx electron . --remote-debugging-port=9333`（终端 B）

用 headless Edge 的 CDP 思路（仿 `.local/ui_e2e.mjs` 的 `CDP` 类）连 `9333`，执行 `.local/exam_client_e2e.mjs`：
1. 登录页可见 → 输入 mock 账号 → 自检页五项有结果；
2. 未勾选同意时「继续」禁用；
3. 勾选后进入入场页，二维码 SVG 非空；45s 后（mock 时钟可用 `--force-clock`？若不便，直接断言 `QrRotation` 单测覆盖，这里只断言刷新按钮存在）；
4. 点击「使用密码入场」→ 输入 `ABCD2345` → 进入考试态，托盘提示存在；
5. mock 上报一条 `chat.wechat` → 遮罩出现且含 `WeChat.exe`；
6. 点击「结束考试」→ mock 收到 `/end`，遮罩隐藏。

Expected: 6 组断言全绿，截图落在 `.local/shots/exam-client-*.png`。

- [ ] **Step 5: 提交**

```bash
git add apps/exam-client
git commit -m "feat(exam-client): electron shell, qr/password entry, overlay and tray"
```

---

### Task 11: 真后端联调（复用已通过冒烟的场次）

**Files:**
- Create: `.local/exam_client_live.mjs`（不入库，`.local/` 已在 `.gitignore`）
- Modify: `apps/exam-client/README.md`（联调步骤）

**Interfaces:**
- Consumes: `.local/tokens.json` 的学生令牌、`.local/client_entry_smoke.py` 生成的场次
- Produces: 一次真实链路记录（不写入任何学生 PII）

- [ ] **Step 1: 复用场次，不新建**

```bash
# 后端与评测 Worker 由并行会话维护，本任务不启动第二个后端实例
python .local/client_entry_smoke.py        # SESSION_ID=<既有场次>，仅重建客户端会话
```

- [ ] **Step 2: 启动客户端连接真后端**

Run: `SCJ_BASE_URL=http://127.0.0.1:18080 npx electron . --remote-debugging-port=9333`
只验证：登录 → 自检 → 同意 → `entry/start` 返回座位与准考证 → 密码通道（用教师端新生成的一次性密码）→ 心跳 3 次 → 结束。
**不修改**后台场次、不触发 `client_required` 变更，避免干扰并行会话。

- [ ] **Step 3: 抓包核隐私**

用 Electron `--remote-debugging-port` 的 Network 域或主进程 `fetch` 包装记录：`report` 请求体字段 ⊆ 白名单；日志文件不含令牌；`.local/state.json` 不含明文以外的多余字段。

- [ ] **Step 4: 回归**

Run: `python .local/chain_e2e.py`（期望 173/173 或并行会话新增后的更高值，**不得下降**）
Run: `node .local/ui_e2e.mjs`（期望 34/34）

- [ ] **Step 5: 提交**

```bash
git add apps/exam-client/README.md
git commit -m "docs(exam-client): live backend verification steps"
```

---

### Task 12: 打包与交付说明

**Files:**
- Modify: `apps/exam-client/package.json`（加 `"package": "npm run build && npx @electron/packager . scj-exam-client --platform=win32 --arch=x64 --out=release --overwrite"`）
- Modify: `apps/exam-client/README.md`

**Interfaces:**
- Consumes: Task 10/11
- Produces: `release/scj-exam-client-win32-x64/scj-exam-client.exe` 可双击运行（未签名，试点期由人类伙伴决定是否购证书）

- [ ] **Step 1: 打包**

Run: `npm run package`
Expected: `release/scj-exam-client-win32-x64/scj-exam-client.exe` 存在，双击能打开登录页。

- [ ] **Step 2: 在真实学生机路径上验证**

复制整个 `release/scj-exam-client-win32-x64/` 到另一目录 → 打开 → `deviceId` 生成于 `%LOCALAPPDATA%\SCJExamClient\state.json` → 换目录第二次打开 `deviceId` 不变（同一用户）。

- [ ] **Step 3: 写 README（含边界）**

必须写明：本客户端只采集白名单字段；不采集屏幕/摄像头/麦克风；自动提示不改成绩；未签名安装包在试点期需人工放行；强管控依赖组策略/AppLocker（P3）。

- [ ] **Step 4: 提交**

```bash
git add apps/exam-client/package.json apps/exam-client/README.md
git commit -m "chore(exam-client): portable win32 packaging"
```

---

## 自检

**Spec 覆盖**

| Spec 条目 | 任务 |
|---|---|
| §3.1 环境自检 | Task 5/6/9/10 |
| §3.2 扫码通道（start/QR/refresh/poll/authorize） | Task 3/7/9/10（authorize 在 P2 小程序，P1 用教师端接口/冒烟脚本模拟） |
| §3.3 密码通道 | Task 7/9/10 |
| §3.4 心跳、命中遮罩、上报去重 | Task 2/4/10 |
| §3.5 结束与断线恢复 | Task 10（`end` + `clientToken` 恢复） |
| §6 设备绑定 | Task 8 |
| §8 字段白名单 | Task 4/6/11 |
| §9 同意文案 | Task 1/10 |
| §10 错误提示 | Task 3/7 |
| §12 P1 | 全部任务 |

**明确不在本计划**：监考小程序扫码授权（P2）、规则签名验签（P2）、安装包签名与组策略（P3）、Tauri 换壳（待批准安装 Rust/MSVC 后单独立项）。

**类型一致性**：`Rule/ProcLike/RuleMatch` 只在 Task 2 定义、Task 4/6/10 引用；`ClientEvent` 仅在 Task 4 定义并被 Task 10 使用；`ProbeSnapshot` 在 Task 6 定义，Task 9/10 引用；`ApiError` 在 Task 7 定义，Task 9/10 捕获展示。

## 执行前必须确认的两件事

1. **外壳选择**：本计划采用 Electron（本机无 Rust/MSVC）。若人类伙伴坚持 Tauri，先批准安装 Rust + VS Build Tools（系统级变更），再把 `main/` 重写为 Tauri 薄壳，其余任务不变。
2. **后端并行会话**：18080 当前由另一会话的实例持有，Task 11 复用其实例与场次，**不启动第二个后端**，不改场次配置。
