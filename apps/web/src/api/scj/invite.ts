import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface ScjInviteCode {
  id: number | string;
  code: string;
  roleKey: string;
  deptId?: number | string | null;
  maxUses: number;
  usedCount: number;
  validUntil?: string;
  status: string;
  creatorId?: number | string;
  remark?: string;
  createTime?: string;
}

export interface InviteCodeForm {
  code?: string;
  roleKey?: string;
  deptId?: number | string | null;
  maxUses?: number;
  validUntil?: string;
  remark?: string;
}

export function listInviteCodes(query: any): AxiosPromise<{ rows: ScjInviteCode[]; total: number }> {
  return request({ url: '/scj/invite-code/list', method: 'get', params: query });
}

export function createInviteCode(data: InviteCodeForm): AxiosPromise<ScjInviteCode> {
  return request({ url: '/scj/invite-code', method: 'post', data });
}

export function revokeInviteCode(id: number | string) {
  return request({ url: '/scj/invite-code/' + id + '/revoke', method: 'post' });
}
