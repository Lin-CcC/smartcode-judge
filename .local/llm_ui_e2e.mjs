// LLM M1-F UI 走查：管理端模型/额度/用量、教师端 KEY 与评阅来源、学生端用量页。
// 依赖：后端 18080、Vite 5180、mock LLM 18123（脚本自己拉起）。
import { spawn, spawnSync } from 'node:child_process';
import fs from 'node:fs';

const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PORT = 9223;
const BASE = 'http://127.0.0.1:5180';
const SHOTS = '.local/shots';
fs.mkdirSync(SHOTS, { recursive: true });
const results = [];
const STATE = JSON.parse(fs.readFileSync('.local/llm_state.json', 'utf8'));
const RUN = Date.now().toString().slice(-6);
const UI_CODE = 'ui-model-' + RUN;

function log(name, ok, detail) {
  results.push({ name, ok, detail });
  console.log((ok ? '[PASS] ' : '[FAIL] ') + name + ' :: ' + JSON.stringify(detail).slice(0, 400));
  fs.writeFileSync('.local/llm_ui_result.json', JSON.stringify(results, null, 2));
  if (!ok) throw new Error('UI check failed: ' + name);
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function mysql(sql) {
  const out = spawnSync('D:\\mysql\\mysql-8.0.42-winx64\\bin\\mysql.exe',
    ['-h', '127.0.0.1', '-P', '3307', '-u', 'root', '-proot', '--default-character-set=utf8mb4', '-N', '-B', '-e', sql],
    { encoding: 'utf8' });
  if (out.status !== 0) throw new Error(out.stderr);
  return out.stdout.trim();
}

// Redisson 把限流状态放在 {key}:permits / {key}:value 里，裸 key 删不掉。
// Node 原生 RESP 读回不可靠（实测 KEYS 返回空），改用已验证可用的 Python 脚本。
function clearCredRate(userId) {
  const out = spawnSync('python',
    ['.local/redis_del_keys.py', '*scj:rl:llm-credential-test:' + userId + '*'],
    { encoding: 'utf8' });
  if (out.status !== 0) throw new Error('redis cleanup failed: ' + out.stderr);
  const lines = out.stdout.trim().split(/\r?\n/).filter(Boolean);
  const keys = lines.slice(1);
  console.log('cleanup plan: credential rate keys=' + keys.length + ' ' + JSON.stringify(keys));
  return keys.length;
}

async function waitJson(url, timeout = 30000) {
  const end = Date.now() + timeout;
  while (Date.now() < end) {
    try {
      const res = await fetch(url);
      if (res.ok) return await res.json();
    } catch {}
    await sleep(300);
  }
  throw new Error('endpoint not ready: ' + url);
}

class CDP {
  constructor(ws) {
    this.ws = ws;
    this.id = 0;
    this.pending = new Map();
    this.pageErrors = [];
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data.toString());
      if (msg.method === 'Runtime.exceptionThrown') {
        const d = msg.params.exceptionDetails || {};
        const ex = d.exception || {};
        const frames = (d.stackTrace?.callFrames || []).slice(0, 4)
          .map((f) => (f.functionName || '(anon)') + '@' + (f.url || '') + ':' + (f.lineNumber ?? 0));
        const detail = '[' + (d.text || 'no-text') + '] ' + (ex.description || ex.className || 'unknown')
          + (ex.preview ? ' preview=' + JSON.stringify(ex.preview) : '')
          + (ex.value !== undefined ? ' value=' + JSON.stringify(ex.value) : '')
          + ' | url=' + (d.url || '') + ':' + (d.lineNumber ?? 0) + ' | ' + frames.join(' <- ');
        this.pageErrors.push(detail);
      }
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
    if (r.exceptionDetails) throw new Error('page exception: ' + JSON.stringify(r.exceptionDetails).slice(0, 500));
    return r.result.value;
  }
  async waitFor(expression, timeout = 30000, label = expression) {
    const end = Date.now() + timeout;
    let last;
    while (Date.now() < end) {
      try {
        const v = await this.eval(expression);
        if (v) return v;
      } catch (e) {
        last = e;
      }
      await sleep(400);
    }
    throw new Error('wait timeout: ' + label + (last ? ' / ' + last.message : ''));
  }
  async shot(name) {
    const r = await this.send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(`${SHOTS}/${name}.png`, Buffer.from(r.data, 'base64'));
  }
  async nav(path) {
    await this.send('Page.navigate', { url: BASE + path });
    await this.waitFor('document.readyState === "complete"', 30000, 'load ' + path);
    await sleep(1200);
  }
}

const setVal = `(el,val)=>{const p=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const s=Object.getOwnPropertyDescriptor(p,'value').set;s.call(el,val);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}`;

async function login(cdp, username, password) {
  await cdp.nav('/login');
  await cdp.eval(`localStorage.clear(); sessionStorage.clear(); true`);
  await cdp.nav('/login');
  await cdp.waitFor('document.querySelectorAll("input").length >= 2', 20000, 'login inputs');
  await cdp.eval(`(()=>{const set=${setVal};const ins=[...document.querySelectorAll('input')];set(ins[0],'${username}');set(ins[1],'${password}');[...document.querySelectorAll('button')].find(b=>b.textContent.includes('登')).click();return true;})()`);
  await cdp.waitFor(`location.pathname !== '/login' && !!localStorage.getItem('Admin-Token')`, 30000, 'login ' + username);
  await sleep(1500);
}

const ACTIVE_DIALOG = `[...document.querySelectorAll('.el-dialog')].filter(d=>d.offsetParent!==null).pop()`;
const norm = `(t)=>(t||'').replace(/\\s+/g,'')`;
const clickText = (sel, text) => `(()=>{const n=${norm};const els=[...document.querySelectorAll(${JSON.stringify(sel)})];const el=els.find(e=>e.offsetParent!==null&&n(e.textContent).includes(n(${JSON.stringify(text)})));if(!el)throw new Error('not found: '+${JSON.stringify(text)});el.click();return true;})()`;
const clickInDialog = (text) => `(()=>{const n=${norm};const d=${ACTIVE_DIALOG};if(!d)throw new Error('no dialog');const b=[...d.querySelectorAll('button')].find(x=>n(x.textContent).includes(n(${JSON.stringify(text)})));if(!b)throw new Error('dialog button not found: '+${JSON.stringify(text)});b.click();return true;})()`;
const rowOf = (text) => `[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes(${JSON.stringify(text)}))`;
const clickInRow = (rowText, btnText) => `(()=>{const n=${norm};const tr=${rowOf(rowText)};if(!tr)throw new Error('row not found: '+${JSON.stringify(rowText)});const b=[...tr.querySelectorAll('button')].find(x=>n(x.textContent).includes(n(${JSON.stringify(btnText)})));if(!b)throw new Error('button not found: '+${JSON.stringify(btnText)});b.click();return true;})()`;
const dlgItems = `Array.from((${ACTIVE_DIALOG}).querySelectorAll('.el-form-item'))`;
const fieldByLabel = (label) => `${dlgItems}.find(i=>i.querySelector('.el-form-item__label')?.textContent.trim().includes(${JSON.stringify(label)}))`;
const fillField = (label, value) => `(()=>{const set=${setVal};const item=${fieldByLabel(label)};if(!item)throw new Error('field not found: '+${JSON.stringify(label)});const el=item.querySelector('input,textarea');set(el,${JSON.stringify(value)});return true;})()`;

async function pickSelect(cdp, label, optionText) {
  const open = `(()=>{const items=[...document.querySelectorAll('.el-form-item')];const item=items.find(i=>i.offsetParent!==null&&i.querySelector('.el-form-item__label')?.textContent.trim().includes(${JSON.stringify(label)}));if(!item)throw new Error('select field: '+${JSON.stringify(label)});const w=item.querySelector('.el-select__wrapper')||item.querySelector('.el-select');if(!w)throw new Error('select input: '+${JSON.stringify(label)});w.dispatchEvent(new MouseEvent('mousedown',{bubbles:true}));w.click();return true;})()`;
  const optionsVisible = `[...document.querySelectorAll('.el-select-dropdown__item')].filter(e=>e.getBoundingClientRect().height>0)`;
  await cdp.eval(open);
  await sleep(600);
  let visible = await cdp.eval(`${optionsVisible}.length`);
  if (!visible) {
    await cdp.eval(open);
    await sleep(900);
    visible = await cdp.eval(`${optionsVisible}.length`);
  }
  if (!visible) {
    const dump = await cdp.eval(`document.querySelectorAll('.el-select-dropdown').length`);
    throw new Error('dropdown did not open for ' + label + ' (poppers=' + dump + ')');
  }
  await cdp.eval(`(()=>{const opts=${optionsVisible};const o=opts.find(e=>e.textContent.trim().includes(${JSON.stringify(optionText)}));if(!o)throw new Error('option not found: '+${JSON.stringify(optionText)}+' in '+opts.map(e=>e.textContent.trim()).join('/'));o.click();return true;})()`);
  await sleep(300);
}

async function expandScj(cdp, target) {
  const visible = await cdp.eval(`[...document.querySelectorAll('.el-menu-item')].some(e=>e.offsetParent!==null && e.textContent.includes(${JSON.stringify(target)}))`);
  if (visible) return;
  await cdp.eval(`(()=>{const t=[...document.querySelectorAll('.el-sub-menu__title')].find(e=>e.textContent.includes('SCJ教学'));if(t)t.click();return true;})()`);
  await sleep(900);
}

async function confirmBox(cdp) {
  await cdp.waitFor('document.querySelector(".el-message-box")', 15000, 'confirm box');
  await cdp.eval(`(()=>{const btn=[...document.querySelectorAll('.el-message-box button')].find(b=>b.textContent.includes('确定'));btn.click();return true;})()`);
  await sleep(800);
}

async function run() {
  let edge = null;
  let mock = null;
  try {
    await waitJson(`http://127.0.0.1:${PORT}/json/version`, 1200);
  } catch {
    const logFd = fs.openSync('.local/edge.log', 'w');
    edge = spawn(EDGE, [
      '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check',
      `--remote-debugging-port=${PORT}`,
      `--user-data-dir=${process.cwd()}\\.local\\edge-profile-${Date.now()}`,
      'about:blank'
    ], { stdio: ['ignore', logFd, logFd], detached: false });
  }
  mock = spawn('python', ['.local/mock_llm.py'], { stdio: 'ignore' });
  try {
    await waitJson('http://127.0.0.1:18123/health', 15000);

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

    // ================= 管理端 =================
    await login(cdp, 'admin', 'admin123');
    await expandScj(cdp, '模型与额度');
    const adminMenu = await cdp.eval('document.querySelector(".el-menu")?.innerText.replace(/\\s+/g," ") || ""');
    log('admin sidebar shows 模型与额度', adminMenu.includes('模型与额度'), adminMenu.slice(0, 160));

    await cdp.nav('/scj/llm-model');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'model rows');
    const headers = await cdp.eval('[...document.querySelectorAll(".el-table__header th")].map(e=>e.innerText.trim()).join("|")');
    log('model table renders expected columns',
      headers.includes('连通测试') && headers.includes('平台 KEY') && headers.includes('自带 KEY'), headers);
    const row1 = await cdp.eval(`(${rowOf('mock-local')}).innerText.replace(/\\s+/g," ").trim()`);
    log('mock-local row shows passed and key state', row1.includes('已通过') && row1.includes('未设置') && row1.includes('启用'), row1);
    await cdp.shot('admin-llm-model');

    await cdp.eval(clickText('button', '新增模型'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG}`, 15000, 'model dialog');
    const dlgLabels = await cdp.eval(`Array.from((${ACTIVE_DIALOG}).querySelectorAll('.el-form-item__label')).map(e=>e.textContent.trim())`);
    log('model create dialog renders fields',
      dlgLabels.includes('模型代码') && dlgLabels.includes('Base URL') && dlgLabels.includes('网络区域'), dlgLabels);
    await cdp.eval(clickInDialog('保存'));
    await sleep(600);
    const errCount = await cdp.eval(`Array.from((${ACTIVE_DIALOG}).querySelectorAll('.el-form-item__error')).length`);
    log('empty form blocked by validation', errCount >= 1, errCount);
    await cdp.eval(fillField('模型代码', UI_CODE));
    await cdp.eval(fillField('显示名', 'UI 测试模型'));
    await cdp.eval(fillField('Base URL', 'https://api.example.com/v1'));
    await cdp.eval(fillField('请求体模型名', 'ui-model'));
    await cdp.shot('admin-llm-model-create');
    await cdp.eval(clickInDialog('保存'));
    await cdp.waitFor(`!!${rowOf(UI_CODE)}`, 20000, 'created row');
    const newRow = await cdp.eval(`(${rowOf(UI_CODE)}).innerText.replace(/\\s+/g," ").trim()`);
    log('created model appears unprobed and disabled',
      newRow.includes('未测试') && newRow.includes('停用') && newRow.includes('未设置'), newRow);

    await cdp.eval(clickInRow('mock-local', '测试'));
    await cdp.waitFor(`document.querySelector('.el-message')?.innerText.includes('端点可达')`, 30000, 'probe message');
    log('probe on mock endpoint succeeds via UI', true, '端点可达');

    await cdp.eval(clickInRow('mock-local', '编辑'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG}`, 15000, 'edit dialog');
    const editCode = await cdp.eval(`(()=>{const item=${fieldByLabel('模型代码')};return item.querySelector('input').value;})()`);
    log('edit dialog prefilled and code locked', editCode === 'mock-local', editCode);
    await cdp.eval(clickInDialog('取消'));

    await cdp.eval(clickInRow('mock-local', 'KEY'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG}`, 15000, 'key dialog');
    const keyPwd = await cdp.eval(`(()=>{const item=${fieldByLabel('API-KEY')};const i=item.querySelector('input');return i.type;})()`);
    log('platform key dialog masks input', keyPwd === 'password', keyPwd);
    await cdp.eval(clickInDialog('取消'));

    await cdp.eval(clickInRow(UI_CODE, '删除'));
    await confirmBox(cdp);
    await cdp.waitFor(`!${rowOf(UI_CODE)}`, 15000, 'row deleted');
    log('delete removes created model', true, UI_CODE);

    // 额度覆盖
    await cdp.eval(clickText('.el-tabs__item', '额度覆盖'));
    await sleep(1200);
    await cdp.eval(clickText('button', '新增/覆盖'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG}`, 15000, 'quota dialog');
    await cdp.eval(fillField('用户 ID', '1'));
    await cdp.eval(fillField('月份', '2999-12'));
    await cdp.eval(`(()=>{const set=${setVal};const item=${fieldByLabel('额度（分）')};const el=item.querySelector('input');set(el,'5');return true;})()`);
    await cdp.eval(clickInDialog('保存'));
    await cdp.waitFor(`!!${rowOf('2999-12')}`, 20000, 'quota row');
    const quotaRow = await cdp.eval(`(${rowOf('2999-12')}).innerText.replace(/\\s+/g," ").trim()`);
    log('quota override created and listed', quotaRow.includes('2999-12') && quotaRow.includes('5'), quotaRow);
    await cdp.shot('admin-llm-quota');
    await cdp.eval(clickInRow('2999-12', '删除'));
    await confirmBox(cdp);
    await cdp.waitFor(`!${rowOf('2999-12')}`, 15000, 'quota gone');
    log('quota override deleted', true, '2999-12');

    // 全局用量
    await cdp.eval(clickText('.el-tabs__item', '全局用量'));
    await sleep(1200);
    const usageHeaders = await cdp.eval('[...document.querySelectorAll(".el-tabs__content .el-table__header th")].map(e=>e.innerText.trim()).join("|")');
    const usageRows = await cdp.eval('document.querySelectorAll(".el-tabs__content .el-table__body tr").length');
    log('global usage table renders call counts', usageHeaders.includes('调用次数') && usageRows > 0, { usageHeaders, usageRows });
    await cdp.shot('admin-llm-usage');

    // ================= 教师端 =================
    await login(cdp, 'teacher1', 'Teacher@123');
    await expandScj(cdp, '我的 AI 用量与 KEY');
    const tMenu = await cdp.eval('document.querySelector(".el-menu")?.innerText.replace(/\\s+/g," ") || ""');
    log('teacher sidebar has credential page but not catalog',
      tMenu.includes('我的 AI 用量与 KEY') && !tMenu.includes('模型与额度'), tMenu.slice(0, 160));

    await cdp.nav('/scj/llm-credential');
    await cdp.waitFor('document.body.innerText.includes("本月已用")', 30000, 'credential page');
    const credText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('credential page shows quota cards and policy table',
      credText.includes('本月额度') && credText.includes('数据外发告知') && credText.includes('AI 评阅（教师发起）'), credText.slice(0, 200));
    // 同意是跨轮状态：先归零再走页面按钮，既测按钮也保证后续步骤确定性
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes('AI 评阅（教师发起）'));const b=tr&&[...tr.querySelectorAll('button')].find(x=>x.textContent.includes('阅读并同意'));if(b)b.click();return true;})()`);
    await cdp.waitFor(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes('AI 评阅（教师发起）'));return !!tr && tr.innerText.includes('已同意');})()`, 15000, 'review consent recorded');
    log('teacher consent for review is recorded via page button', true, '已同意');
    await cdp.shot('teacher-llm-credential');

    await clearCredRate(2115255327683993601);
    await cdp.eval(clickText('button', '新增 KEY'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG}`, 15000, 'credential dialog');
    await cdp.eval(fillField('API-KEY', 'sk-ui-1234567890'));
    await cdp.eval(fillField('备注名', 'UI 走查'));
    await cdp.eval(clickInDialog('保存'));
    try {
      await cdp.waitFor(`!!${rowOf('****7890')}`, 20000, 'credential row');
    } catch (e) {
      const diag = await cdp.eval(`(() => {
        const dlg = ${ACTIVE_DIALOG};
        const msgs = [...document.querySelectorAll('.el-message')].map((m) => m.innerText).join(' | ');
        return { dialog: dlg ? dlg.innerText.replace(/\\s+/g, ' ').trim() : null, messages: msgs };
      })()`);
      console.log('[DIAG] credential row missing :: ' + JSON.stringify(diag).slice(0, 600));
      throw e;
    }
    const credRow = await cdp.eval(`(${rowOf('****7890')}).innerText.replace(/\\s+/g," ").trim()`);
    log('credential created and only tail shown', credRow.includes('****7890') && credRow.includes('可用') && !credRow.includes('sk-ui'), credRow);
    await cdp.eval(clickInRow('****7890', '重测'));
    await cdp.waitFor(`document.querySelector('.el-message')?.innerText.includes('校验通过')`, 30000, 'retest message');
    log('credential retest passes against mock', true, '校验通过');
    await cdp.eval(clickInRow('****7890', '删除'));
    await confirmBox(cdp);
    await cdp.waitFor(`!${rowOf('****7890')}`, 15000, 'credential gone');
    log('credential deleted', true, '****7890');

    // ================= 教师端：评阅来源与同意弹窗 =================
    mysql(`DELETE FROM \`ry-vue\`.scj_llm_consent WHERE user_id=2115255327683993601 AND scene='review'`);
    await cdp.nav('/scj/review?activityId=' + STATE.activityId);
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'review rows');
    await pickSelect(cdp, '评阅后端', '平台模型');
    const modelSelectVisible = await cdp.eval(`(()=>{const item=[...document.querySelectorAll('.el-form-item')].find(i=>i.querySelector('.el-form-item__label')?.textContent.trim()==='模型');return !!item && item.offsetParent!==null;})()`);
    log('platform source reveals model selector', modelSelectVisible, modelSelectVisible);
    const banner = await cdp.eval(`document.body.innerText.includes('尚未同意数据外发告知')`);
    log('review page warns when consent missing', banner, banner);
    await cdp.eval(clickText('button', '批量生成建议'));
    await cdp.waitFor(`!!${ACTIVE_DIALOG} && ${ACTIVE_DIALOG}.innerText.includes('数据外发告知')`, 15000, 'consent dialog');
    await cdp.shot('teacher-review-consent');
    await cdp.eval(clickInDialog('同意并继续'));
    await cdp.waitFor(`document.querySelector('.el-message')?.innerText.includes('已为')`, 60000, 'batch after consent');
    log('consent dialog unblocks batch review', true, '已为 N 份作答生成建议');
    await cdp.waitFor(`document.body.innerText.includes('平台')`, 20000, 'source tag');
    const reviewRow = await cdp.eval('(()=>{const tr=[...document.querySelectorAll(".el-table__body tr")].find(r=>r.innerText.includes("平台"));return tr?tr.innerText.replace(/\\s+/g," ").trim():"";})()');
    log('review row records platform source', reviewRow.includes('平台'), reviewRow.slice(0, 200));
    await cdp.shot('teacher-review-platform');

    await pickSelect(cdp, '评阅后端', '我的 API-KEY');
    await cdp.waitFor('document.body.innerText.includes("还没有自带 KEY")', 15000, 'byok empty warning');
    log('byok without key shows inline warning', true, '还没有自带 KEY');

    // ================= 学生端 =================
    await login(cdp, 'student1', 'Student@123');
    await expandScj(cdp, '我的 AI 用量与 KEY');
    const sMenu = await cdp.eval('document.querySelector(".el-menu")?.innerText.replace(/\\s+/g," ") || ""');
    log('student sidebar has credential page', sMenu.includes('我的 AI 用量与 KEY') && !sMenu.includes('模型与额度'), sMenu.slice(0, 160));
    await cdp.nav('/scj/llm-credential');
    await cdp.waitFor('document.body.innerText.includes("本月已用")', 30000, 'student credential page');
    const sText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('student page renders cards, policy, empty key state',
      sText.includes('本月额度') && sText.includes('数据外发告知') && sText.includes('还没有自带 KEY'), sText.slice(0, 220));
    await cdp.shot('student-llm-credential');

    const errs = cdp.pageErrors.filter((e) => e && !/favicon/i.test(e));
    log('no uncaught page exceptions during walkthrough', errs.length === 0, errs.slice(0, 3));

    const passed = results.filter((r) => r.ok).length;
    console.log(`\nLLM UI RESULT: ${passed}/${results.length} passed`);
    if (passed !== results.length) process.exitCode = 1;
  } finally {
    if (mock) mock.kill();
    if (edge) edge.kill();
  }
}

run().catch((e) => {
  console.error(e.stack || e.message);
  process.exitCode = 1;
});
