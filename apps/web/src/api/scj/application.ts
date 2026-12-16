import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface ScjApplication {
  id: number | string;
  applyNo: string;
  userName: string;
  nickName: string;
  staffNo: string;
  phonenumber?: string;
  email?: string;
  deptId?: number | string | null;
  titleInfo?: string;
  inviteCodeId?: number | string | null;
  status: string;
  reviewerId?: number | string | null;
  reviewTime?: string;
  reviewNote?: string;
  userId?: number | string | null;
  createTime?: string;
}

export function listApplications(query: any): AxiosPromise<{ rows: ScjApplication[]; total: number }> {
  return request({ url: '/scj/application/list', method: 'get', params: query });
}

export function pendingCount(): AxiosPromise<number> {
  return request({ url: '/scj/application/pending-count', method: 'get' });
}

export function approveApplication(id: number | string): AxiosPromise<number> {
  return request({ url: '/scj/application/' + id + '/approve', method: 'post' });
}

export function rejectApplication(id: number | string, note: string) {
  return request({ url: '/scj/application/' + id + '/reject', method: 'post', data: { note } });
}

export interface BatchReviewResult {
  id: number | string;
  ok: boolean;
  message?: string;
  userId?: number | string;
}

export function batchApplications(data: { ids: (number | string)[]; action: 'approve' | 'reject'; note?: string }): AxiosPromise<BatchReviewResult[]> {
  return request({ url: '/scj/application/batch', method: 'post', data });
}
