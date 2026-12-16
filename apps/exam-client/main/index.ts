import { app, ipcMain, Menu, nativeImage, Tray, type BrowserWindow } from 'electron';
import { randomBytes } from 'node:crypto';
import { join } from 'node:path';
import { createApi, type Api } from './api.js';
import { BASE_URL, CLIENT_VERSION, WEB_BASE_URL } from './config.js';
import { CONSENT_TEXT, CONSENT_TITLE, CONSENT_VERSION } from '../core/consent.js';
import { buildHeartbeat, sanitizeEvent, type ClientEvent, type ClientEventType } from '../core/events.js';
import { QrRotation } from '../core/qr.js';
import { matchRules, type Rule, type RuleCategory } from '../core/rules.js';
import { collectSnapshot, type ProbeSnapshot } from '../probes/index.js';
import { EntryEngine, evaluateSelfCheck } from './engine.js';
import { HeartbeatLoop } from './heartbeat.js';
import { ensureDeviceId, loadState, redact, saveState, type ClientState } from './store.js';
import { createMainWindow, createOverlayWindow, createWorkspaceWindow } from './windows.js';

const TRAY_ICON =
  'iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAYAAAAf8/9hAAAAHElEQVR4nGNgGDRAP//Gf1LwqAGjBgxXAwYMAAAPmmHg2dLQpwAAAABJRU5ErkJggg==';

const api: Api = createApi(BASE_URL);
const engine = new EntryEngine(api, CLIENT_VERSION);

type Runtime = {
  mainWin: BrowserWindow | null;
  workspaceWin: BrowserWindow | null;
  overlay: BrowserWindow | null;
  tray: Tray | null;
  state: ClientState;
  stateFile: string;
  rules: Rule[];
  seq: number;
  qr: QrRotation | null;
  snapshot: ProbeSnapshot | null;
  heartbeat: HeartbeatLoop;
  overlayHideTimer: ReturnType<typeof setTimeout> | null;
  lastReported: Map<string, number>;
  busy: boolean;
};

const rt: Runtime = {
  mainWin: null,
  workspaceWin: null,
  overlay: null,
  tray: null,
  state: {
    deviceId: '',
    consentVersion: null,
    accessToken: null,
    clientToken: null,
    entryTicket: null,
    activityId: null,
    activityTitle: null,
    sessionStartAt: null,
    sessionEndAt: null,
    seatNo: null,
    ticketNo: null,
    serverTime: null,
    serverTimeAt: null
  },
  stateFile: '',
  rules: [],
  seq: 0,
  qr: null,
  snapshot: null,
  heartbeat: new HeartbeatLoop({ tick: () => heartbeatOnce() }),
  overlayHideTimer: null,
  lastReported: new Map(),
  busy: false
};

function persist(): void {
  try {
    saveState(rt.stateFile, rt.state);
  } catch (e) {
    console.error('[exam-client] state save failed:', redact(rt.state), String(e));
  }
}

function ownPids(): number[] {
  const pids = [process.pid];
  for (const m of app.getAppMetrics()) pids.push(m.pid);
  return pids;
}

function categoryToType(c: RuleCategory): ClientEventType {
  if (c === 'remote') return 'client_remote';
  if (c === 'vm') return 'client_vm';
  return 'client_app';
}

async function heartbeatOnce(): Promise<void> {
  if (!rt.state.clientToken) return;
  const snap = rt.snapshot ?? (await collectSnapshot());
  rt.snapshot = snap;
  const matches = matchRules(rt.rules, snap.procs, {
    selfNames: ['electron.exe', 'scj-exam-client.exe', 'scj-exam-client'],
    selfPids: ownPids()
  });
  const serverTime = Date.now();
  const res = (await api.heartbeat(
    buildHeartbeat({
      seq: ++rt.seq,
      fullscreen: snap.fullscreen,
      monitorCount: snap.monitorCount,
      foregroundCategory: snap.foregroundCategory,
      clockSkewMs: 0,
      matches
    }),
    rt.state.clientToken,
    rt.state.accessToken ?? undefined
  )) as { serverTime?: number; command?: string };
  if (res.command === 'resume') hideOverlay();

  const now = Date.now();
  const fresh: ClientEvent[] = [];
  for (const m of matches) {
    const last = rt.lastReported.get(m.ruleId) ?? 0;
    if (now - last < 30_000) continue;
    rt.lastReported.set(m.ruleId, now);
    const e = sanitizeEvent({
      type: categoryToType(m.category),
      ruleId: m.ruleId,
      processName: m.processName,
      category: m.category,
      occurredAt: now,
      count: 1
    });
    if (e) fresh.push(e);
  }
  if (fresh.length) {
    await api.report(fresh, rt.state.clientToken, rt.state.accessToken ?? undefined);
  }
  if (matches.length) showOverlay(matches.map((m) => m.processName));
  else scheduleOverlayHide();
}

function showOverlay(processNames: string[]): void {
  if (!rt.overlay) rt.overlay = createOverlayWindow();
  if (rt.overlayHideTimer) {
    clearTimeout(rt.overlayHideTimer);
    rt.overlayHideTimer = null;
  }
  rt.overlay.webContents.send('overlay:update', { processNames });
  if (!rt.overlay.isVisible()) rt.overlay.show();
}

function scheduleOverlayHide(): void {
  if (!rt.overlay || !rt.overlay.isVisible() || rt.overlayHideTimer) return;
  rt.overlayHideTimer = setTimeout(() => {
    rt.overlayHideTimer = null;
    rt.overlay?.hide();
  }, 3000);
}

function hideOverlay(): void {
  if (rt.overlayHideTimer) {
    clearTimeout(rt.overlayHideTimer);
    rt.overlayHideTimer = null;
  }
  rt.overlay?.hide();
}

function setupTray(): void {
  try {
    const icon = nativeImage.createFromDataURL(`data:image/png;base64,${TRAY_ICON}`);
    rt.tray = new Tray(icon.resize({ width: 16, height: 16 }));
    rt.tray.setToolTip('智程云评 · 监考中');
    rt.tray.setContextMenu(
      Menu.buildFromTemplate([
        { label: '显示窗口', click: () => rt.mainWin?.show() },
        {
          label: '显示答题窗口',
          click: () => {
            if (rt.workspaceWin && !rt.workspaceWin.isDestroyed()) {
              rt.workspaceWin.show();
              rt.workspaceWin.focus();
            }
          }
        },
        { type: 'separator' },
        { label: '退出（会记为离场）', click: () => void endSession('close').finally(() => app.quit()) }
      ])
    );
  } catch (e) {
    console.error('[exam-client] tray unavailable:', String(e));
  }
}

async function endSession(reason: 'submit' | 'close' | 'crash'): Promise<void> {
  rt.heartbeat.stop();
  if (rt.workspaceWin && !rt.workspaceWin.isDestroyed()) {
    rt.workspaceWin.close();
  }
  rt.workspaceWin = null;
  if (rt.state.clientToken) {
    try {
      await api.end(reason, rt.state.clientToken, rt.state.accessToken ?? undefined);
    } catch {
      /* 结束上报失败不阻断本地清理 */
    }
  }
  rt.state.clientToken = null;
  rt.state.entryTicket = null;
  rt.state.activityId = null;
  rt.state.activityTitle = null;
  rt.state.sessionStartAt = null;
  rt.state.sessionEndAt = null;
  rt.state.seatNo = null;
  rt.state.ticketNo = null;
  rt.qr = null;
  rt.seq = 0;
  rt.lastReported.clear();
  persist();
  hideOverlay();
  rt.tray?.setToolTip('智程云评 · 考试客户端');
}

/** 服务端时间（按最近一次响应的偏移推算）：等待室倒计时不能用可能被改过的本机时间。 */
function serverNow(): number {
  if (rt.state.serverTime != null && rt.state.serverTimeAt != null) {
    return Date.now() + (rt.state.serverTime - rt.state.serverTimeAt);
  }
  return Date.now();
}

function rememberEntry(
  activityId: number,
  info: {
    activityTitle: string;
    sessionStartAt: number | null;
    sessionEndAt: number | null;
    seatNo: string;
    ticketNo: string;
    serverTime: number;
  }
): void {
  rt.state.activityId = activityId;
  rt.state.activityTitle = info.activityTitle;
  rt.state.sessionStartAt = info.sessionStartAt;
  rt.state.sessionEndAt = info.sessionEndAt;
  rt.state.seatNo = info.seatNo;
  rt.state.ticketNo = info.ticketNo;
  rt.state.serverTime = info.serverTime;
  rt.state.serverTimeAt = Date.now();
}

function waitingInfo(): Record<string, unknown> {
  return {
    activityId: rt.state.activityId,
    activityTitle: rt.state.activityTitle ?? '',
    sessionStartAt: rt.state.sessionStartAt,
    sessionEndAt: rt.state.sessionEndAt,
    seatNo: rt.state.seatNo ?? '',
    ticketNo: rt.state.ticketNo ?? '',
    serverOffsetMs:
      rt.state.serverTime != null && rt.state.serverTimeAt != null
        ? rt.state.serverTime - rt.state.serverTimeAt
        : 0
  };
}

function openWorkspace(): { ok: boolean; error?: string } {
  if (rt.workspaceWin && !rt.workspaceWin.isDestroyed()) {
    rt.workspaceWin.show();
    rt.workspaceWin.focus();
    return { ok: true };
  }
  if (!rt.state.accessToken) return { ok: false, error: '登录已失效，请重新登录' };
  if (!rt.state.clientToken) return { ok: false, error: '请先完成入场授权' };
  if (!rt.state.activityId) return { ok: false, error: '缺少考试信息，请重新入场' };
  if (rt.state.sessionStartAt != null && serverNow() < rt.state.sessionStartAt) {
    return { ok: false, error: '考试尚未开始' };
  }
  const url = `${WEB_BASE_URL}/scj/my-activity?activityId=${rt.state.activityId}&auto=1`;
  const win = createWorkspaceWindow();
  rt.workspaceWin = win;
  win.on('closed', () => {
    rt.workspaceWin = null;
    rt.mainWin?.webContents.send('workspace:closed');
  });
  win.webContents.on('did-fail-load', (_event, code, desc) => {
    if (code === -3) return; // ERR_ABORTED：正常导航取消
    const html = `<meta charset="utf-8"><body style="font:15px/1.7 'Microsoft YaHei',sans-serif;background:#0f1b2d;color:#e8eef7;display:grid;place-items:center;height:100vh;margin:0"><div style="max-width:560px;padding:28px 32px;border:1px solid #27405f;border-radius:14px"><h3 style="margin:0 0 10px">无法打开答题界面</h3><p style="color:#9fb2c9">${desc}</p><p style="color:#9fb2c9">请检查网络或联系监考教师，然后点击主窗口的“重新打开答题界面”。</p></div></body>`;
    win.show();
    void win.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(html));
  });
  void win.loadURL(url);
  return { ok: true };
}

function registerIpc(): void {
  ipcMain.handle('state:get', () => ({
    loggedIn: Boolean(rt.state.accessToken),
    consentVersion: rt.state.consentVersion,
    inExam: Boolean(rt.state.clientToken)
  }));

  ipcMain.handle('consent:info', () => ({
    ok: true,
    data: { version: CONSENT_VERSION, title: CONSENT_TITLE, paragraphs: CONSENT_TEXT }
  }));

  ipcMain.handle('activity:list', async () => {
    if (!rt.state.accessToken) return { ok: false, error: '请先登录' };
    try {
      const rows = await api.myActivities(rt.state.accessToken);
      return {
        ok: true,
        data: rows
          .filter((a) => a.kind === 'exam')
          .map((a) => ({ id: a.id, title: a.title, startAt: a.startAt ?? '', endAt: a.endAt ?? '', status: a.status ?? '' }))
      };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('auth:login', async (_e, p: { username: string; password: string }) => {
    try {
      const token = await api.login(p);
      rt.state.accessToken = token;
      persist();
      return { ok: true, data: { loggedIn: true } };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('env:selfcheck', async () => {
    try {
      const rulesRes = await api.rules(undefined, rt.state.accessToken ?? undefined);
      const snap = await collectSnapshot();
      rt.snapshot = snap;
      rt.rules = Array.isArray(rulesRes.data.rules) ? (rulesRes.data.rules as Rule[]) : [];
      const check = evaluateSelfCheck(snap, rulesRes.serverTime, Date.now());
      return {
        ok: true,
        data: {
          ...check,
          rulesVersion: String(rulesRes.data.version ?? ''),
          osVersion: snap.osVersion,
          monitorCount: snap.monitorCount
        }
      };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('consent:accept', () => {
    rt.state.consentVersion = CONSENT_VERSION;
    persist();
    return { ok: true, data: { consentVersion: CONSENT_VERSION } };
  });

  ipcMain.handle('activity:open', async (_e, p: { activityId: number }) => {
    if (rt.busy) return { ok: false, error: '正在处理，请稍候' };
    if (!rt.state.accessToken) return { ok: false, error: '请先登录' };
    if (!rt.snapshot) return { ok: false, error: '请先完成环境自检' };
    rt.busy = true;
    try {
      const ticket = await engine.start(p.activityId, rt.snapshot, rt.state.consentVersion, {
        deviceId: rt.state.deviceId,
        accessToken: rt.state.accessToken
      });
      rt.state.entryTicket = ticket.entryTicket;
      rt.qr = new QrRotation(ticket.qrExpiresAt);
      rememberEntry(p.activityId, ticket);
      persist();
      return { ok: true, data: ticket };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    } finally {
      rt.busy = false;
    }
  });

  ipcMain.handle('entry:refresh', async () => {
    if (!rt.state.entryTicket || !rt.state.accessToken) return { ok: false, error: '入场已结束' };
    try {
      const d = await api.refreshQr(rt.state.entryTicket, rt.state.accessToken);
      rt.qr = new QrRotation(Number(d.qrExpiresAt));
      return { ok: true, data: d };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('entry:poll', async () => {
    if (!rt.state.entryTicket || !rt.state.accessToken) return { ok: false, error: '入场已结束' };
    try {
      const r = await engine.poll(rt.state.entryTicket, rt.state.accessToken);
      if (r.sessionStartAt != null || r.sessionEndAt != null) {
        rt.state.sessionStartAt = r.sessionStartAt;
        rt.state.sessionEndAt = r.sessionEndAt;
        rt.state.serverTime = r.serverTime;
        rt.state.serverTimeAt = Date.now();
        persist();
      }
      if (r.status === 'authorized' && r.clientToken) await authorized(r.clientToken);
      return { ok: true, data: r };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('entry:info', () => ({ ok: true, data: waitingInfo() }));

  ipcMain.handle('workspace:open', () => openWorkspace());

  // 同步 IPC：答题窗口的 preload 在页面脚本之前取令牌，令牌不经过 URL
  ipcMain.on('workspace:token', (event) => {
    const isWorkspace =
      rt.workspaceWin != null && !rt.workspaceWin.isDestroyed() && event.sender.id === rt.workspaceWin.webContents.id;
    event.returnValue = isWorkspace ? rt.state.accessToken ?? '' : '';
  });

  ipcMain.handle('entry:password', async (_e, p: { password: string }) => {
    if (!rt.state.entryTicket || !rt.state.accessToken) return { ok: false, error: '入场已结束' };
    try {
      const r = await engine.submitPassword(rt.state.entryTicket, p.password, rt.state.accessToken);
      await authorized(r.clientToken);
      return { ok: true, data: r };
    } catch (e) {
      return { ok: false, error: (e as Error).message };
    }
  });

  ipcMain.handle('exam:end', async (_e, p: { reason: 'submit' | 'close' }) => {
    await endSession(p.reason ?? 'close');
    return { ok: true, data: { ended: true } };
  });
}

async function authorized(clientToken: string): Promise<void> {
  rt.state.clientToken = clientToken;
  persist();
  rt.seq = 0;
  rt.lastReported.clear();
  if (!rt.snapshot) rt.snapshot = await collectSnapshot();
  rt.heartbeat.start();
}

async function bootstrap(): Promise<void> {
  const base = process.env.LOCALAPPDATA || app.getPath('userData');
  rt.stateFile = join(base, 'SCJExamClient', 'state.json');
  rt.state = loadState(rt.stateFile);
  rt.state.deviceId = ensureDeviceId(rt.state.deviceId || null, randomBytes);
  persist();

  registerIpc();
  rt.mainWin = createMainWindow();
  setupTray();

  // 崩溃/关闭后恢复：凭同一设备与 clientToken 直接回到考试态
  if (rt.state.clientToken) {
    try {
      await api.heartbeat(
        buildHeartbeat({
          seq: 0,
          fullscreen: false,
          monitorCount: 1,
          foregroundCategory: 'exam',
          clockSkewMs: 0,
          matches: []
        }),
        rt.state.clientToken,
        rt.state.accessToken ?? undefined
      );
      rt.heartbeat.start();
    } catch {
      rt.state.clientToken = null;
      persist();
    }
  }
}

app.whenReady().then(bootstrap);

app.on('window-all-closed', () => {
  void endSession('close').finally(() => app.quit());
});

app.on('before-quit', () => {
  rt.heartbeat.stop();
});
