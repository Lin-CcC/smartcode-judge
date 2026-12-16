import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjProblem, ScjProblemCase, ScjProblemSolution, ScjSelftestRun } from './types';

export function listProblem(query: any): AxiosPromise<ScjProblem[]> {
  return request({ url: '/scj/problem/list', method: 'get', params: query });
}

export function getProblem(id: number | string): AxiosPromise<ScjProblem> {
  return request({ url: '/scj/problem/' + id, method: 'get' });
}

export function listCases(id: number | string): AxiosPromise<ScjProblemCase[]> {
  return request({ url: '/scj/problem/' + id + '/cases', method: 'get' });
}

export function listSamples(id: number | string): AxiosPromise<ScjProblemCase[]> {
  return request({ url: '/scj/problem/' + id + '/samples', method: 'get' });
}

export function addProblem(data: ScjProblem) {
  return request({ url: '/scj/problem', method: 'post', data });
}

export function updateProblem(data: ScjProblem) {
  return request({ url: '/scj/problem', method: 'put', data });
}

export function publishProblem(id: number | string) {
  return request({ url: '/scj/problem/' + id + '/publish', method: 'post' });
}

export function delProblem(id: number | string) {
  return request({ url: '/scj/problem/' + id, method: 'delete' });
}

export function saveSolution(id: number | string, data: { language: string; sourceCode: string }) {
  return request({ url: '/scj/problem/' + id + '/solution', method: 'post', data });
}

export function listSolutions(id: number | string): AxiosPromise<ScjProblemSolution[]> {
  return request({ url: '/scj/problem/' + id + '/solution', method: 'get' });
}

export function runSelftest(id: number | string, data: { language: string; sourceCode?: string }): AxiosPromise<number> {
  return request({ url: '/scj/problem/' + id + '/selftest', method: 'post', data });
}

export function getLatestSelftest(id: number | string): AxiosPromise<{ run: ScjSelftestRun | null; passed: boolean }> {
  return request({ url: '/scj/problem/' + id + '/selftest/latest', method: 'get' });
}

export function getSelftest(runId: number | string): AxiosPromise<ScjSelftestRun> {
  return request({ url: '/scj/selftest/' + runId, method: 'get' });
}
