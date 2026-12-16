import { saveAs } from 'file-saver';
import { ElMessage } from 'element-plus';
import { blobValidate } from '@/utils/ruoyi';
import service from '@/utils/request';

/**
 * GET 下载（后端导出接口为 GET，框架的 download() 只支持 POST）。
 * 未登录/无权限时后端返回 JSON，必须识别出来提示，不能把它当 CSV 存盘。
 */
export async function downloadCsv(url: string, filename: string) {
  const resp: any = await service.get(url, { responseType: 'blob' });
  if (!blobValidate(resp)) {
    const text = await resp.text();
    let message = '导出失败，请检查权限或稍后重试';
    try {
      const body = JSON.parse(text);
      message = body.msg || message;
    } catch {
      // 非 JSON 错误体，保留默认提示
    }
    ElMessage.error(message);
    throw new Error(message);
  }
  saveAs(new Blob([resp], { type: 'text/csv;charset=utf-8' }), filename);
}
