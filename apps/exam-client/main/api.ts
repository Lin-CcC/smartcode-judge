import { CLIENT_ID, TENANT_ID } from './config.js';

export class ApiError extends Error {
  constructor(
    public code: number,
    message: string
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

type R<T> = { code: number; msg?: string; data: T };

export type EntryStartBody = {
  activityId: number;
  deviceId: string;
  clientVersion: string;
  osVersion: string;
  consentVersion: string;
};

export function createApi(baseUrl: string, fetchImpl: typeof fetch = fetch) {
  async function call<T>(
    path: string,
    init: RequestInit & { token?: string; clientToken?: string } = {}
  ): Promise<T> {
    const headers: Record<string, string> = { 'Content-Type': 'application/json', clientid: CLIENT_ID };
    if (init.token) headers.Authorization = `Bearer ${init.token}`;
    if (init.clientToken) headers['X-SCJ-Client-Token'] = init.clientToken;
    let res: Response;
    try {
      res = await fetchImpl(baseUrl + path, { ...init, headers, signal: AbortSignal.timeout(8000) });
    } catch {
      throw new ApiError(0, '网络不可用，请检查网络或联系监考');
    }
    let body: R<T>;
    try {
      body = (await res.json()) as R<T>;
    } catch {
      throw new ApiError(res.status, '服务返回异常，请联系监考');
    }
    if (body.code !== 200) throw new ApiError(body.code, body.msg || '操作失败');
    return body.data;
  }

  return {
    async login(p: { username: string; password: string }): Promise<string> {
      const d = await call<{ access_token: string }>('/auth/login', {
        method: 'POST',
        body: JSON.stringify({
          clientId: CLIENT_ID,
          grantType: 'password',
          tenantId: TENANT_ID,
          ...p
        })
      });
      if (!d || typeof d.access_token !== 'string' || !d.access_token) {
        throw new ApiError(500, '登录返回异常，请联系监考');
      }
      return d.access_token;
    },

    start: (b: EntryStartBody, token: string) =>
      call<Record<string, unknown>>('/scj/proctor/client/entry/start', {
        method: 'POST',
        body: JSON.stringify(b),
        token
      }),

    myActivities: (token: string) =>
      call<Array<{ id: number; title: string; kind: string; startAt?: string; endAt?: string; status?: string }>>(
        '/scj/activity/my',
        { token }
      ),

    refreshQr: (entryTicket: string, token: string) =>
      call<{ qrToken: string; qrExpiresAt: number }>('/scj/proctor/client/entry/refresh-qr', {
        method: 'POST',
        body: JSON.stringify({ entryTicket }),
        token
      }),

    entryStatus: (entryTicket: string, token: string) =>
      call<Record<string, unknown>>(
        `/scj/proctor/client/entry/status?entryTicket=${encodeURIComponent(entryTicket)}`,
        { token }
      ),

    entryPassword: (entryTicket: string, password: string, token: string) =>
      call<Record<string, unknown>>('/scj/proctor/client/entry/password', {
        method: 'POST',
        body: JSON.stringify({ entryTicket, password }),
        token
      }),

    heartbeat: (b: object, clientToken: string, token?: string) =>
      call<Record<string, unknown>>('/scj/proctor/client/heartbeat', {
        method: 'POST',
        body: JSON.stringify(b),
        clientToken,
        token
      }),

    report: (events: object[], clientToken: string, token?: string) =>
      call<{ accepted: number; suppressed: number }>('/scj/proctor/client/report', {
        method: 'POST',
        body: JSON.stringify({ events }),
        clientToken,
        token
      }),

    end: (reason: 'submit' | 'close' | 'crash', clientToken: string, token?: string) =>
      call<Record<string, unknown>>('/scj/proctor/client/end', {
        method: 'POST',
        body: JSON.stringify({ reason }),
        clientToken,
        token
      }),

    async rules(version?: string, token?: string): Promise<{ data: Record<string, unknown>; serverTime: number }> {
      const headers: Record<string, string> = { clientid: CLIENT_ID };
      if (token) headers.Authorization = `Bearer ${token}`;
      let res: Response;
      try {
        res = await fetchImpl(
          `${baseUrl}/scj/proctor/client/rules${version ? `?version=${encodeURIComponent(version)}` : ''}`,
          { headers, signal: AbortSignal.timeout(8000) }
        );
      } catch {
        throw new ApiError(0, '网络不可用，请检查网络或联系监考');
      }
      const body = (await res.json()) as R<Record<string, unknown>>;
      if (body.code !== 200) throw new ApiError(body.code, body.msg || '操作失败');
      const header = res.headers.get('date');
      const parsed = header ? Date.parse(header) : NaN;
      return { data: body.data ?? {}, serverTime: Number.isFinite(parsed) ? parsed : Date.now() };
    }
  };
}

export type Api = ReturnType<typeof createApi>;
