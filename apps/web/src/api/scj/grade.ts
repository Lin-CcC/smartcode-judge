import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjGrade } from './types';

export function myGrades(): AxiosPromise<ScjGrade[]> {
  return request({ url: '/scj/grade/my', method: 'get' });
}

export function listGrades(activityId: number | string): AxiosPromise<ScjGrade[]> {
  return request({ url: '/scj/grade/activity/' + activityId, method: 'get' });
}

export function publishGrades(activityId: number | string) {
  return request({ url: '/scj/grade/activity/' + activityId + '/publish', method: 'post' });
}

export function adjustGrade(activityId: number | string, data: { userId: number | string; delta: number; reason: string }) {
  return request({ url: '/scj/grade/activity/' + activityId + '/adjust', method: 'post', data });
}

export function listAdjustments(activityId: number | string, userId?: number | string) {
  return request({ url: '/scj/grade/activity/' + activityId + '/adjustments', method: 'get', params: { userId } });
}
