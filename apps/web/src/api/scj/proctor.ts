import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjExamIncident, ScjProctorRow } from './types';

export function proctorBoard(activityId: number | string): AxiosPromise<ScjProctorRow[]> {
  return request({ url: '/scj/proctor/board', method: 'get', params: { activityId } });
}

export function proctorIncidents(activityId: number | string, status?: string): AxiosPromise<ScjExamIncident[]> {
  return request({ url: '/scj/proctor/incidents', method: 'get', params: { activityId, status } });
}

export function handleIncident(id: number | string) {
  return request({ url: '/scj/proctor/incident/' + id + '/handle', method: 'post' });
}

export function heartbeat(activityId: number | string) {
  return request({ url: '/scj/proctor/heartbeat', method: 'post', data: { activityId } });
}

export function reportEvent(data: { activityId: number | string; type: string; detail?: string }) {
  return request({ url: '/scj/proctor/report', method: 'post', data });
}

export function myProctorState(activityId: number | string): AxiosPromise<any> {
  return request({ url: '/scj/proctor/my', method: 'get', params: { activityId } });
}
