import request from '@/utils/request';
import { AxiosPromise } from 'axios';

export interface JudgeResourceAlert {
  level: string;
  code: string;
  message: string;
}

export interface JudgeResourceQueue {
  key: string;
  label: string;
  depth: number;
  alert: boolean;
}

export interface JudgeResources {
  status: 'online' | 'offline' | 'missing';
  heartbeatAgeSeconds?: number;
  worker?: { pid?: number; host?: string; startedAt?: string };
  queues: JudgeResourceQueue[];
  staleSelftests: number;
  alerts: JudgeResourceAlert[];
  thresholds: { offlineSeconds: number; queueDepth: number; staleSeconds: number };
}

export function adminJudgeResources(): AxiosPromise<JudgeResources> {
  return request({ url: '/scj/admin/judge/resources', method: 'get' });
}
