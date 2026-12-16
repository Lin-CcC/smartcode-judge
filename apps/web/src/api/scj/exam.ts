import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjExamRoom, ScjExamSeat, ScjExamSession } from './types';

export function listRooms(): AxiosPromise<ScjExamRoom[]> {
  return request({ url: '/scj/exam/rooms', method: 'get' });
}

export function addRoom(data: ScjExamRoom): AxiosPromise<ScjExamRoom> {
  return request({ url: '/scj/exam/room', method: 'post', data });
}

export function listSessions(activityId?: number | string): AxiosPromise<ScjExamSession[]> {
  return request({ url: '/scj/exam/sessions', method: 'get', params: { activityId } });
}

export function addSession(data: {
  activityId: number | string;
  /** 多班活动：本场次只面向其中一个教学班；空则用活动主班。 */
  classId?: number;
  roomId: number;
  startAt: string;
  endAt: string;
  durationMin?: number;
}): AxiosPromise<ScjExamSession> {
  return request({ url: '/scj/exam/session', method: 'post', data });
}

export function assignSeats(sessionId: number | string): AxiosPromise<number> {
  return request({ url: '/scj/exam/session/' + sessionId + '/assign-seats', method: 'post' });
}

export function sessionConflicts(sessionId: number | string): AxiosPromise<string[]> {
  return request({ url: '/scj/exam/session/' + sessionId + '/conflicts', method: 'get' });
}

export function publishSession(sessionId: number | string): AxiosPromise<ScjExamSession> {
  return request({ url: '/scj/exam/session/' + sessionId + '/publish', method: 'post' });
}

export function closeSession(sessionId: number | string): AxiosPromise<ScjExamSession> {
  return request({ url: '/scj/exam/session/' + sessionId + '/close', method: 'post' });
}

export function listSeats(sessionId: number | string): AxiosPromise<ScjExamSeat[]> {
  return request({ url: '/scj/exam/session/' + sessionId + '/seats', method: 'get' });
}

export function addInvigilator(sessionId: number | string, data: { userId: number | string; role?: string }) {
  return request({ url: '/scj/exam/session/' + sessionId + '/invigilator', method: 'post', data });
}

export function myExams(): AxiosPromise<any[]> {
  return request({ url: '/scj/exam/my', method: 'get' });
}

export function checkin(data: { sessionId: number | string; ticketNo?: string; userId?: number | string }) {
  return request({ url: '/scj/exam/checkin', method: 'post', data });
}

export function triggerAutoSubmit(): AxiosPromise<number> {
  return request({ url: '/scj/exam/auto-submit/trigger', method: 'post' });
}
