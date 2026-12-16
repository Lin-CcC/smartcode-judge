import request from '@/utils/request';
import { AxiosPromise } from 'axios';
import { downloadCsv } from '@/api/scj/export';

export interface AdminActivitySummary {
  activityId: number;
  title: string;
  kind?: string;
  status?: string;
  classId?: number;
  className?: string;
  startAt?: string;
  endAt?: string;
  memberCount?: number;
  startedCount?: number;
  submittedCount?: number;
  totalScore?: number;
  avgScore?: number;
  passRate?: number;
}

export interface AdminActivityOverview {
  activityId: number;
  title: string;
  className?: string;
  memberCount?: number;
  startedCount?: number;
  submittedCount?: number;
  totalScore?: number;
  avgScore?: number;
  passRate?: number;
}

export interface AdminPaperItem {
  problemId: number;
  title?: string;
  answeredCount?: number;
  avgScore?: number;
  difficulty?: number;
  discrimination?: number;
}

export interface AdminPaper {
  activityId: number;
  title: string;
  studentCount?: number;
  avgScore?: number;
  passRate?: number;
  items?: AdminPaperItem[];
}

export interface AdminRankingRow {
  rank: number;
  userId: number;
  nickName?: string;
  score: number;
  problems?: Array<{ problemId: number; title?: string; score?: number; maxScore?: number }>;
}

export function listAdminStats(pageNum = 1, pageSize = 20): AxiosPromise<{ rows: AdminActivitySummary[]; total: number }> {
  return request({ url: '/scj/admin/stats/activities', method: 'get', params: { pageNum, pageSize } });
}

export function exportAdminStats() {
  return downloadCsv('/scj/admin/stats/activities/export', 'admin-stats.csv');
}

export function adminOverview(activityId: number): AxiosPromise<AdminActivityOverview> {
  return request({ url: `/scj/admin/stats/activity/${activityId}/overview`, method: 'get' });
}

export function adminRanking(activityId: number): AxiosPromise<AdminRankingRow[]> {
  return request({ url: `/scj/admin/stats/activity/${activityId}/ranking`, method: 'get' });
}

export function adminPaper(activityId: number): AxiosPromise<AdminPaper> {
  return request({ url: `/scj/admin/stats/activity/${activityId}/paper`, method: 'get' });
}
