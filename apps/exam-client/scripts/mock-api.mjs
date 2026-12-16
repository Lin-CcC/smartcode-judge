/**
 * 假后端：只实现 P1 客户端需要的登录、入场、心跳、上报、结束与规则接口。
 * 用于单测与界面联调，不连接数据库。
 */
import { createServer } from 'node:http';

const TOKEN = 'tok';
const CLIENT_TOKEN = 'c'.repeat(48);
const TICKET = 'a'.repeat(32);
const QR = 'b'.repeat(32);
// 开考时间设在假后端启动后 20 秒，方便联调等待室倒计时与到点自动进入
const SESSION_START = Date.now() + 20_000;
const SESSION_END = Date.now() + 3_600_000;
let authorized = false;

function send(res, body, status = 200) {
  const payload = JSON.stringify(body);
  res.writeHead(status, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(payload) });
  res.end(payload);
}

const server = createServer(async (req, res) => {
  const chunks = [];
  for await (const c of req) chunks.push(c);
  const raw = Buffer.concat(chunks).toString('utf8');
  const body = raw ? JSON.parse(raw) : {};
  const url = new URL(req.url, 'http://127.0.0.1');
  const path = url.pathname;

  if (path === '/auth/login' && req.method === 'POST') {
    return send(res, { code: 200, data: { access_token: TOKEN } });
  }
  if (path === '/scj/proctor/client/rules') {
    return send(res, {
      code: 200,
      data: { version: '2026-10-29.1', updatedAt: Date.now(), signature: '', rules: [] }
    });
  }
  if (path === '/scj/activity/my') {
    return send(res, {
      code: 200,
      data: [
        {
          id: 148,
          title: '软件工程期中考试（模拟）',
          kind: 'exam',
          startAt: new Date(SESSION_START).toISOString(),
          endAt: new Date(SESSION_END).toISOString(),
          status: 'published'
        }
      ]
    });
  }
  if (path === '/scj/proctor/client/entry/start') {
    return send(res, {
      code: 200,
      data: {
        entryTicket: TICKET,
        qrToken: QR,
        qrExpiresAt: Date.now() + 60000,
        status: 'pending',
        entryModes: ['qr', 'password'],
        sessionId: 45,
        seatNo: 'A01',
        ticketNo: 'T-45-001',
        studentName: '测试学生',
        activityTitle: '软件工程期中考试（模拟）',
        sessionStartAt: SESSION_START,
        sessionEndAt: SESSION_END,
        serverTime: Date.now()
      }
    });
  }
  if (path === '/scj/proctor/client/entry/refresh-qr') {
    return send(res, { code: 200, data: { qrToken: QR, qrExpiresAt: Date.now() + 60000 } });
  }
  if (path === '/scj/proctor/client/entry/status') {
    return send(res, {
      code: 200,
      data: authorized
        ? {
            status: 'authorized',
            clientToken: CLIENT_TOKEN,
            sessionId: 45,
            sessionStartAt: SESSION_START,
            sessionEndAt: SESSION_END,
            serverTime: Date.now()
          }
        : { status: 'pending', sessionStartAt: SESSION_START, sessionEndAt: SESSION_END, serverTime: Date.now() }
    });
  }
  if (path === '/scj/proctor/client/entry/password') {
    if (String(body.password ?? '').trim().toUpperCase() === 'ABCD2345') {
      authorized = true;
      return send(res, {
        code: 200,
        data: {
          status: 'authorized',
          clientToken: CLIENT_TOKEN,
          sessionId: 45,
          sessionStartAt: SESSION_START,
          sessionEndAt: SESSION_END,
          serverTime: Date.now()
        }
      });
    }
    return send(res, { code: 500, msg: '密码错误，剩余 4 次' });
  }
  if (path === '/scj/proctor/client/heartbeat') {
    return send(res, { code: 200, data: { serverTime: Date.now(), rulesVersion: '2026-10-29.1', command: 'none', message: '' } });
  }
  if (path === '/scj/proctor/client/report') {
    const n = Array.isArray(body.events) ? body.events.length : 0;
    return send(res, { code: 200, data: { accepted: n, suppressed: 0 } });
  }
  if (path === '/scj/proctor/client/end') {
    authorized = false;
    return send(res, { code: 200, data: { status: 'ended' } });
  }
  send(res, { code: 404, msg: 'not found' }, 404);
});

server.listen(0, '127.0.0.1', () => {
  console.log('LISTEN ' + server.address().port);
});
