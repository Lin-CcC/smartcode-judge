import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjAnswer } from './types';

export function saveAnswer(data: { attemptId: number | string; problemId: number | string; payload: string }): AxiosPromise<ScjAnswer> {
  return request({ url: '/scj/answer', method: 'post', data });
}

export function myAnswers(attemptId: number | string): AxiosPromise<ScjAnswer[]> {
  return request({ url: '/scj/answer/my', method: 'get', params: { attemptId } });
}

export function reviewAnswers(activityId: number | string, problemId?: number | string): AxiosPromise<ScjAnswer[]> {
  return request({ url: '/scj/answer/review', method: 'get', params: { activityId, problemId } });
}
