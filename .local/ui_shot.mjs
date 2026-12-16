// 活数据截图：以指定账号登录，打开指定路由（可带 query），等待条件成立后截图并打印可见文本
// 用法：MSYS_NO_PATHCONV=1 USER=teacher1 LOGIN_PW='Teacher@123' ROUTE='/scj/proctor?activityId=73' \
//       WAIT='document.querySelectorAll(".el-table__body tr").length>2' SHOT=live-proctor node .local/ui_shot.mjs
import { spawn } from 'child_process';
import fs from 'fs';

const PORT = 9226;
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const BASE = 'http://127.0.0.1:5180';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function json(url, timeout = 30000) {
  const start = Date.now();
  while (Date.now() - start < timeout) {
    try {
      const res = await fetch(url);
      if (res.ok) return await res.json();
    } catch {}
    await sleep(400);
  }
  throw new Error('timeout ' + url);
}

class CDP {
  constructor(ws) {
    this.ws = ws;
    this.id = 0;
    this.pending = new Map();
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data.toString());
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result);
      }
    });
  }
  send(method, params = {}) {
    const id = ++this.id;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params }));
      setTimeout(() => {
        if (this.pending.has(id)) {
          this.pending.delete(id);
          reject(new Error('cdp timeout ' + method));
        }
      }, 40000);
    });
  }
  async eval(expression) {
    const r = await this.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) throw new Error('page exception: ' + JSON.stringify(r.exceptionDetails).slice(0, 300));
    return r.result.value;
  }
  async waitFor(expr, timeout = 40000, label = expr) {
    const end = Date.now() + timeout;
    while (Date.now() < end) {
      try {
        if (await this.eval(`!!(${expr})`)) return;
      } catch {}
      await sleep(400);
    }
    throw new Error('wait timeout: ' + label);
  }
  async shot(name) {
    const r = await this.send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(`.local/shots/${name}.png`, Buffer.from(r.data, 'base64'));
    console.log('[shot] .local/shots/' + name + '.png');
  }
  async nav(path) {
    await this.send('Page.navigate', { url: BASE + path });
    await this.waitFor('document.readyState === "complete"', 30000, 'load ' + path);
    await sleep(1800);
  }
}

const setVal = `(el,val)=>{const p=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const s=Object.getOwnPropertyDescriptor(p,'value').set;s.call(el,val);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}`;

async function main() {
  const route = process.env.ROUTE;
  if (!route || !route.startsWith('/')) throw new Error('set ROUTE (use MSYS_NO_PATHCONV=1)');
  const user = process.env.USER || 'teacher1';
  const pwd = process.env.LOGIN_PW || 'Teacher@123';
  const shotName = process.env.SHOT || 'live-shot';

  let edge = null;
  try {
    await json(`http://127.0.0.1:${PORT}/json/version`, 1200);
  } catch {
    const fd = fs.openSync('.local/edge-shot.log', 'w');
    edge = spawn(EDGE, ['--headless=new', '--disable-gpu', '--no-first-run', `--remote-debugging-port=${PORT}`,
      `--user-data-dir=${process.cwd()}\\.local\\edge-shot-${Date.now()}`, 'about:blank'], { stdio: ['ignore', fd, fd] });
  }
  await json(`http://127.0.0.1:${PORT}/json/version`, 30000);
  let tab = (await json(`http://127.0.0.1:${PORT}/json/list`)).find((t) => t.type === 'page' && t.webSocketDebuggerUrl);
  if (!tab) {
    await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' });
    await sleep(900);
    tab = (await json(`http://127.0.0.1:${PORT}/json/list`)).find((t) => t.type === 'page');
  }
  const ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise((res, rej) => {
    ws.addEventListener('open', res);
    ws.addEventListener('error', rej);
  });
  const cdp = new CDP(ws);
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1600, height: 1000, deviceScaleFactor: 1, mobile: false });

  await cdp.nav('/login');
  await cdp.eval('localStorage.clear(); sessionStorage.clear(); true');
  await cdp.nav('/login');
  await cdp.waitFor('document.querySelectorAll("input").length >= 2', 30000, 'login inputs');
  await cdp.eval(`(()=>{const set=${setVal};const ins=[...document.querySelectorAll('input')];set(ins[0],'${user}');set(ins[1],'${pwd}');[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登')).click();return true;})()`);
  await cdp.waitFor(`location.pathname !== '/login' && !!localStorage.getItem('Admin-Token')`, 40000, 'login');
  await cdp.nav(route);
  if (process.env.CLICK) {
    await cdp.waitFor(`[...document.querySelectorAll('.el-table__body tr')].some(r=>r.innerText.includes(${JSON.stringify(process.env.CLICK)}))`, 40000, 'row ' + process.env.CLICK);
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes(${JSON.stringify(process.env.CLICK)}));tr.querySelector('button').click();return true;})()`);
    await sleep(1500);
  }
  if (process.env.WAIT) await cdp.waitFor(process.env.WAIT, 60000, 'WAIT=' + process.env.WAIT);
  if (process.env.CLICK2) {
    await cdp.eval(`(()=>{const d=[...document.querySelectorAll('.el-dialog')].filter(x=>x.offsetParent!==null).pop();[...d.querySelectorAll('button')].find(b=>b.textContent.includes(${JSON.stringify(process.env.CLICK2)})).click();return true;})()`);
    await sleep(2500);
  }
  if (process.env.WAIT2) await cdp.waitFor(process.env.WAIT2, 60000, 'WAIT2=' + process.env.WAIT2);
  await sleep(1200);
  console.log('URL:', await cdp.eval('location.pathname + location.search'));
  const text = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
  console.log('TEXT:', String(text).slice(0, 1400));
  await cdp.shot(shotName);
  if (edge) edge.kill();
  process.exit(0);
}
main().catch((e) => {
  console.error('shot failed:', e.message);
  process.exit(1);
});
