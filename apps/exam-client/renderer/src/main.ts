import qrcode from 'qrcode-generator';
import type { Activity, ConsentInfo, Envelope, EntryTicket, SelfCheckItem, WaitingInfo } from './ipc';

const $ = <T extends HTMLElement>(sel: string): T => {
  const el = document.querySelector<T>(sel);
  if (!el) throw new Error('missing element ' + sel);
  return el;
};

let currentTicket: EntryTicket | null = null;
let currentActivity: Activity | null = null;
let pollTimer: ReturnType<typeof setInterval> | null = null;
let refreshTimer: ReturnType<typeof setTimeout> | null = null;
let waitTimer: ReturnType<typeof setInterval> | null = null;
let qrExpiresAt = 0;
let waitInfo: WaitingInfo | null = null;
let openingWorkspace = false;
let lastOpenAttempt = 0;

function show(step: 'login' | 'selfcheck' | 'consent' | 'pick' | 'entry' | 'waiting' | 'exam'): void {
  document.querySelectorAll<HTMLElement>('section[data-step]').forEach((s) => {
    s.hidden = s.dataset.step !== step;
  });
}

async function invoke<T>(channel: string, payload?: unknown): Promise<Envelope<T>> {
  try {
    return await window.scj.invoke<T>(channel, payload);
  } catch (e) {
    return { ok: false, error: (e as Error).message || '客户端异常，请重启' };
  }
}

function setError(sel: string, message: string): void {
  $(sel).textContent = message;
}

function renderQr(token: string): void {
  const qr = qrcode(0, 'M');
  qr.addData(`scj-exam://entry?token=${token}`);
  qr.make();
  $('.qr').innerHTML = qr.createSvgTag({ cellSize: 6, margin: 2 });
}

function stopEntryLoops(): void {
  if (pollTimer) clearInterval(pollTimer);
  if (refreshTimer) clearTimeout(refreshTimer);
  pollTimer = null;
  refreshTimer = null;
}

function scheduleRefresh(): void {
  const ticket = currentTicket;
  if (!ticket) return;
  const delay = Math.max(1000, qrExpiresAt - Date.now() - 15_000);
  refreshTimer = setTimeout(async () => {
    const r = await invoke<{ qrToken: string; qrExpiresAt: number }>('entry:refresh');
    if (r.ok && r.data) {
      ticket.qrToken = r.data.qrToken;
      qrExpiresAt = r.data.qrExpiresAt;
      renderQr(r.data.qrToken);
      updateQrTimer();
      scheduleRefresh();
    } else {
      setError('#entry-error', r.error || '二维码刷新失败，请点击刷新');
    }
  }, delay);
}

function updateQrTimer(): void {
  const left = Math.max(0, Math.round((qrExpiresAt - Date.now()) / 1000));
  $('#qr-timer').textContent = left > 0 ? `${left} 秒后刷新` : '二维码已过期，请刷新';
}

function startPolling(): void {
  pollTimer = setInterval(async () => {
    if (!currentTicket) return;
    const r = await invoke<{ status: string; clientToken?: string; message?: string }>('entry:poll');
    if (!r.ok) {
      setError('#poll-state', r.error || '网络异常，正在重试…');
      return;
    }
    if (r.data?.status === 'authorized') {
      enterWaiting();
      return;
    }
    if (r.data?.status && r.data.status !== 'pending') {
      stopEntryLoops();
      setError('#entry-error', r.data.message || '入场未完成，请联系监考');
    }
  }, 2000);
}

function formatDateTime(ms: number): string {
  return new Date(ms).toLocaleString('zh-CN', { hour12: false });
}

function formatLeft(ms: number): string {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h} 小时 ${pad(m)} 分 ${pad(s)} 秒` : `${m} 分 ${pad(s)} 秒`;
}

function ticketToWaiting(ticket: EntryTicket): WaitingInfo {
  return {
    activityId: ticket.activityId || currentActivity?.id || null,
    activityTitle: ticket.activityTitle || currentActivity?.title || '',
    sessionStartAt: ticket.sessionStartAt,
    sessionEndAt: ticket.sessionEndAt,
    seatNo: ticket.seatNo,
    ticketNo: ticket.ticketNo,
    // 本机时间可能被改过：倒计时以服务端返回的时间为准
    serverOffsetMs: (ticket.serverTime || Date.now()) - Date.now()
  };
}

async function enterWaiting(): Promise<void> {
  stopEntryLoops();
  const info = currentTicket ? ticketToWaiting(currentTicket) : ((await invoke<WaitingInfo>('entry:info')).data ?? null);
  if (!info || !info.activityId) {
    // 没有场次窗口的旧会话：退回到只看监考状态
    showExamView(info);
    return;
  }
  waitInfo = info;
  $('#wait-title').textContent = info.activityTitle || '等待开考';
  $('#wait-start').textContent = info.sessionStartAt ? formatDateTime(info.sessionStartAt) : '以监考通知为准';
  $('#wait-end').textContent = info.sessionEndAt ? formatDateTime(info.sessionEndAt) : '—';
  $('#wait-seat').textContent = info.seatNo || '—';
  $('#wait-ticket').textContent = info.ticketNo || '—';
  setError('#wait-error', '');
  show('waiting');
  startWaitLoop();
}

function startWaitLoop(): void {
  if (waitTimer) clearInterval(waitTimer);
  const tick = () => {
    if (!waitInfo) return;
    const btn = $('#open-workspace') as HTMLButtonElement;
    const now = Date.now() + waitInfo.serverOffsetMs;
    const start = waitInfo.sessionStartAt;
    if (start == null) {
      $('#wait-countdown').textContent = '等待监考开考';
      $('#wait-note').textContent = '开考时间以监考通知为准，到点后可手动进入答题。';
      btn.removeAttribute('disabled');
      return;
    }
    const left = start - now;
    if (left > 0) {
      $('#wait-countdown').textContent = `距开考 ${formatLeft(left)}`;
      $('#wait-note').textContent = '等待开考…到点后自动进入答题界面。';
      btn.setAttribute('disabled', 'true');
      return;
    }
    $('#wait-countdown').textContent = '已到开考时间';
    $('#wait-note').textContent = openingWorkspace ? '正在打开答题界面…' : '即将自动进入答题界面…';
    btn.removeAttribute('disabled');
    void openWorkspace();
  };
  tick();
  waitTimer = setInterval(tick, 1000);
}

async function openWorkspace(manual = false): Promise<void> {
  if (openingWorkspace) return;
  if (!manual && Date.now() - lastOpenAttempt < 5000) return;
  lastOpenAttempt = Date.now();
  openingWorkspace = true;
  const r = await invoke('workspace:open');
  openingWorkspace = false;
  if (!r.ok) {
    setError('#wait-error', r.error || '无法打开答题界面，请稍后重试');
    setError('#exam-error', r.error || '无法打开答题界面，请稍后重试');
    return;
  }
  setError('#wait-error', '');
  setError('#exam-error', '');
  if (waitTimer) clearInterval(waitTimer);
  waitTimer = null;
  showExamView(waitInfo);
}

function showExamView(info: WaitingInfo | null): void {
  $('#exam-seat').textContent = info?.seatNo || currentTicket?.seatNo || '—';
  $('#exam-ticket').textContent = info?.ticketNo || currentTicket?.ticketNo || '—';
  $('#heartbeat-status').dataset.state = 'running';
  $('#heartbeat-status').textContent = '监考中';
  show('exam');
}

async function openActivity(activityId: number): Promise<void> {
  setError('#pick-error', '');
  const r = await invoke<EntryTicket>('activity:open', { activityId });
  if (!r.ok || !r.data) {
    setError('#pick-error', r.error || '无法进入该考试');
    return;
  }
  currentTicket = r.data;
  qrExpiresAt = r.data.qrExpiresAt;
  $('#entry-seat').textContent = `座位 ${r.data.seatNo || '—'} · 准考证 ${r.data.ticketNo || '—'}`;
  renderQr(r.data.qrToken);
  updateQrTimer();
  scheduleRefresh();
  startPolling();
  show('entry');
}

async function loadActivities(): Promise<void> {
  const list = $('#activity-list');
  list.innerHTML = '<li>正在加载考试…</li>';
  const r = await invoke<Activity[]>('activity:list');
  if (!r.ok || !r.data) {
    list.innerHTML = '';
    setError('#pick-error', r.error || '加载考试失败');
    return;
  }
  if (r.data.length === 0) {
    list.innerHTML = '<li>暂无已发布的考试，请联系教师完成排考并发布。</li>';
    return;
  }
  list.innerHTML = '';
  for (const a of r.data) {
    const li = document.createElement('li');
    const meta = document.createElement('div');
    meta.innerHTML = `<strong>${a.title}</strong><div class="meta">${a.startAt || ''} ${a.endAt ? '~ ' + a.endAt : ''}</div>`;
    const btn = document.createElement('button');
    btn.className = 'primary';
    btn.textContent = '进入';
    btn.addEventListener('click', () => {
      currentActivity = a;
      void openActivity(a.id);
    });
    li.append(meta, btn);
    list.append(li);
  }
}

async function runSelfCheck(): Promise<void> {
  $('#to-consent').setAttribute('disabled', 'true');
  $('#check-list').innerHTML = '<li>正在检测…</li>';
  setError('#check-error', '');
  const r = await invoke<{ ok: boolean; items: SelfCheckItem[]; rulesVersion: string }>('env:selfcheck');
  if (!r.ok || !r.data) {
    $('#check-list').innerHTML = '';
    setError('#check-error', r.error || '自检失败');
    return;
  }
  $('#check-list').innerHTML = '';
  for (const item of r.data.items) {
    const li = document.createElement('li');
    li.innerHTML = `<span>${item.label}</span><span class="${item.ok ? 'ok' : 'bad'}">${item.ok ? '正常' : '注意'} · ${item.detail}</span>`;
    $('#check-list').append(li);
  }
  if (r.data.ok) {
    $('#to-consent').removeAttribute('disabled');
  } else {
    setError('#check-error', '自检未通过：请校准系统时间或重启客户端后重试。');
  }
}

async function loadConsent(): Promise<void> {
  const r = await invoke<ConsentInfo>('consent:info');
  if (!r.ok || !r.data) return;
  $('#consent-title').textContent = r.data.title;
  $('#consent-body').innerHTML = '';
  for (const p of r.data.paragraphs) {
    const el = document.createElement('p');
    el.textContent = p;
    $('#consent-body').append(el);
  }
}

function bind(): void {
  $('#do-login').addEventListener('click', async () => {
    setError('#login-error', '');
    const username = ($('#username') as HTMLInputElement).value.trim();
    const password = ($('#password') as HTMLInputElement).value;
    if (!username || !password) {
      setError('#login-error', '请输入账号与密码');
      return;
    }
    const btn = $('#do-login') as HTMLButtonElement;
    btn.disabled = true;
    const r = await invoke('auth:login', { username, password });
    btn.disabled = false;
    if (!r.ok) {
      setError('#login-error', r.error || '登录失败');
      return;
    }
    show('selfcheck');
    void runSelfCheck();
  });

  $('#recheck').addEventListener('click', () => void runSelfCheck());

  $('#to-consent').addEventListener('click', async () => {
    await loadConsent();
    show('consent');
  });

  $('#consent-check').addEventListener('change', (e) => {
    const on = (e.target as HTMLInputElement).checked;
    if (on) $('#consent-continue').removeAttribute('disabled');
    else $('#consent-continue').setAttribute('disabled', 'true');
  });

  $('#consent-back').addEventListener('click', () => show('selfcheck'));

  $('#consent-continue').addEventListener('click', async () => {
    const r = await invoke('consent:accept');
    if (!r.ok) {
      setError('#check-error', r.error || '保存同意记录失败');
      return;
    }
    show('pick');
    void loadActivities();
  });

  $('#open-by-id').addEventListener('click', () => {
    const id = Number(($('#activity-id') as HTMLInputElement).value);
    if (!Number.isFinite(id) || id <= 0) {
      setError('#pick-error', '请输入有效的考试编号');
      return;
    }
    void openActivity(id);
  });

  $('#refresh-qr').addEventListener('click', async () => {
    const r = await invoke<{ qrToken: string; qrExpiresAt: number }>('entry:refresh');
    if (!r.ok || !r.data) {
      setError('#entry-error', r.error || '刷新失败');
      return;
    }
    qrExpiresAt = r.data.qrExpiresAt;
    renderQr(r.data.qrToken);
    updateQrTimer();
    if (refreshTimer) clearTimeout(refreshTimer);
    scheduleRefresh();
  });

  const switchTo = (passwordMode: boolean) => {
    $('#mode-qr').hidden = passwordMode;
    $('#mode-password').hidden = !passwordMode;
  };
  $('#switch-mode').addEventListener('click', () => switchTo(true));
  $('#switch-mode-2').addEventListener('click', () => switchTo(false));

  $('#submit-password').addEventListener('click', async () => {
    setError('#password-error', '');
    const code = ($('#entry-code') as HTMLInputElement).value.trim();
    if (!code) {
      setError('#password-error', '请输入考试密码');
      return;
    }
    const btn = $('#submit-password') as HTMLButtonElement;
    btn.disabled = true;
    const r = await invoke('entry:password', { password: code });
    btn.disabled = false;
    if (!r.ok) {
      setError('#password-error', r.error || '密码验证失败');
      return;
    }
    enterWaiting();
  });

  const leaveExam = async () => {
    await invoke('exam:end', { reason: 'submit' });
    if (waitTimer) clearInterval(waitTimer);
    waitTimer = null;
    waitInfo = null;
    currentTicket = null;
    $('#heartbeat-status').dataset.state = 'idle';
    $('#heartbeat-status').textContent = '未进入考试';
    show('login');
  };

  $('#end-exam').addEventListener('click', () => void leaveExam());
  $('#end-exam-2').addEventListener('click', () => void leaveExam());

  $('#open-workspace').addEventListener('click', () => void openWorkspace(true));
  $('#reopen-workspace').addEventListener('click', () => void openWorkspace(true));

  window.scj.onWorkspaceClosed(() => {
    // 答题窗口被关闭（可能已交卷）：回到监考视图，可随时重新打开
    showExamView(waitInfo);
  });
}

async function boot(): Promise<void> {
  bind();
  const r = await invoke<{ loggedIn: boolean; consentVersion: string | null; inExam: boolean }>('state:get');
  if (r.ok && r.data?.inExam) {
    // 崩溃/重启后回到同一场考试的等待室或答题视图
    void enterWaiting();
    return;
  }
  if (r.ok && r.data?.loggedIn) {
    show('selfcheck');
    void runSelfCheck();
    return;
  }
  show('login');
}

void boot();
