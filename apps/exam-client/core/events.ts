import type { RuleCategory, RuleMatch } from './rules.js';

export const MAX_BATCH = 20;
export const MAX_MATCHED_RULES = 20;

export type ClientEventType =
  | 'client_app'
  | 'client_remote'
  | 'client_vm'
  | 'client_tamper'
  | 'client_focus'
  | 'client_multi_display'
  | 'client_offline';

export type ClientEvent = {
  type: ClientEventType;
  ruleId: string;
  processName: string;
  category: RuleCategory;
  occurredAt: number;
  count: number;
};

const TYPES = new Set<string>([
  'client_app',
  'client_remote',
  'client_vm',
  'client_tamper',
  'client_focus',
  'client_multi_display',
  'client_offline'
]);
const CATS = new Set<string>(['browser', 'chat', 'remote', 'devtool', 'vm', 'system']);

/** Drops every field outside the privacy whitelist (window titles, paths, clipboard never leave). */
export function sanitizeEvent(input: unknown): ClientEvent | null {
  if (!input || typeof input !== 'object') return null;
  const v = input as Record<string, unknown>;
  if (typeof v.type !== 'string' || !TYPES.has(v.type)) return null;
  if (typeof v.ruleId !== 'string' || !v.ruleId) return null;
  if (typeof v.processName !== 'string') return null;
  if (typeof v.category !== 'string' || !CATS.has(v.category)) return null;
  if (typeof v.occurredAt !== 'number' || !Number.isFinite(v.occurredAt)) return null;
  const rawCount = typeof v.count === 'number' && Number.isFinite(v.count) ? Math.floor(v.count) : 1;
  return {
    type: v.type as ClientEventType,
    ruleId: v.ruleId.slice(0, 64),
    processName: v.processName.slice(0, 64),
    category: v.category as RuleCategory,
    occurredAt: v.occurredAt,
    count: Math.min(999, Math.max(1, rawCount))
  };
}

export class EventBuffer {
  private items: ClientEvent[] = [];

  push(events: ClientEvent[]): void {
    this.items.push(...events);
  }

  size(): number {
    return this.items.length;
  }

  clear(): void {
    this.items = [];
  }

  take(max = MAX_BATCH): ClientEvent[] {
    return this.items.splice(0, max);
  }
}

export function buildHeartbeat(state: {
  seq: number;
  fullscreen: boolean;
  monitorCount: number;
  foregroundCategory: 'exam' | 'other';
  clockSkewMs: number;
  matches: RuleMatch[];
}) {
  return {
    seq: state.seq,
    fullscreen: state.fullscreen,
    monitorCount: state.monitorCount,
    foregroundCategory: state.foregroundCategory,
    clockSkewMs: state.clockSkewMs,
    matchedRules: state.matches.slice(0, MAX_MATCHED_RULES).map((m) => ({
      ruleId: m.ruleId,
      processName: m.processName,
      category: m.category
    }))
  };
}
