import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjActivityOverview, ScjPaperAnalysis, ScjProblemStat, ScjRankingRow } from './types';

export function activityOverview(activityId: number | string): AxiosPromise<ScjActivityOverview> {
  return request({ url: '/scj/stats/activity/' + activityId + '/overview', method: 'get' });
}

export function activityRanking(activityId: number | string): AxiosPromise<ScjRankingRow[]> {
  return request({ url: '/scj/stats/activity/' + activityId + '/ranking', method: 'get' });
}

export function recomputeActivity(activityId: number | string): AxiosPromise<number> {
  return request({ url: '/scj/stats/activity/' + activityId + '/recompute', method: 'post' });
}

export function problemStats(ids: Array<number | string>): AxiosPromise<ScjProblemStat[]> {
  return request({ url: '/scj/stats/problem', method: 'get', params: { ids: ids.join(',') } });
}

export function paperAnalysis(activityId: number | string): AxiosPromise<ScjPaperAnalysis> {
  return request({ url: '/scj/stats/activity/' + activityId + '/paper', method: 'get' });
}
