import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface ImportRow {
  userName: string;
  nickName: string;
  password?: string;
}

export interface ImportRowResult {
  userName: string;
  ok: boolean;
  userId?: number | string;
  message?: string;
}

export function importStudents(classId: number | string, students: ImportRow[]): AxiosPromise<ImportRowResult[]> {
  return request({ url: '/scj/student/batch-import', method: 'post', data: { classId, students } });
}
