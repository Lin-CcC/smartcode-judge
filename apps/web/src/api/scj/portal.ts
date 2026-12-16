import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface PortalInfo {
  /** 可进入的端，小写 student|teacher|admin，已按 ADMIN > TEACHER > STUDENT 排序 */
  portals: string[];
  /** 默认落地端；无任何端时为 null */
  defaultPortal?: string | null;
  nickname?: string;
}

export function myPortals(): AxiosPromise<PortalInfo> {
  return request({ url: '/scj/portal/my', method: 'get' });
}
