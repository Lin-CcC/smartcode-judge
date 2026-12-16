import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { ScjLlmReview } from './types';

export function llmConfig(): AxiosPromise<any> {
  return request({ url: '/scj/llm/config', method: 'get' });
}

export interface LlmReviewBody {
  activityId: number | string;
  problemId: number | string;
  userId?: number | string;
  source?: string;
  modelId?: number | string | null;
  credentialId?: number | string | null;
}

export function reviewOne(data: LlmReviewBody): AxiosPromise<ScjLlmReview> {
  return request({ url: '/scj/llm/review', method: 'post', data });
}

export function batchReview(data: Omit<LlmReviewBody, 'userId'>): AxiosPromise<number> {
  return request({ url: '/scj/llm/review/batch', method: 'post', data });
}

export function listReviews(activityId: number | string, problemId?: number | string): AxiosPromise<ScjLlmReview[]> {
  return request({ url: '/scj/llm/review/list', method: 'get', params: { activityId, problemId } });
}

export function decideReview(data: { reviewId: number | string; decision: string; finalScore?: number; comment?: string }) {
  return request({ url: '/scj/llm/decide', method: 'post', data });
}

// ---------- 模型目录 ----------
export interface ScjLlmModel {
  id?: number;
  code: string;
  displayName: string;
  baseUrl: string;
  protocol?: string;
  networkZone?: string;
  probeStatus?: string;
  probeAt?: string;
  probeLatencyMs?: number;
  probeError?: string;
  defaultForScenes?: string;
  modelName: string;
  priceIn?: number;
  priceOut?: number;
  supportsByok?: string;
  allowStudent?: string;
  maxOutputTokens?: number;
  enabled?: string;
  remark?: string;
  hasPlatformKey?: boolean;
}

export function llmModels(): AxiosPromise<ScjLlmModel[]> {
  return request({ url: '/scj/llm/model/list', method: 'get' });
}

export function llmAdminModels(): AxiosPromise<ScjLlmModel[]> {
  return request({ url: '/scj/llm/model/admin/list', method: 'get' });
}

export function getLlmModel(id: number | string): AxiosPromise<ScjLlmModel> {
  return request({ url: '/scj/llm/model/' + id, method: 'get' });
}

export function createLlmModel(data: ScjLlmModel): AxiosPromise<number> {
  return request({ url: '/scj/llm/model', method: 'post', data });
}

export function updateLlmModel(id: number | string, data: ScjLlmModel): AxiosPromise<void> {
  return request({ url: '/scj/llm/model/' + id, method: 'put', data });
}

export function deleteLlmModel(id: number | string): AxiosPromise<void> {
  return request({ url: '/scj/llm/model/' + id, method: 'delete' });
}

export function probeLlmModel(id: number | string): AxiosPromise<{ status: string; latencyMs?: number; error?: string }> {
  return request({ url: '/scj/llm/model/' + id + '/probe', method: 'post' });
}

export function enableLlmModel(id: number | string): AxiosPromise<void> {
  return request({ url: '/scj/llm/model/' + id + '/enable', method: 'post' });
}

export function disableLlmModel(id: number | string): AxiosPromise<void> {
  return request({ url: '/scj/llm/model/' + id + '/disable', method: 'post' });
}

export function setPlatformKey(id: number | string, apiKey: string): AxiosPromise<void> {
  return request({ url: '/scj/llm/model/' + id + '/key', method: 'post', data: { apiKey } });
}

// ---------- 我的 KEY / 用量 ----------
export interface ScjLlmCredential {
  id?: number;
  modelId: number;
  modelCode?: string;
  modelName?: string;
  label?: string;
  keyTail?: string;
  status?: string;
  lastCheckAt?: string;
  lastError?: string;
}

export function listCredentials(): AxiosPromise<ScjLlmCredential[]> {
  return request({ url: '/scj/llm/credential', method: 'get' });
}

export function createCredential(data: { modelId: number | string; apiKey: string; label?: string }): AxiosPromise<ScjLlmCredential> {
  return request({ url: '/scj/llm/credential', method: 'post', data });
}

export function deleteCredential(id: number | string): AxiosPromise<void> {
  return request({ url: '/scj/llm/credential/' + id, method: 'delete' });
}

export function testCredential(id: number | string): AxiosPromise<ScjLlmCredential> {
  return request({ url: '/scj/llm/credential/' + id + '/test', method: 'post' });
}

export function llmPolicy(): AxiosPromise<{ version: string; scenes: Record<string, boolean> }> {
  return request({ url: '/scj/llm/policy', method: 'get' });
}

export function agreeConsent(scene: string): AxiosPromise<void> {
  return request({ url: '/scj/llm/consent', method: 'post', data: { scene } });
}

export function myLlmQuota(): AxiosPromise<any> {
  return request({ url: '/scj/llm/quota/mine', method: 'get' });
}

// ---------- 管理员额度与全局用量 ----------
export interface ScjLlmQuota {
  id?: number;
  scope?: string;
  scopeId?: number;
  period?: string;
  limitFen?: number;
  remark?: string;
  createTime?: string;
}

export function listQuotas(params?: { userId?: number | string; period?: string }): AxiosPromise<ScjLlmQuota[]> {
  return request({ url: '/scj/llm/admin/quota/list', method: 'get', params });
}

export function saveQuota(data: { userId: number | string; period?: string; limitFen: number }): AxiosPromise<ScjLlmQuota> {
  return request({ url: '/scj/llm/admin/quota', method: 'post', data });
}

export function deleteQuota(id: number | string): AxiosPromise<void> {
  return request({ url: '/scj/llm/admin/quota/' + id, method: 'delete' });
}

export function usageSummary(): AxiosPromise<any[]> {
  return request({ url: '/scj/llm/usage/summary', method: 'get' });
}
