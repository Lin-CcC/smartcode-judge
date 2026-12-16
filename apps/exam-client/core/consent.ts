export const CONSENT_VERSION = '2026-10-29-v1';

export const CONSENT_TITLE = '正式考试客户端监考说明';

export const CONSENT_TEXT = [
  '本场考试将启用作答客户端监考。客户端在考试期间仅采集并上报以下信息：进程名称、前台窗口类别、是否全屏、显示器数量、远程桌面/虚拟机检测结果、客户端版本、系统版本、设备实例标识、心跳与事件时间。',
  '客户端不会采集屏幕画面、摄像头、麦克风、键盘输入、剪贴板内容、文件内容、浏览历史或网络流量内容；不会读取你的源码或答卷正文；不会仅凭自动信号扣分、判作弊或修改成绩。',
  '采集的信息仅用于本场考试监考与事后追溯，保留 1 年；仅任课教师、授权监考和平台管理员可访问。你可以在考后申请查询本人记录。',
  '考试期间请保持客户端运行，不得关闭、登出或切换到其他程序。如遇设备或网络故障，请立即举手联系监考。点击“同意并继续”表示你已阅读并理解上述内容。'
] as const;

export function consentSatisfied(stored: string | null | undefined): boolean {
  return stored === CONSENT_VERSION;
}
