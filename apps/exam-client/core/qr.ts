export const QR_TTL_MS = 60_000;
export const QR_REFRESH_MS = 45_000;

/**
 * Client-side QR rotation: the server token lives 60s, we ask for a new one at 45s
 * so the displayed code is never close to expiry when a proctor scans it.
 */
export class QrRotation {
  private expiresAt: number;
  private refreshed = false;

  constructor(expiresAt: number) {
    this.expiresAt = expiresAt;
  }

  reset(expiresAt: number): void {
    this.expiresAt = expiresAt;
    this.refreshed = false;
  }

  tick(now: number): 'none' | 'refresh' | 'expired' {
    if (now >= this.expiresAt) return 'expired';
    if (!this.refreshed && now >= this.expiresAt - (QR_TTL_MS - QR_REFRESH_MS)) {
      this.refreshed = true;
      return 'refresh';
    }
    return 'none';
  }
}
