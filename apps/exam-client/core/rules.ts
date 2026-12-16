export type RuleCategory = 'browser' | 'chat' | 'remote' | 'devtool' | 'vm' | 'system';

export type Rule = {
  ruleId: string;
  processName: string;
  category: RuleCategory;
  action: 'flag' | 'block';
};

export type ProcLike = { name: string; pid: number; parentPid?: number };

export type RuleMatch = {
  ruleId: string;
  processName: string;
  category: RuleCategory;
  pid: number;
};

const CATEGORIES = new Set<string>(['browser', 'chat', 'remote', 'devtool', 'vm', 'system']);

/**
 * Matches process snapshots against server rules. One match per ruleId (lowest pid wins),
 * case-insensitive exe names, and the client's own process tree is never reported.
 */
export function matchRules(
  rules: Rule[],
  procs: ProcLike[],
  opts: { selfNames?: string[]; selfPids?: number[] } = {}
): RuleMatch[] {
  const selfNames = new Set((opts.selfNames ?? []).map((n) => n.toLowerCase()));
  const selfPids = new Set(opts.selfPids ?? []);
  for (const p of procs) {
    if (p.parentPid !== undefined && selfPids.has(p.parentPid)) selfPids.add(p.pid);
  }

  const byName = new Map<string, ProcLike>();
  for (const p of procs) {
    if (selfPids.has(p.pid) || selfNames.has(p.name.toLowerCase())) continue;
    const key = p.name.toLowerCase();
    const prev = byName.get(key);
    if (!prev || p.pid < prev.pid) byName.set(key, p);
  }

  const seen = new Set<string>();
  const out: RuleMatch[] = [];
  for (const r of rules) {
    if (!r.ruleId || !CATEGORIES.has(r.category) || seen.has(r.ruleId)) continue;
    const hit = byName.get(r.processName.toLowerCase());
    if (!hit) continue;
    seen.add(r.ruleId);
    out.push({ ruleId: r.ruleId, processName: hit.name, category: r.category, pid: hit.pid });
  }
  return out;
}
