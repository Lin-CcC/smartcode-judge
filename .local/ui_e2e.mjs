// Headless-Edge CDP driver: teacher/student UI end-to-end checks.
import { spawn } from 'node:child_process';
import fs from 'node:fs';

const EDGE = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const PORT = 9223;
const BASE = 'http://127.0.0.1:5180';
const SHOTS = '.local/shots';
fs.mkdirSync(SHOTS, { recursive: true });
const fixture = JSON.parse(fs.readFileSync('.local/ui_fixture.json', 'utf8'));
const results = [];

function log(name, ok, detail) {
  results.push({ name, ok, detail });
  console.log((ok ? '[PASS] ' : '[FAIL] ') + name + ' :: ' + JSON.stringify(detail).slice(0, 400));
  fs.writeFileSync('.local/ui_result.json', JSON.stringify(results, null, 2));
  if (!ok) throw new Error('UI check failed: ' + name);
}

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
  throw new Error('endpoint not ready: ' + url);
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
    if (r.exceptionDetails) throw new Error('page exception: ' + JSON.stringify(r.exceptionDetails).slice(0, 500));
    return r.result.value;
  }
  async waitFor(expression, timeout = 30000, label = expression) {
    const end = Date.now() + timeout;
    while (Date.now() < end) {
      try {
        const v = await this.eval(expression);
        if (v) return v;
      } catch {}
      await sleep(400);
    }
    throw new Error('wait timeout: ' + label);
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

function clickText(sel, text) {
  return `(()=>{const els=[...document.querySelectorAll(${JSON.stringify(sel)})];const el=els.find(e=>e.textContent.trim().includes(${JSON.stringify(text)}));if(!el)throw new Error('not found: '+${JSON.stringify(text)});el.click();return true;})()`;
}

async function main() {
  let edge = null;
  try {
    await waitJson(`http://127.0.0.1:${PORT}/json/version`, 1500);
  } catch {
    const logFd = fs.openSync('.local/edge.log', 'w');
    edge = spawn(EDGE, [
      '--headless=new',
      '--disable-gpu',
      '--no-first-run',
      '--no-default-browser-check',
      `--remote-debugging-port=${PORT}`,
      `--user-data-dir=${process.cwd()}\\.local\\edge-profile-${Date.now()}`,
      'about:blank'
    ], { stdio: ['ignore', logFd, logFd], detached: false });
  }

  try {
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

    // ---------- teacher: read pages ----------
    await login(cdp, 'teacher1', 'Teacher@123');
    log('teacher login', (await cdp.eval('location.pathname')) === '/index', await cdp.eval('location.pathname'));

    const teacherHome = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('teacher landing shows 教学管理 portal', teacherHome.includes('教学管理'), teacherHome.slice(0, 160));
    log('teacher landing shows no 平台管理 portal', !teacherHome.includes('平台管理'), teacherHome.slice(0, 160));

    const brandTitle = await cdp.eval('document.title');
    log('page title carries product name', String(brandTitle).includes('智程云评'), brandTitle);
    const shellText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('no framework branding left in shell',
      !shellText.includes('RuoYi-Vue-Plus') && !shellText.includes('后台管理系统'), shellText.slice(0, 120));
    const menuText = await cdp.eval('document.querySelector(".el-menu")?.innerText.replace(/\\s+/g," ") || ""');
    log('sidebar hides tenant/demo menus',
      !menuText.includes('租户') && !menuText.includes('测试菜单') && !menuText.includes('PLUS官网'), menuText.slice(0, 120));

    await cdp.nav('/scj/course');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'course rows');
    const courseRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('teacher course page lists courses', courseRows.some((r) => r.includes('UI-1024')), courseRows.slice(0, 3));
    await cdp.shot('teacher-course');

    await cdp.nav('/scj/problem');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'problem rows');
    if (!fixture.problemTitle) throw new Error('ui_fixture.json 缺 problemTitle，请先跑 .local/ui_fixture.py');
    await cdp.eval(`(()=>{const i=[...document.querySelectorAll('input')].find(x=>x.placeholder==='题目标题');i.value=${JSON.stringify(fixture.problemTitle)};i.dispatchEvent(new Event('input',{bubbles:true}));return true;})()`);
    await cdp.eval(clickText('button', '搜索'));
    // 列表首列就是题目 id；按 id 精确取行，避免别的会话新建同名题把选中行顶掉
    const rowById = `[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.trim().split(/\\s+/)[0]===${JSON.stringify(String(fixture.problemId))})`;
    await cdp.waitFor(`${rowById} && true`, 20000, 'fixture problem row');
    const problemRow = await cdp.eval(`(${rowById}).innerText.replace(/\\s+/g," ").trim()`);
    log('teacher problem page lists problems', problemRow.includes(fixture.problemTitle), problemRow);
    await cdp.eval(`(()=>{const tr=${rowById};[...tr.querySelectorAll('button')].find(b=>b.textContent.includes('编辑')).click();return true;})()`);
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog")].some(d=>d.offsetParent!==null)', 15000, 'problem dialog');
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog .el-table")].filter(t=>t.innerText.includes("期望输出")).pop().querySelectorAll(".el-table__body tbody tr").length === 2', 15000, 'case rows');
    const caseTexts = await cdp.eval('[...[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop().querySelectorAll("textarea")].map(t=>t.value)');
    log('problem edit dialog loads 2 cases', caseTexts.join('|').includes('1 2'), caseTexts.slice(0, 4));
    await cdp.shot('teacher-problem-edit');

    const PANEL = '[...document.querySelectorAll(".el-dialog")].filter(x=>x.offsetParent!==null).pop()';
    const panelText0 = await cdp.eval(`(()=>{const el=${PANEL};return el.innerText.replace(/\\s+/g," ").trim();})()`);
    log('problem dialog shows 参考解与自测 panel', panelText0.includes('参考解与自测') && panelText0.includes('编译运行'), panelText0.slice(0, 140));
    await cdp.eval(`(()=>{const el=${PANEL};const ta=[...el.querySelectorAll("textarea")].find(t=>(t.getAttribute("placeholder")||"").startsWith("你自己的正确代码"));ta.value="a,b=input().split();print(int(a)+int(b))";ta.dispatchEvent(new Event("input",{bubbles:true}));return true;})()`);
    await cdp.eval(clickText('.el-dialog button', '保存参考解'));
    await sleep(1500);
    await cdp.eval(clickText('.el-dialog button', '编译运行'));
    await cdp.waitFor(`(()=>{const el=${PANEL};const t=el?el.innerText:"";return /判定\\s?[A-Z]+/.test(t)||t.includes("稍后重新打开");})()`, 90000, 'selftest verdict');
    // 判定出现后页面还要再拉一次 latest 才更新徽标：直接读 innerText 会撞在两次请求之间
    await cdp.waitFor(`(()=>{const el=${PANEL};return el?el.innerText.includes("自检通过"):false;})()`, 20000, 'selftest badge');
    const panelText = await cdp.eval(`(()=>{const el=${PANEL};return el.innerText.replace(/\\s+/g," ").trim();})()`);
    await cdp.shot('teacher-problem-selftest');
    log('teacher self-test judges hidden cases too', panelText.includes('判定 AC') && panelText.includes('隐藏'), panelText.slice(0, 240));
    log('teacher self-test badge turns 自检通过', panelText.includes('自检通过'), panelText.slice(0, 120));

    await cdp.eval(clickText('.el-dialog button', '取 消'));

    await cdp.nav('/scj/activity');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'activity rows');
    const actRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('teacher activity page lists activities', actRows.some((r) => r.includes(fixture.title)), actRows.slice(0, 3));
    await cdp.eval(clickText('button', '新建练习/考试'));
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog")].some(d=>d.offsetParent!==null)', 15000, 'activity dialog');
    const labels = await cdp.eval('[...[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop().querySelectorAll(".el-form-item__label")].map(e=>e.textContent.trim())');
    log('activity create dialog renders', labels.includes('课程') && labels.includes('起止时间'), labels.slice(0, 8));
    await cdp.shot('teacher-activity-create');
    await cdp.eval(clickText('.el-dialog button', '取 消'));

    // ---------- student: join, submit, finish ----------
    await login(cdp, 'student1', 'Student@123');
    const stuHome = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('student landing shows 学习中心 portal', stuHome.includes('学习中心'), stuHome.slice(0, 160));
    log('student landing hides 教学管理/平台管理', !stuHome.includes('教学管理') && !stuHome.includes('平台管理'), stuHome.slice(0, 200));
    const studentSide = await cdp.eval('document.querySelector(".el-menu")?.textContent.replace(/\\s+/g," ") || ""');
    log('student sidebar shows only student menus',
      studentSide.includes('我的班级') && studentSide.includes('我的练习') && studentSide.includes('我的成绩') && studentSide.includes('我的提交'),
      studentSide.slice(0, 220));
    log('student sidebar hides teaching/admin menus',
      !studentSide.includes('课程管理') && !studentSide.includes('题库管理') && !studentSide.includes('注册审核') && !studentSide.includes('系统管理'),
      studentSide.slice(0, 220));
    await cdp.nav('/scj/my-course');
    await cdp.waitFor('document.body.innerText.includes("加入班级")', 30000, 'student course page');
    const courseText = await cdp.eval('document.body.innerText');
    log('student sees joined course', courseText.includes('程序设计基础'), courseText.slice(0, 200));
    await cdp.eval(clickText('button', '加入班级'));
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog")].some(d=>d.offsetParent!==null)', 15000, 'join dialog');
    await cdp.eval(`(()=>{const set=${setVal};const d=[...document.querySelectorAll('.el-dialog')].filter(x=>x.offsetParent!==null).pop();set(d.querySelector('input'),'${fixture.joinCode}');[...d.querySelectorAll('button')].find(b=>b.textContent.includes('确')).click();return true;})()`);
    await cdp.waitFor('document.body.innerText.includes("加入成功") || document.querySelector(".el-message")?.innerText.includes("加入成功")', 20000, 'join success');
    log('student joins class by code via UI', true, '加入成功');
    await cdp.shot('student-course');

    await cdp.nav('/scj/my-activity');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'student activity rows');
    const myAct = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    const target = myAct.find((r) => r.includes(fixture.title));
    log('student sees new activity', !!target, target);
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes(${JSON.stringify(fixture.title)}));tr.querySelector('button').click();return true;})()`);
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog")].some(d=>d.offsetParent!==null) && document.querySelectorAll(".ws-item").length > 0', 30000, 'workspace');
    await cdp.waitFor('document.querySelector(".ws-code textarea")', 20000, 'editor');
    const samples = await cdp.eval('document.querySelector(".ws-right").innerText.includes("样例")');
    log('workspace shows problem and samples', samples, samples);
    await cdp.eval(`(()=>{const set=${setVal};const ta=document.querySelector('.ws-code textarea');set(ta,'a, b = map(int, input().split())\\nprint(a + b)');return ta.value;})()`);
    await cdp.eval(clickText('button', '提交评测'));
    await cdp.waitFor('document.querySelector(".el-dialog")?.innerText.includes("AC") || document.body.innerText.includes("评测完成")', 90000, 'judge result');
    const wsText = await cdp.eval('[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop().innerText.replace(/\\s+/g," ").slice(0,500)');
    log('submission judged AC in UI', wsText.includes('AC'), wsText.slice(0, 300));
    const totalSel = '[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop().innerText';
    await cdp.waitFor(totalSel + '.includes("总分：100")', 20000, 'live total score');
    const totalLine = await cdp.eval(`(${totalSel}.match(/总分：[\\d.]+/)||[''])[0]`);
    log('workspace total score refreshes right after judging', String(totalLine).includes('100'), totalLine);
    await cdp.waitFor('/剩余 [0-9]+ 分 [0-9]+ 秒/.test(document.body.innerText)', 20000, 'exam countdown');
    const countdown = await cdp.eval('document.body.innerText.match(/剩余 [0-9]+ 分 [0-9]+ 秒/)?.[0] || ""');
    log('exam countdown timer visible to student', /[0-9]+ 分 [0-9]+ 秒/.test(String(countdown)), countdown);
    await cdp.shot('student-workspace-AC');
    await cdp.eval(clickText('.el-dialog button', '交 卷'));
    await cdp.waitFor('document.querySelector(".el-message-box")', 15000, 'finish confirm');
    await cdp.eval(clickText('.el-message-box button', '确定'));
    await cdp.waitFor('![...document.querySelectorAll(".el-dialog")].some(d=>d.offsetParent!==null)', 20000, 'workspace closed');
    log('student finishes attempt via UI', true, 'workspace closed');

    // ---------- teacher: publish grades ----------
    await login(cdp, 'teacher1', 'Teacher@123');
    await cdp.nav('/scj/grade?activityId=' + fixture.activityId);
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'grade rows');
    const gradeText = await cdp.eval('document.body.innerText');
    log('teacher grade page shows student score', /100/.test(gradeText), gradeText.slice(0, 300));
    await cdp.eval(clickText('button', '发布成绩'));
    await cdp.waitFor('document.querySelector(".el-message-box")', 15000, 'publish confirm');
    await cdp.eval(clickText('.el-message-box button', '确定'));
    await cdp.waitFor('document.body.innerText.includes("已发布")', 20000, 'published tag');
    log('teacher publishes grades via UI', true, '已发布');
    await cdp.shot('teacher-grade');

    // ---------- teacher: overview / ranking / submission list + detail ----------
    await cdp.nav('/scj/activity-overview?activityId=' + fixture.activityId);
    await cdp.waitFor('document.body.innerText.includes("应考人数")', 30000, 'overview metrics');
    const ovText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('teacher overview shows metrics and problem analysis',
      ovText.includes('应考人数') && ovText.includes('平均分') && ovText.includes('题目分析'), ovText.slice(0, 240));
    log('overview shows 100 avg and pass rate', /100\.00/.test(ovText) && /100(\.0)?%/.test(ovText), ovText.slice(0, 240));
    await cdp.shot('teacher-overview');

    await cdp.nav('/scj/ranking?activityId=' + fixture.activityId);
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'ranking rows');
    const rankRow = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())[0]');
    log('ranking lists student with score and per-problem cell',
      String(rankRow).includes('学生一') && String(rankRow).includes('100'), rankRow);
    await cdp.eval(clickText('button', '重建排名'));
    await cdp.waitFor('document.querySelector(".el-message-box")', 15000, 'recompute confirm');
    await cdp.eval(clickText('.el-message-box button', '确定'));
    await cdp.waitFor('document.body.innerText.includes("已重算")', 40000, 'recompute toast');
    const recomputeToast = await cdp.eval('document.querySelector(".el-message")?.innerText || ""');
    log('teacher rebuilds grades from ranking page', recomputeToast.includes('已重算'), recomputeToast);
    await cdp.shot('teacher-ranking');

    await cdp.nav('/scj/submission?activityId=' + fixture.activityId);
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'submission rows');
    const subRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('teacher submission list shows judged rows', subRows.some((x) => x.includes(fixture.problemTitle) && x.includes('AC')), subRows.slice(0, 2));
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes('AC'));[...tr.querySelectorAll('button')].find(b=>b.textContent.includes('详情')).click();return true;})()`);
    await cdp.waitFor('[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop()?.innerText.includes("测试点")', 20000, 'submission detail dialog');
    const detailText = await cdp.eval('[...document.querySelectorAll(".el-dialog")].filter(d=>d.offsetParent!==null).pop().innerText.replace(/\\s+/g," ").slice(0,400)');
    log('submission detail shows evidence blocks',
      detailText.includes('源码') && detailText.includes('用时') && detailText.includes('得分'), detailText.slice(0, 200));
    await cdp.shot('teacher-submission-detail');
    await cdp.eval(clickText('.el-dialog button', '关 闭'));
    await cdp.eval(`(()=>{const tr=[...document.querySelectorAll('.el-table__body tr')].find(r=>r.innerText.includes('AC'));[...tr.querySelectorAll('button')].find(b=>b.textContent.includes('重测')).click();return true;})()`);
    await cdp.waitFor('document.querySelector(".el-message-box")', 15000, 'rejudge confirm');
    await cdp.eval(clickText('.el-message-box button', '确定'));
    await cdp.waitFor('document.body.innerText.includes("已提交重测")', 30000, 'rejudge toast');
    const rejudgeToast = await cdp.eval('document.querySelector(".el-message")?.innerText || ""');
    log('teacher rejudges from submission list', rejudgeToast.includes('已提交重测'), rejudgeToast);
    await sleep(3000);
    await cdp.eval(clickText('button', '刷新'));
    await cdp.waitFor('[...document.querySelectorAll(".el-table__body tr")][0]?.innerText.includes("已完成")', 30000, 'rejudged row finished');
    const afterRejudge = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())[0]');
    log('rejudged submission re-appears judged', String(afterRejudge).includes('AC'), afterRejudge);

    // ---------- teacher: paper analysis, review desk, exam arranging, proctor board ----------
    await cdp.nav('/scj/paper-analysis?activityId=' + fixture.activityId);
    await cdp.waitFor('document.body.innerText.includes("难度系数")', 30000, 'paper analysis page');
    const paperText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('paper analysis page renders metrics', paperText.includes('区分度') && paperText.includes('及格率'), paperText.slice(0, 200));
    await cdp.shot('teacher-paper');

    await cdp.nav('/scj/review');
    await cdp.waitFor('document.body.innerText.includes("评阅后端")', 30000, 'review desk');
    const reviewText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('review desk states the model backend honestly', reviewText.includes('本地启发式') && reviewText.includes('数据不出校'),
      reviewText.slice(0, 220));
    await cdp.shot('teacher-review');

    await cdp.nav('/scj/exam');
    await cdp.waitFor('document.body.innerText.includes("考场") && document.body.innerText.includes("场次")', 30000, 'exam page');
    const examText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('exam scheduling page renders', examText.includes('新增考场') && examText.includes('新建场次'), examText.slice(0, 200));
    await cdp.shot('teacher-exam');

    await cdp.nav('/scj/proctor');
    await cdp.waitFor('document.body.innerText.includes("异常事件") || document.body.innerText.includes("监考")', 30000, 'proctor page');
    const proctorText = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('proctor board renders', proctorText.includes('在线') && proctorText.includes('作答进度'), proctorText.slice(0, 200));
    log('proctor board shows seat roster summary',
        proctorText.includes('应考') && proctorText.includes('已签到') && proctorText.includes('代签到'), proctorText.slice(0, 260));
    await cdp.shot('teacher-proctor');

    // ---------- student: my grades ----------
    await login(cdp, 'student1', 'Student@123');
    await cdp.nav('/scj/my-grade');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'my grade rows');
    const myGradeText = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('student sees published grade', myGradeText.some((r) => r.includes(fixture.title) && r.includes('100')), myGradeText.slice(0, 3));
    await cdp.shot('student-grade');

    await cdp.nav('/scj/my-submission');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'my submission rows');
    const mySubRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('student sees own submission history', mySubRows.some((r) => r.includes(fixture.problemTitle) && r.includes('AC')), mySubRows.slice(0, 2));
    await cdp.shot('student-submissions');

    // ---------- 平台超管：管理端首页与端切换 ----------
    await login(cdp, 'admin', 'admin123');
    await cdp.waitFor('document.body.innerText.includes("平台管理")', 20000, 'admin home');
    const adminHome = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('superadmin lands on 平台管理 portal', adminHome.includes('平台管理') && adminHome.includes('尚未开放'), adminHome.slice(0, 200));
    // 只看计划卡片的描述区：评测资源卡里的「卡住自测 0 条」是实测读数，不能当占位数字误杀
    const planText = await cdp.eval('[...document.querySelectorAll(".admin-card-plan")].map((e) => e.textContent).join(" | ")');
    log('admin plan cards show no fabricated counters', planText.length > 0 && !/[0-9]+\\s*(个|人|次|条)/.test(planText), planText.slice(0, 240));
    await cdp.waitFor('document.querySelectorAll(".scj-admin-stats .el-table__body tr").length > 0', 20000, 'admin stats rows');
    const statRows = await cdp.eval('[...document.querySelectorAll(".scj-admin-stats .el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('admin sees aggregate stats rows', statRows.some((r) => r.includes(fixture.title)), statRows.slice(0, 2));
    await cdp.eval(clickText('button', '查看统计'));
    await cdp.waitFor('document.body.innerText.includes("难度系数")', 20000, 'admin stats dialog');
    const adminDlg = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('admin stats dialog shows paper analysis and ranking', adminDlg.includes('难度系数') && adminDlg.includes('排名'), adminDlg.slice(-260));
    await cdp.eval('(document.querySelector(".el-dialog__headerbtn")?.click(), true)');
    await cdp.shot('portal-admin-stats');

    // 评测资源卡：必须在真实 Worker 心跳下显示在线与两条队列，而不是占位/恒 0
    const res = await cdp.eval(`(()=>{
      const c=[...document.querySelectorAll('.el-card')].find(x=>[...x.querySelectorAll('.admin-card-title')].some(t=>t.textContent.trim()==='评测资源'));
      if(!c) return null;
      return {text:c.innerText.replace(/\\s+/g,' '), rows:[...c.querySelectorAll('.el-table__body tr')].map(r=>r.innerText.replace(/\\s+/g,' ').trim())};
    })()`);
    log('admin 评测资源 card shows worker heartbeat', !!res && res.text.includes('Worker 在线') && /心跳 [0-9]+ 秒前/.test(res.text), res && res.text.slice(0, 180));
    log('评测资源 card lists both judge queues with depth',
      !!res && res.rows.length === 2 && res.rows.some((r) => r.includes('scj:judge:queue')) && res.rows.some((r) => r.includes('scj:judge:selftest:queue')),
      res && res.rows);

    // 侧栏按端收窄：同一个超管，三端各看各的菜单
    // 折叠的 el-sub-menu 子项仍挂在 DOM 里，innerText 会漏掉；判菜单可见性用 textContent
    const sideText = () => cdp.eval('document.querySelector(".el-menu")?.textContent.replace(/\\s+/g," ") || ""');
    const adminSide = await sideText();
    log('admin portal sidebar shows admin menus', adminSide.includes('注册审核') && adminSide.includes('邀请码') && adminSide.includes('模型与额度'), adminSide.slice(0, 220));
    log('admin portal sidebar hides teaching/student menus',
      !adminSide.includes('课程管理') && !adminSide.includes('题库管理') && !adminSide.includes('我的练习'), adminSide.slice(0, 220));

    await cdp.eval(clickText('button', '切换到教学管理端'));
    await cdp.waitFor('document.body.innerText.includes("已发布的题目集")', 20000, 'switch to teacher portal');
    const switched = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('superadmin can switch to 教学管理 portal', switched.includes('教学管理') && switched.includes('已发布的题目集'), switched.slice(0, 200));
    const teacherSide = await sideText();
    log('teacher portal sidebar shows teaching menus',
      teacherSide.includes('课程管理') && teacherSide.includes('作业考试') && teacherSide.includes('成绩管理'), teacherSide.slice(0, 220));
    log('teacher portal sidebar hides admin/student menus',
      !teacherSide.includes('注册审核') && !teacherSide.includes('我的练习') && !teacherSide.includes('平台管理'), teacherSide.slice(0, 220));
    await cdp.shot('portal-admin-switch');

    // 超管只有 admin/teacher 两端（/scj/portal/my 的真实归属），切回去要回到管理端菜单
    await cdp.eval(clickText('button', '切换到平台管理端'));
    await cdp.waitFor('document.body.innerText.includes("平台管理") && document.body.innerText.includes("评测资源")', 20000, 'switch back to admin portal');
    const backSide = await sideText();
    log('portal cycle returns to admin with admin menus', backSide.includes('注册审核') && !backSide.includes('我的练习'), backSide.slice(0, 220));
    // 端选择按账号记住：刷新后仍是平台管理
    await cdp.send('Page.reload', { ignoreCache: false });
    // reload 后旧执行上下文还会应答一次 eval，先等导航换页再断言，否则读到的是刷新前的 DOM
    await sleep(3000);
    await cdp.waitFor('document.body.innerText.includes("平台管理")', 30000, 'portal restored after reload');
    // 刷新后侧栏是异步拼的，且可能先短暂渲染又重算；等到管理端菜单真正出现再取一次快照
    const afterReload = await cdp.waitFor(
      '(() => { const t = document.querySelector(".el-menu")?.textContent.replace(/\\s+/g," ") || ""; return t.includes("注册审核") ? t : ""; })()',
      30000,
      'admin menus after reload'
    );
    log('portal choice survives reload', afterReload.includes('注册审核') && !afterReload.includes('我的练习'), afterReload.slice(0, 220));

    // ---------- R2：院系管理员审核队列 / 邀请码 / 公开申请页 ----------
    await login(cdp, 'orgadmin01', 'OrgAdmin@123');
    await cdp.waitFor('document.body.innerText.includes("注册审核")', 20000, 'org admin sidebar');
    const orgNav = await cdp.eval('document.body.innerText.replace(/\\s+/g," ")');
    log('org admin sidebar reaches R2 menus', orgNav.includes('注册审核') && orgNav.includes('邀请码'), orgNav.slice(0, 200));

    await cdp.nav('/scj/application');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'audit queue rows');
    const auditRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('audit queue lists pending applicant', auditRows.some((r) => r.includes(fixture.applyUser)), auditRows.slice(0, 3));
    await cdp.shot('admin-audit-queue');

    await cdp.nav('/scj/invite');
    await cdp.waitFor('document.querySelectorAll(".el-table__body tr").length > 0', 30000, 'invite rows');
    const inviteRows = await cdp.eval('[...document.querySelectorAll(".el-table__body tr")].map(r=>r.innerText.replace(/\\s+/g," ").trim())');
    log('invite page lists issued code', inviteRows.some((r) => r.includes(fixture.inviteCode)), inviteRows.slice(0, 3));
    await cdp.shot('admin-invite');

    // 公开申请页：验证码必须是可解码的 PNG（曾因缺 data:image 前缀显示破图）
    // 同时断言 URL 仍在 /scj/apply——登录页也有「教师注册申请」链接，只看文本会误判通过
    await cdp.nav('/login');
    await cdp.eval('localStorage.clear(); sessionStorage.clear(); true');
    await cdp.nav('/scj/apply');
    await cdp.waitFor('location.pathname === "/scj/apply" && document.body.innerText.includes("教师注册申请")', 20000, 'apply page');
    await cdp.waitFor('!![...document.querySelectorAll("img")].find(x=>(x.src||"").startsWith("data:image/png;base64,"))', 20000, 'apply captcha img');
    const cap = await cdp.eval('(()=>{const i=[...document.querySelectorAll("img")].find(x=>(x.src||"").startsWith("data:image/png;base64,"));return {path:location.pathname,w:i?i.naturalWidth:0,h:i?i.naturalHeight:0,src:i?i.src.slice(0,26):""};})()');
    log('public apply page renders captcha image', cap.path === '/scj/apply' && cap.w > 0 && cap.h > 0, cap);
    await cdp.shot('public-apply');

    const passed = results.filter((r) => r.ok).length;
    console.log(`UI RESULT: ${passed}/${results.length} passed`);
  } finally {
    try { if (edge) edge.kill(); } catch {}
  }
}

main().catch((e) => {
  console.error('UI E2E FAILED:', e.message);
  process.exit(1);
});
