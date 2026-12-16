import { spawn } from 'node:child_process';
import fs from 'node:fs';

const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PORT = 9224;
const BASE = 'http://127.0.0.1:5180';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function waitJson(url, timeout = 30000) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    try {
      const res = await fetch(url);
      if (res.ok) return await res.json();
    } catch {}
    await sleep(300);
  }
  throw new Error('endpoint not ready');
}

const edge = spawn(EDGE, ['--headless=new', '--disable-gpu', '--no-first-run', `--remote-debugging-port=${PORT}`,
  `--user-data-dir=${process.cwd()}\\.local\\edge-debug-${Date.now()}`, 'about:blank'], { stdio: 'ignore' });
const logs = [];
try {
  await waitJson(`http://127.0.0.1:${PORT}/json/version`);
  const tabs = await waitJson(`http://127.0.0.1:${PORT}/json/list`);
  const tab = tabs.find((t) => t.type === 'page');
  const ws = new WebSocket(tab.webSocketDebuggerUrl);
  await new Promise((r, j) => { ws.addEventListener('open', r); ws.addEventListener('error', j); });
  let id = 0; const pending = new Map();
  ws.addEventListener('message', (ev) => {
    const m = JSON.parse(ev.data.toString());
    if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.reject(new Error(JSON.stringify(m.error))) : p.resolve(m.result); }
    if (m.method === 'Runtime.exceptionThrown') logs.push('EXC ' + JSON.stringify(m.params.exceptionDetails).slice(0, 600));
    if (m.method === 'Runtime.consoleAPICalled' && ['error', 'warning'].includes(m.params.type)) logs.push(m.params.type + ' ' + JSON.stringify(m.params.args).slice(0, 600));
  });
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const i = ++id; pending.set(i, { resolve, reject });
    ws.send(JSON.stringify({ id: i, method, params }));
    setTimeout(() => { if (pending.has(i)) { pending.delete(i); reject(new Error('timeout ' + method)); } }, 20000);
  });
  const ev = async (expression) => {
    const r = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) return 'PAGE_EXC ' + JSON.stringify(r.exceptionDetails).slice(0, 500);
    return r.result.value;
  };
  await send('Page.enable'); await send('Runtime.enable');
  const nav = async (p) => { await send('Page.navigate', { url: BASE + p }); await sleep(5000); };

  await nav('/login');
  await ev(`(()=>{const s=(el,v)=>{const d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;d.call(el,v);el.dispatchEvent(new Event('input',{bubbles:true}));};const i=[...document.querySelectorAll('input')];s(i[0],'teacher1');s(i[1],'Teacher@123');[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登')).click();return 1;})()`);
  await sleep(5000);
  console.log('after login:', await ev('location.pathname'));
  await nav('/scj/grade?activityId=5');
  console.log('path:', await ev('location.pathname + location.search'));
  console.log('body:', (await ev('document.body.innerText')).slice(0, 500));
  console.log('rows:', await ev('document.querySelectorAll(".el-table__body tr").length'));
  console.log('logs:', logs);
} finally {
  edge.kill();
}
