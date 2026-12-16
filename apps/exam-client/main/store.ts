import { createHash } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';

export type ClientState = {
  deviceId: string;
  consentVersion: string | null;
  accessToken: string | null;
  clientToken: string | null;
  entryTicket: string | null;
  /** 等待室需要的信息：重启客户端后仍能显示同一场考试与开考倒计时 */
  activityId: number | null;
  activityTitle: string | null;
  sessionStartAt: number | null;
  sessionEndAt: number | null;
  seatNo: string | null;
  ticketNo: string | null;
  /** 服务端时间快照：用来推算时钟偏移，不持久化任何答题内容 */
  serverTime: number | null;
  serverTimeAt: number | null;
};

const EMPTY: ClientState = {
  deviceId: '',
  consentVersion: null,
  accessToken: null,
  clientToken: null,
  entryTicket: null,
  activityId: null,
  activityTitle: null,
  sessionStartAt: null,
  sessionEndAt: null,
  seatNo: null,
  ticketNo: null,
  serverTime: null,
  serverTimeAt: null
};

const HEX64 = /^[0-9a-f]{64}$/;

/** Stable install-instance identity: SHA-256 of 32 random bytes, no hardware identifiers. */
export function ensureDeviceId(existing: string | null, randomBytes: (n: number) => Buffer): string {
  if (existing && HEX64.test(existing)) return existing;
  return createHash('sha256').update(randomBytes(32)).digest('hex');
}

export function loadState(file: string): ClientState {
  try {
    const parsed = JSON.parse(readFileSync(file, 'utf8')) as Partial<ClientState>;
    return { ...EMPTY, ...parsed, deviceId: parsed.deviceId ?? '' };
  } catch {
    return { ...EMPTY };
  }
}

export function saveState(file: string, state: ClientState): void {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, JSON.stringify(state, null, 2), { encoding: 'utf8' });
}

/** Log-safe view: tokens never appear, only their lengths. */
export function redact(state: ClientState): Record<string, unknown> {
  const len = (v: string | null) => (v ? `len=${v.length}` : 'none');
  return {
    deviceId: state.deviceId ? `${state.deviceId.slice(0, 8)}…` : 'none',
    consentVersion: state.consentVersion,
    accessToken: len(state.accessToken),
    clientToken: len(state.clientToken),
    entryTicket: len(state.entryTicket),
    activityId: state.activityId
  };
}
