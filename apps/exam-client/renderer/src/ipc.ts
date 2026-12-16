export type Envelope<T = unknown> = { ok: boolean; data?: T; error?: string };

export type SelfCheckItem = { key: string; label: string; ok: boolean; detail: string };

export type Activity = { id: number; title: string; startAt: string; endAt: string; status: string };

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

export type WaitingInfo = {
  activityId: number | null;
  activityTitle: string;
  sessionStartAt: number | null;
  sessionEndAt: number | null;
  seatNo: string;
  ticketNo: string;
  serverOffsetMs: number;
};

export type ConsentInfo = { version: string; title: string; paragraphs: string[] };

declare global {
  interface Window {
    scj: {
      invoke: <T = unknown>(channel: string, payload?: unknown) => Promise<Envelope<T>>;
      onOverlay: (cb: (data: { processNames: string[] }) => void) => () => void;
      onWorkspaceClosed: (cb: () => void) => () => void;
    };
    scjOverlay: {
      onUpdate: (cb: (data: { processNames: string[] }) => void) => () => void;
    };
  }
}

export {};
