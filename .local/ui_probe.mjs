// 单页探针：以教师身份打开指定路由，打印完整文本与控制台错误
import { spawn } from 'child_process';
import fs from 'fs';

const PORT = 9225;
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const BASE = 'http://127.0.0.1:5180';
const argRoute = [process.env.ROUTE, process.argv[2]].find((v) => typeof v === 'string' && v.startsWith('/'));
const route = argRoute || '/index';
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
    this.events = [];
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data.toString());
      if (msg.method) this.events.push(msg);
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
      setTimeout(() => { if (this.pending.has(id)) { this.pending.delete(id); reject(new Error('cdp timeout ' + method)); } }, 30000);
    });
  }
  async eval(expression) {
    const r = await this.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) return 'PAGE-EXCEPTION: ' + JSON.stringify(r.exceptionDetails).slice(0, 400);
    return r.result.value;
  }
  async nav(path) {
    const url = BASE + path;
    console.log('navigating to', JSON.stringify(url));
    await this.send('Page.navigate', { url });
    await sleep(3500);
  }
}

const setVal = `(el,val)=>{const p=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const s=Object.getOwnPropertyDescriptor(p,'value').set;s.call(el,val);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}`;

async function main() {
  let edge = null;
  try { await json(`http://127.0.0.1:${PORT}/json/version`, 1200); } catch {
    const fd = fs.openSync('.local/edge-probe.log', 'w');
    edge = spawn(EDGE, ['--headless=new', '--disable-gpu', '--no-first-run', `--remote-debugging-port=${PORT}`,
      `--user-data-dir=${process.cwd()}\\.local\\edge-probe-${Date.now()}`, 'about:blank'], { stdio: ['ignore', fd, fd] });
  }
  await json(`http://127.0.0.1:${PORT}/json/version`, 30000);
  const tabs = await json(`http://127.0.0.1:${PORT}/json/list`);
  let tab = tabs.find((t) => t.type === 'page' && t.webSocketDebuggerUrl);
  if (!tab) { await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' }); await sleep(900); tab = (await json(`http://127.0.0.1:${PORT}/json/list`)).find((t) => t.type === 'page'); }
  const ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.addEventListener('open', res); ws.addEventListener('error', rej); });
  console.log('chosen tab:', JSON.stringify({ type: tab.type, url: tab.url, hasWs: !!tab.webSocketDebuggerUrl }));
  const cdp = new CDP(ws);
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  await cdp.send('Log.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false });

  await cdp.nav('/login');
  await cdp.eval(`localStorage.clear(); sessionStorage.clear(); true`);
  await cdp.nav('/login');
  await cdp.eval(`(()=>{const set=${setVal};const ins=[...document.querySelectorAll('input')];set(ins[0],'${process.env.USER || 'teacher1'}');set(ins[1],'${process.env.LOGIN_PW || 'Teacher@123'}');[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登')).click();return true;})()`);
  await sleep(4000);
  await cdp.nav(route);
  console.log('URL:', await cdp.eval('location.pathname'));
  if (process.env.CLICK) {
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes(${JSON.stringify(process.env.CLICK)}));tr.querySelector('button').click();return true;})()`);
    await sleep(6000);
  }
  console.log('BODY:\n', await cdp.eval('document.body.innerText'));
  const errs = cdp.events.filter((e) => e.method === 'Runtime.consoleAPICalled' && ['error', 'warning'].includes(e.params.type));
  console.log('\nCONSOLE ERRORS:', errs.length);
  errs.slice(0, 6).forEach((e) => console.log(' -', JSON.stringify(e.params.args.map((a) => a.value ?? a.description ?? a.type)).slice(0, 260)));
  const exceptions = cdp.events.filter((e) => e.method === 'Runtime.exceptionThrown');
  console.log('EXCEPTIONS:', exceptions.length);
  exceptions.slice(0, 4).forEach((e) => console.log(' -', JSON.stringify(e.params.exceptionDetails?.exception?.description || e.params.exceptionDetails?.text).slice(0, 400)));
  if (edge) edge.kill();
  process.exit(0);
}
main().catch((e) => { console.error('probe failed', e.message); process.exit(1); });
