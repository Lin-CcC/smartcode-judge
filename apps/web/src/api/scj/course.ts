import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjClassMember, ScjClazz, ScjCourse } from './types';

export function listCourse(query: any): AxiosPromise<ScjCourse[]> {
  return request({ url: '/scj/course/list', method: 'get', params: query });
}

export function myCourses(): AxiosPromise<ScjCourse[]> {
  return request({ url: '/scj/course/my', method: 'get' });
}

export function getCourse(id: number | string): AxiosPromise<ScjCourse> {
  return request({ url: '/scj/course/' + id, method: 'get' });
}

export function addCourse(data: ScjCourse) {
  return request({ url: '/scj/course', method: 'post', data });
}

export function updateCourse(data: ScjCourse) {
  return request({ url: '/scj/course', method: 'put', data });
}

export function delCourse(id: number | string) {
  return request({ url: '/scj/course/' + id, method: 'delete' });
}

export function listClasses(courseId: number | string): AxiosPromise<ScjClazz[]> {
  return request({ url: '/scj/class/list', method: 'get', params: { courseId } });
}

export function addClass(data: ScjClazz) {
  return request({ url: '/scj/class', method: 'post', data });
}

export function joinClass(joinCode: string) {
  return request({ url: '/scj/class/join', method: 'post', data: { joinCode } });
}

export function listMembers(classId: number | string): AxiosPromise<ScjClassMember[]> {
  return request({ url: '/scj/class/' + classId + '/members', method: 'get' });
}

export function addMembers(classId: number | string, data: { userIds: (number | string)[]; role?: string }) {
  return request({ url: '/scj/class/' + classId + '/members', method: 'post', data });
}
