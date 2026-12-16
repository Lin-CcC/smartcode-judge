// 考试客户端 UI E2E：登录 → 自检 → 同意 → 选考试 → 密码入场 → 等待室倒计时
// → 到点自动打开内嵌答题台 → 注入令牌 → 运行样例（不计分）→ 主窗口进入监考视图。
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';

const ROOT = process.cwd();
const CLIENT_DIR = path.join(ROOT, 'apps/exam-client');
const PORT = 9334;
const fixture = JSON.parse(fs.readFileSync(path.join(ROOT, '.local/client_ui_fixture.json'), 'utf8'));
const tokens = JSON.parse(fs.readFileSync(path.join(ROOT, '.local/tokens.json'), 'utf8'));
const results = [];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function log(name, ok, detail) {
  results.push({ step: name, ok: Boolean(ok), detail });
  console.log((ok ? '[PASS] ' : '[FAIL] ') + name + ' :: ' + String(detail).slice(0, 400));
  if (!ok) throw new Error('step failed: ' + name);
}

async function targets() {
  try {
    const r = await fetch(`http://127.0.0.1:${PORT}/json/list`);
    return await r.json();
  } catch {
    return [];
  }
}

async function waitTarget(pred, timeoutMs, label) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const t = (await targets()).find(pred);
    if (t) return t;
    await sleep(500);
  }
  throw new Error('target not found: ' + label);
}

function cdp(wsUrl) {
  const ws = new WebSocket(wsUrl);
  const pending = new Map();
  let seq = 0;
  const ready = new Promise((res, rej) => {
    ws.addEventListener('open', () => res());
    ws.addEventListener('error', () => rej(new Error('ws error ' + wsUrl)));
  });
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data);
    if (msg.id && pending.has(msg.id)) {
      pending.get(msg.id)(msg);
      pending.delete(msg.id);
    }
  });
  async function send(method, params = {}) {
    await ready;
    const id = ++seq;
    return new Promise((res, rej) => {
      pending.set(id, (m) => (m.error ? rej(new Error(JSON.stringify(m.error))) : res(m.result)));
      ws.send(JSON.stringify({ id, method, params }));
    });
  }
  async function evalIn(expression) {
    const r = await send('Runtime.evaluate', {
      expression,
      returnByValue: true,
      awaitPromise: true,
      userGesture: true
    });
    if (r.exceptionDetails) {
      throw new Error('eval exception: ' + JSON.stringify(r.exceptionDetails).slice(0, 300));
    }
    return r.result.value;
  }
  async function waitExpr(expression, timeoutMs, label) {
    const deadline = Date.now() + timeoutMs;
    let last;
    while (Date.now() < deadline) {
      try {
        last = await evalIn(expression);
        if (last) return last;
      } catch (e) {
        last = String(e).slice(0, 200);
      }
      await sleep(500);
    }
    throw new Error('wait timeout: ' + label + ' last=' + JSON.stringify(last));
  }
  return { evalIn, waitExpr, close: () => ws.close() };
}

const clientStateDir = path.join(ROOT, '.local/client-state');
fs.rmSync(clientStateDir, { recursive: true, force: true });
fs.mkdirSync(clientStateDir, { recursive: true });

const child = spawn(
  path.join(CLIENT_DIR, 'node_modules/electron/dist/electron.exe'),
  ['.', `--remote-debugging-port=${PORT}`],
  {
    cwd: CLIENT_DIR,
    env: {
      ...process.env,
      SCJ_BASE_URL: 'http://127.0.0.1:18080',
      SCJ_WEB_URL: 'http://127.0.0.1:5180',
      LOCALAPPDATA: clientStateDir
    },
    stdio: ['ignore', 'pipe', 'pipe']
  }
);
const clientLog = [];
child.stdout.on('data', (d) => clientLog.push(String(d)));
child.stderr.on('data', (d) => clientLog.push(String(d)));

let renderer;
let workspace;
try {
  fs.mkdirSync(path.join(ROOT, '.local/client-state'), { recursive: true });
  const page = await waitTarget((t) => t.type === 'page' && /index\.html$/.test(t.url), 30000, 'renderer');
  renderer = cdp(page.webSocketDebuggerUrl);
  log('renderer window loaded', true, page.url);

  await renderer.waitExpr(`!!document.querySelector('#username')`, 10000, 'login form');
  // 静态标记早于脚本 bind()：早点击会落在没有监听器的按钮上，因此点击后看重试
  await renderer.waitExpr(`document.readyState === 'complete'`, 15000, 'dom ready');
  const doLogin = `(() => {
    const u = document.querySelector('#username'), p = document.querySelector('#password'), b = document.querySelector('#do-login');
    if (!u || !p || !b) return false;
    const selfcheck = document.querySelector('section[data-step="selfcheck"]');
    if (selfcheck && !selfcheck.hidden) return 'done';
    u.value = 'student1';
    p.value = 'Student@123';
    b.disabled = false;
    b.click();
    return true;
  })()`;
  for (let i = 0; i < 10; i++) {
    const state = await renderer.evalIn(doLogin);
    if (state === 'done') break;
    await sleep(1500);
    const shown = await renderer.evalIn(
      `(() => { const s = document.querySelector('section[data-step="selfcheck"]'); return !!s && !s.hidden; })()`
    );
    if (shown) break;
  }
  await renderer.waitExpr(
    `(() => { const s = document.querySelector('section[data-step="selfcheck"]'); return s && !s.hidden; })()`,
    15000,
    'selfcheck step'
  );
  await renderer.waitExpr(`!document.querySelector('#to-consent').disabled`, 30000, 'selfcheck ok');
  log('login + environment self-check', true, await renderer.evalIn(`document.querySelector('#check-list').innerText`));

  await renderer.evalIn(`document.querySelector('#to-consent').click(); true`);
  await renderer.waitExpr(
    `(() => { const s = document.querySelector('section[data-step="consent"]'); return s && !s.hidden; })()`,
    10000,
    'consent step'
  );
  await renderer.evalIn(`(() => {
    const c = document.querySelector('#consent-check');
    c.checked = true;
    c.dispatchEvent(new Event('change', { bubbles: true }));
    return !document.querySelector('#consent-continue').disabled;
  })()`);
  await renderer.evalIn(`document.querySelector('#consent-continue').click(); true`);
  await renderer.waitExpr(
    `(() => { const s = document.querySelector('section[data-step="pick"]'); return s && !s.hidden; })()`,
    10000,
    'pick step'
  );
  log('consent accepted, activity picker shown', true, fixture.activityTitle);

  await renderer.evalIn(`(() => {
    document.querySelector('#activity-id').value = '${fixture.activityId}';
    document.querySelector('#open-by-id').click();
    return true;
  })()`);
  await renderer.waitExpr(
    `(() => { const s = document.querySelector('section[data-step="entry"]'); return s && !s.hidden; })()`,
    15000,
    'entry step'
  );
  log('client entry ticket opened', true, await renderer.evalIn(`document.querySelector('#entry-seat').textContent`));

  await renderer.evalIn(`document.querySelector('#switch-mode').click(); true`);
  await renderer.evalIn(`(() => {
    document.querySelector('#entry-code').value = '${fixture.password}';
    document.querySelector('#submit-password').click();
    return true;
  })()`);
  await renderer.waitExpr(
    `(() => { const s = document.querySelector('section[data-step="waiting"]'); return s && !s.hidden; })()`,
    20000,
    'waiting room'
  );
  const waiting = await renderer.evalIn(`({
    title: document.querySelector('#wait-title').textContent,
    start: document.querySelector('#wait-start').textContent,
    end: document.querySelector('#wait-end').textContent,
    seat: document.querySelector('#wait-seat').textContent,
    ticket: document.querySelector('#wait-ticket').textContent,
    countdown: document.querySelector('#wait-countdown').textContent
  })`);
  log('waiting room shows start time + countdown',
    String(waiting.title || '').includes(fixture.activityTitle) && waiting.start && waiting.countdown.includes('距开考'), waiting);
  await sleep(2500);
  const countdown2 = await renderer.evalIn(`document.querySelector('#wait-countdown').textContent`);
  log('countdown ticks toward start', countdown2 !== waiting.countdown, countdown2);

  const wsPage = await waitTarget(
    (t) => t.type === 'page' && t.url.includes('my-activity'),
    Math.max(15000, fixture.startAt - Date.now() + 90000),
    'workspace window'
  );
  workspace = cdp(wsPage.webSocketDebuggerUrl);
  log('workspace auto-opened at start time', wsPage.url.includes(`activityId=${fixture.activityId}`) && wsPage.url.includes('auto=1'), wsPage.url);

  const tokenLen = await workspace.waitExpr(
    `localStorage.getItem('Admin-Token') ? localStorage.getItem('Admin-Token').length : 0`,
    15000,
    'Admin-Token'
  );
  log('access token injected into workspace (not in URL)', tokenLen > 20 && !wsPage.url.includes('token='), tokenLen);

  await workspace.waitExpr(
    `(() => { const b=[...document.querySelectorAll('button')].find(x=>x.textContent.includes('运行样例')); return !!b; })()`,
    90000,
    'sample button rendered'
  );
  await workspace.waitExpr(
    `(() => { const b=[...document.querySelectorAll('button')].find(x=>x.textContent.includes('运行样例')); return !!b && !b.disabled; })()`,
    60000,
    'sample button enabled'
  );
  log('answer workspace renders problem + run-sample button', true,
    (await workspace.evalIn(`document.body.innerText`)).slice(0, 120).replace(/\n+/g, ' | '));

  const codeSet = await workspace.evalIn(`(() => {
    const ta = document.querySelector('.ws-code textarea') || document.querySelector('textarea');
    if (!ta) return 'no-textarea';
    ta.value = 'a, b = map(int, input().split())\\nprint(a + b)\\n';
    ta.dispatchEvent(new Event('input', { bubbles: true }));
    return ta.value;
  })()`);
  log('source code entered in workspace editor', String(codeSet).includes('print(a + b)'), JSON.stringify(codeSet));

  await workspace.evalIn(
    `(() => { const b=[...document.querySelectorAll('button')].find(x=>x.textContent.includes('运行样例')); b.click(); return true; })()`
  );
  await workspace.waitExpr(`document.body.innerText.includes('样例自测（不计分）')`, 90000, 'sample result panel');
  const panel = await workspace.evalIn(
    `[...document.querySelectorAll('.ws-compile')].map(e=>e.innerText).join('\\n')`
  );
  log('sample self-test judged AC (no score)', panel.includes('AC'), String(panel).replace(/\n+/g, ' | ').slice(0, 300));

  const mainView = await renderer.evalIn(`({
    exam: !document.querySelector('section[data-step="exam"]').hidden,
    status: document.querySelector('#heartbeat-status').textContent
  })`);
  log('main window switched to proctor view', mainView.exam && mainView.status === '监考中', mainView);

  const statusResp = await fetch(
    `http://127.0.0.1:18080/scj/proctor/client/status?activityId=${fixture.activityId}`,
    { headers: { clientid: 'e5cd7e4891bf95d1d19206ce24a7b32e', Authorization: 'Bearer ' + tokens.tokens.teacher } }
  ).then((r) => r.json());
  const row = (statusResp.data || []).find((x) => String(x.userId) === String(tokens.users.student));
  log('teacher proctor board sees client online', Boolean(row) && row.clientOnline === true, row);

  fs.writeFileSync(path.join(ROOT, '.local/client_ui_results.json'),
    JSON.stringify({ fixture, steps: results }, null, 2), 'utf8');
  console.log(`\nCLIENT_UI_RESULT: ${results.filter((r) => r.ok).length}/${results.length} passed`);
} catch (e) {
  console.error('\nCLIENT_UI_FAILED:', String(e).slice(0, 500));
  try {
    if (renderer) {
      console.error('renderer state:', JSON.stringify(await renderer.evalIn(`({
        step: [...document.querySelectorAll('section[data-step]')].filter(s=>!s.hidden).map(s=>s.dataset.step),
        errors: [...document.querySelectorAll('.error')].map(e=>e.textContent).filter(Boolean),
        body: document.body.innerText.slice(0, 500)
      })`)));
    }
  } catch {}
  fs.writeFileSync(path.join(ROOT, '.local/client_ui_results.json'),
    JSON.stringify({ fixture, steps: results, error: String(e), clientLog: clientLog.join('').slice(-4000) }, null, 2), 'utf8');
  process.exitCode = 1;
} finally {
  try { workspace?.close(); } catch {}
  try { renderer?.close(); } catch {}
  await sleep(300);
  child.kill();
  await sleep(500);
}
