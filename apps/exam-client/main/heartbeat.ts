export type LoopStatus = 'idle' | 'running' | 'degraded';

export type HeartbeatDeps = {
  intervalMs?: number;
  tick: () => Promise<void>;
  onStatus?: (s: LoopStatus) => void;
  onError?: (e: unknown) => void;
};

/**
 * 25s heartbeat loop. Two consecutive failures surface as "degraded" (UI banner) while
 * retries continue; a single success restores "running".
 */
export class HeartbeatLoop {
  private timer: ReturnType<typeof setInterval> | null = null;
  private failures = 0;
  private state: LoopStatus = 'idle';
  private readonly intervalMs: number;

  constructor(private deps: HeartbeatDeps) {
    this.intervalMs = deps.intervalMs ?? 25_000;
  }

  start(): void {
    if (this.timer) return;
    this.setState('running');
    this.timer = setInterval(() => void this.runOnce(), this.intervalMs);
  }

  stop(): void {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
    this.failures = 0;
    this.setState('idle');
  }

  status(): LoopStatus {
    return this.state;
  }

  async runOnce(): Promise<void> {
    try {
      await this.deps.tick();
      this.failures = 0;
      this.setState('running');
    } catch (e) {
      this.failures += 1;
      if (this.failures >= 2) this.setState('degraded');
      this.deps.onError?.(e);
    }
  }

  private setState(s: LoopStatus): void {
    if (this.state === s) return;
    this.state = s;
    this.deps.onStatus?.(s);
  }
}
