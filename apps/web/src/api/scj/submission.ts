import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjSubmission, ScjSubmissionCase, ScjSubmissionDetail, ScjSubmissionRow } from './types';

export function addSubmission(data: {
  attemptId: number | string;
  problemId: number | string;
  language: string;
  sourceCode: string;
}): AxiosPromise<number> {
  return request({ url: '/scj/submission', method: 'post', data });
}

export function getSubmission(id: number | string): AxiosPromise<ScjSubmission> {
  return request({ url: '/scj/submission/' + id, method: 'get' });
}

export function listSubmissionCases(id: number | string): AxiosPromise<ScjSubmissionCase[]> {
  return request({ url: '/scj/submission/' + id + '/cases', method: 'get' });
}

export function listSubmissions(attemptId: number | string): AxiosPromise<ScjSubmission[]> {
  return request({ url: '/scj/submission/list', method: 'get', params: { attemptId } });
}

export function getSubmissionDetail(id: number | string): AxiosPromise<ScjSubmissionDetail> {
  return request({ url: '/scj/submission/' + id + '/detail', method: 'get' });
}

export function listActivitySubmissions(activityId: number | string, query: {
  problemId?: number | string;
  userId?: number | string;
  pageNum?: number;
  pageSize?: number;
}): AxiosPromise<ScjSubmissionRow[]> {
  return request({ url: '/scj/submission/activity/' + activityId, method: 'get', params: query });
}

export function mySubmissions(query: { activityId?: number | string; pageNum?: number; pageSize?: number }): AxiosPromise<ScjSubmissionRow[]> {
  return request({ url: '/scj/submission/my', method: 'get', params: query });
}

export function rejudgeSubmission(id: number | string): AxiosPromise<number> {
  return request({ url: '/scj/submission/' + id + '/rejudge', method: 'post' });
}

/** 公开样例自测：只跑 sampleFlag=Y 的用例，不生成提交、不参与评分 */
export function runSample(data: {
  attemptId: number | string;
  problemId: number | string;
  language: string;
  sourceCode: string;
}): AxiosPromise<{ runId: string }> {
  return request({ url: '/scj/submission/sample', method: 'post', data });
}

export interface SampleRunResult {
  status: 'queued' | 'running' | 'finished' | 'failed';
  verdict?: string;
  compileOutput?: string;
  cases?: { caseId?: number; verdict?: string; timeMs?: number; memoryKb?: number; output?: string }[];
}

export function getSampleRun(runId: string): AxiosPromise<SampleRunResult> {
  return request({ url: '/scj/submission/sample/' + runId, method: 'get' });
}
