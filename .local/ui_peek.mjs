// 门面核查：登录页 + 各角色首页的标题、侧边栏、面包屑，并截图
import { spawn } from 'child_process';
import fs from 'fs';

const PORT = 9224;
const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const BASE = 'http://127.0.0.1:5180';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function waitJson(url, timeout = 30000) {
  const start = Date.now();
  while (Date.now() - start < timeout) {
    try {
      const res = await fetch(url);
      if (res.ok) return await res.json();
    } catch {}
    await sleep(500);
  }
  throw new Error('timeout waiting ' + url);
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
          reject(new Error('cdp timeout: ' + method));
        }
      }, 30000);
    });
  }
  async eval(expression) {
    const r = await this.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) throw new Error('page exception: ' + JSON.stringify(r.exceptionDetails).slice(0, 300));
    return r.result.value;
  }
  async waitFor(expr, timeout = 30000, label = '') {
    const end = Date.now() + timeout;
    while (Date.now() < end) {
      try {
        if (await this.eval(`!!(${expr})`)) return;
      } catch {}
      await sleep(400);
    }
    throw new Error('timeout: ' + label);
  }
  async shot(name) {
    const r = await this.send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(`.local/shots/${name}.png`, Buffer.from(r.data, 'base64'));
  }
  async nav(path) {
    await this.send('Page.navigate', { url: BASE + path });
    await this.waitFor('document.readyState === "complete"', 30000, 'load ' + path);
    await sleep(1500);
  }
}

const setVal = `(el,val)=>{const p=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const s=Object.getOwnPropertyDescriptor(p,'value').set;s.call(el,val);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}`;

async function login(cdp, user, pwd) {
  await cdp.nav('/login');
  await cdp.waitFor('document.querySelectorAll("input").length >= 2', 30000, 'login inputs');
  await cdp.eval(`(()=>{const set=${setVal};const ins=[...document.querySelectorAll('input')];set(ins[0],'${user}');set(ins[1],'${pwd}');[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登')).click();return true;})()`);
  await cdp.waitFor(`location.pathname !== '/login' && !!localStorage.getItem('Admin-Token')`, 40000, 'login ' + user);
  await sleep(1500);
}

async function main() {
  let edge = null;
  try {
    await waitJson(`http://127.0.0.1:${PORT}/json/version`, 1500);
  } catch {
    const logFd = fs.openSync('.local/edge-peek.log', 'w');
    edge = spawn(EDGE, ['--headless=new', '--disable-gpu', '--no-first-run', `--remote-debugging-port=${PORT}`,
      `--user-data-dir=${process.cwd()}\\.local\\edge-peek-${Date.now()}`, 'about:blank'], { stdio: ['ignore', logFd, logFd] });
  }
  await waitJson(`http://127.0.0.1:${PORT}/json/version`, 30000);
  const tabs = await waitJson(`http://127.0.0.1:${PORT}/json/list`);
  let tab = tabs.find((t) => t.type === 'page');
  if (!tab) {
    await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' });
    await sleep(800);
    tab = (await waitJson(`http://127.0.0.1:${PORT}/json/list`)).find((t) => t.type === 'page');
  }
  const ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise((res, rej) => {
    ws.addEventListener('open', res);
    ws.addEventListener('error', rej);
  });
  const cdp = new CDP(ws);
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false });

  await cdp.nav('/login');
  console.log('login doc.title =', await cdp.eval('document.title'));
  console.log('login heading  =', await cdp.eval('document.querySelector(".title")?.innerText || ""'));
  console.log('login has 租户 select =', await cdp.eval('document.body.innerText.includes("租户")'));
  await cdp.shot('peek-login');

  for (const [user, pwd, label] of [['admin', 'admin123', 'admin'], ['teacher1', 'Teacher@123', 'teacher'], ['student1', 'Student@123', 'student']]) {
    await cdp.nav('/login');
    await cdp.eval(`localStorage.clear(); sessionStorage.clear(); true`);
    await cdp.nav('/login');
    await login(cdp, user, pwd);
    await cdp.nav('/index');
    await cdp.waitFor('document.querySelector(".hero") || document.querySelector(".stat-card")', 30000, 'home ' + label);
    const sidebar = await cdp.eval('[...document.querySelectorAll(".el-menu .el-sub-menu__title span.el-text, .el-menu .el-menu-item span.el-text")].map(e=>e.innerText.trim()).filter(Boolean)');
    console.log(`\n[${label}] doc.title =`, await cdp.eval('document.title'));
    console.log(`[${label}] logo 文字 =`, await cdp.eval('document.querySelector(".sidebar-logo-container, .hamburger-container")?.parentElement?.innerText.replace(/\\s+/g," ").slice(0,40) || ""'));
    console.log(`[${label}] 侧边栏 =`, JSON.stringify(sidebar));
    console.log(`[${label}] 首页 =`, await cdp.eval('document.body.innerText.replace(/\\s+/g," ").slice(0, 260)'));
    await cdp.shot('peek-home-' + label);
  }
  if (edge) edge.kill();
  process.exit(0);
}

main().catch((e) => {
  console.error('PEEK FAILED:', e.message);
  process.exit(1);
});
