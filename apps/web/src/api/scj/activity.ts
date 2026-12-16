import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjActivity, ScjActivityProblem, ScjAttempt } from './types';

export function listActivity(query: any): AxiosPromise<ScjActivity[]> {
  return request({ url: '/scj/activity/list', method: 'get', params: query });
}

export function myActivities(): AxiosPromise<ScjActivity[]> {
  return request({ url: '/scj/activity/my', method: 'get' });
}

export function getActivity(id: number | string): AxiosPromise<ScjActivity> {
  return request({ url: '/scj/activity/' + id, method: 'get' });
}

export function listActivityProblems(id: number | string): AxiosPromise<ScjActivityProblem[]> {
  return request({ url: '/scj/activity/' + id + '/problems', method: 'get' });
}

/** 某题在本活动下的有效语言集：判据在服务端，前端不自己算交集 */
export function allowedLanguages(activityId: number | string, problemId: number | string): AxiosPromise<string[]> {
  return request({ url: '/scj/activity/' + activityId + '/problems/' + problemId + '/languages', method: 'get' });
}

export function addActivity(data: ScjActivity) {
  return request({ url: '/scj/activity', method: 'post', data });
}

export function updateActivity(data: ScjActivity) {
  return request({ url: '/scj/activity', method: 'put', data });
}

export function publishActivity(id: number | string) {
  return request({ url: '/scj/activity/' + id + '/publish', method: 'post' });
}

export function closeActivity(id: number | string) {
  return request({ url: '/scj/activity/' + id + '/close', method: 'post' });
}

export function delActivity(id: number | string) {
  return request({ url: '/scj/activity/' + id, method: 'delete' });
}

export function startActivity(id: number | string): AxiosPromise<ScjAttempt> {
  return request({ url: '/scj/activity/' + id + '/start', method: 'post' });
}

export function myAttempt(id: number | string): AxiosPromise<ScjAttempt> {
  return request({ url: '/scj/activity/' + id + '/my-attempt', method: 'get' });
}

export function submitAttempt(attemptId: number | string): AxiosPromise<ScjAttempt> {
  return request({ url: '/scj/activity/attempt/' + attemptId + '/submit', method: 'post' });
}
