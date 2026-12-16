import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface TeacherApplyForm {
  userName: string;
  nickName: string;
  staffNo: string;
  phonenumber?: string;
  email?: string;
  deptId?: number | string | null;
  titleInfo?: string;
  password: string;
  inviteCode?: string;
  code: string;
  uuid: string;
}

export interface ApplyReceipt {
  applyNo: string;
  status: string;
}

export interface ApplyProgress {
  applyNo: string;
  status: string;
  nickName?: string;
  reviewTime?: string;
  reviewNote?: string;
  activated?: boolean;
}

export function registerConfig(): AxiosPromise<{ enabled: boolean }> {
  return request({ url: '/scj/register/config', method: 'get' });
}

export function registerCaptcha(): AxiosPromise<{ uuid: string; img: string }> {
  return request({ url: '/scj/register/captcha', method: 'get' });
}

export function applyTeacher(data: TeacherApplyForm): AxiosPromise<ApplyReceipt> {
  return request({ url: '/scj/register/teacher', method: 'post', data });
}

export function applyProgress(applyNo: string, staffNoTail: string): AxiosPromise<ApplyProgress> {
  return request({ url: '/scj/register/status', method: 'get', params: { applyNo, staffNoTail } });
}
