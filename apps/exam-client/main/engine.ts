import { CONSENT_VERSION, consentSatisfied } from '../core/consent.js';
import { CLOCK_SKEW_LIMIT_MS } from './config.js';
import type { ProbeSnapshot } from '../probes/index.js';
import type { Api } from './api.js';

const HEX64 = /^[0-9a-f]{64}$/;
const CLIENT_TOKEN = /^[0-9a-f]{48}$/i;

export type SelfCheckItem = { key: string; label: string; ok: boolean; detail: string };
export type SelfCheckResult = { ok: boolean; items: SelfCheckItem[] };

export function evaluateSelfCheck(snap: ProbeSnapshot, serverTime: number, now: number): SelfCheckResult {
  const skew = serverTime - now;
  const items: SelfCheckItem[] = [
    { key: 'os', label: '操作系统', ok: snap.osVersion !== 'unknown', detail: snap.osVersion },
    {
      key: 'clock',
      label: '本机时间',
      ok: Math.abs(skew) <= CLOCK_SKEW_LIMIT_MS,
      detail: `与服务器偏差 ${skew} ms`
    },
    {
      key: 'monitor',
      label: '显示器',
      ok: snap.monitorCount === 1,
      detail: `${snap.monitorCount} 台（多屏会记入监考提示）`
    },
    {
      key: 'vm',
      label: '运行环境',
      ok: !snap.vmSuspect,
      detail: snap.vmSuspect ? '疑似虚拟机（仅提示，不作处置）' : '正常'
    }
  ];
  // 只有「系统可识别」与「时钟可信」阻断入场；显示器/虚拟机按 spec 仅提示，不处置。
  const blocking = items.filter((i) => i.key === 'os' || i.key === 'clock');
  return { ok: blocking.every((i) => i.ok), items };
}

export type EntryTicket = {
  entryTicket: string;
  activityId: number;
  qrToken: string;
  qrExpiresAt: number;
  seatNo: string;
  ticketNo: string;
  entryModes: string[];
  activityTitle: string;
  sessionStartAt: number | null;
  sessionEndAt: number | null;
  serverTime: number;
};

export type Authorized = {
  status: 'authorized';
  clientToken: string;
  sessionStartAt: number | null;
  sessionEndAt: number | null;
  serverTime: number;
};
export type EntryStatus = {
  status: string;
  message: string;
  clientToken?: string;
  sessionStartAt: number | null;
  sessionEndAt: number | null;
  serverTime: number;
};

function num(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

export class EntryEngine {
  constructor(
    private api: Api,
    private clientVersion: string
  ) {}

  async start(
    activityId: number,
    snap: ProbeSnapshot,
    consent: string | null,
    ctx: { deviceId: string; accessToken: string }
  ): Promise<EntryTicket> {
    if (!consentSatisfied(consent)) throw new Error('请先阅读并同意监考说明');
    if (!HEX64.test(ctx.deviceId)) throw new Error('设备标识异常，请重启客户端');
    const data = await this.api.start(
      {
        activityId,
        deviceId: ctx.deviceId,
        clientVersion: this.clientVersion,
        osVersion: snap.osVersion,
        consentVersion: CONSENT_VERSION
      },
      ctx.accessToken
    );
    const entryTicket = String(data.entryTicket ?? '');
    if (!/^[0-9a-f]{32}$/i.test(entryTicket)) throw new Error('入场票据异常，请联系监考');
    return {
      entryTicket,
      activityId: num(data.activityId) ?? 0,
      qrToken: String(data.qrToken ?? ''),
      qrExpiresAt: Number(data.qrExpiresAt ?? 0),
      seatNo: String(data.seatNo ?? ''),
      ticketNo: String(data.ticketNo ?? ''),
      entryModes: (data.entryModes as string[] | undefined) ?? ['qr', 'password'],
      activityTitle: String(data.activityTitle ?? ''),
      sessionStartAt: num(data.sessionStartAt),
      sessionEndAt: num(data.sessionEndAt),
      serverTime: num(data.serverTime) ?? Date.now()
    };
  }

  async poll(entryTicket: string, accessToken: string): Promise<EntryStatus> {
    const d = await this.api.entryStatus(entryTicket, accessToken);
    const status = String(d.status ?? 'pending');
    const base: EntryStatus = {
      status,
      message: String(d.message ?? ''),
      sessionStartAt: num(d.sessionStartAt),
      sessionEndAt: num(d.sessionEndAt),
      serverTime: num(d.serverTime) ?? Date.now()
    };
    if (status !== 'authorized') return base;
    return { ...base, clientToken: authorized(d).clientToken };
  }

  async submitPassword(entryTicket: string, password: string, accessToken: string): Promise<Authorized> {
    const d = await this.api.entryPassword(entryTicket, password, accessToken);
    const token = authorized(d).clientToken;
    return {
      status: 'authorized',
      clientToken: token,
      sessionStartAt: num(d.sessionStartAt),
      sessionEndAt: num(d.sessionEndAt),
      serverTime: num(d.serverTime) ?? Date.now()
    };
  }
}

function authorized(d: Record<string, unknown>): { status: 'authorized'; clientToken: string } {
  if (typeof d.clientToken !== 'string' || !CLIENT_TOKEN.test(d.clientToken)) {
    throw new Error('授权返回异常，请联系监考');
  }
  return { status: 'authorized', clientToken: d.clientToken };
}
