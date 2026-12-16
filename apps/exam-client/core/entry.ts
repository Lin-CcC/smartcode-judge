export const POLL_MS = 2000;

export function resolvePollDelay(status: string): number | null {
  return status === 'pending' ? POLL_MS : null;
}

export function canRefreshQr(status: string): boolean {
  return status === 'pending';
}

export function entryErrorText(status: string, message: string): string {
  if (message) return message;
  if (status === 'rejected') return '监考已拒绝入场，请联系监考';
  if (status === 'expired') return '二维码已过期，请刷新';
  if (status === 'ended') return '本场客户端会话已结束，请重新入场';
  return '入场未完成，请稍后重试';
}
