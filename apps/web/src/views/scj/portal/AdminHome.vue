<template>
  <el-card shadow="never" class="scj-admin-stats mb10">
    <div class="admin-card-head">
      <span class="admin-card-title">教学统计</span>
      <div>
        <el-tag size="small" type="success">已开放</el-tag>
        <el-button link type="primary" class="ml8" :loading="exporting" @click="exportAll">导出</el-button>
        <el-button link type="primary" class="ml8" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>
    <p class="admin-card-desc">只展示聚合列（应考 / 已交 / 均分 / 及格率）；题目正文与学生源码不对管理端开放。院系管理员只看到本部门及下级部门创建的题目集。</p>
    <el-table v-loading="loading" :data="rows" size="small" empty-text="暂无活动">
      <el-table-column prop="title" label="题目集" min-width="180" show-overflow-tooltip />
      <el-table-column prop="className" label="教学班" min-width="120" />
      <el-table-column label="类型" width="80">
        <template #default="{ row }">{{ kindText(row.kind) }}</template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="90" />
      <el-table-column prop="memberCount" label="应交" width="70" />
      <el-table-column prop="submittedCount" label="已交" width="70" />
      <el-table-column prop="avgScore" label="均分" width="80" />
      <el-table-column prop="passRate" label="及格率%" width="90" />
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openStats(row)">查看统计</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="pageNum"
      v-model:page-size="pageSize"
      class="mt10"
      layout="total, prev, pager, next"
      :total="total"
      @current-change="load"
    />
  </el-card>

  <el-card shadow="never" class="mb10" v-loading="resourceLoading">
    <div class="admin-card-head">
      <span class="admin-card-title">评测资源</span>
      <div>
        <el-tag size="small" :type="resourceTagType">{{ resourceLabel }}</el-tag>
        <el-button link type="primary" class="ml8" :loading="resourceLoading" @click="loadResources">刷新</el-button>
      </div>
    </div>
    <p class="admin-card-desc">只读：判题 Worker 心跳、队列积压与卡住的自测。重测动作在教师「提交记录」页，管理端拿不到提交句柄。</p>
    <div v-if="resource" class="resource-meta">
      <span v-if="resource.status === 'missing'">尚未收到任何心跳：判题 Worker 可能未启动。</span>
      <span v-else>
        心跳 {{ resource.heartbeatAgeSeconds }} 秒前 ｜ {{ resource.worker?.host || '未知主机' }}
        <template v-if="resource.worker?.pid"> ｜ pid {{ resource.worker.pid }}</template>
      </span>
      <span>卡住自测 {{ resource.staleSelftests }} 条（阈值 {{ Math.round(resource.thresholds.staleSeconds / 60) }} 分钟）</span>
    </div>
    <el-table v-if="resource" :data="resource.queues" size="small" class="mt10">
      <el-table-column prop="label" label="队列" min-width="120" />
      <el-table-column prop="depth" label="积压" width="100" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.alert ? 'warning' : 'success'">{{ row.alert ? '积压' : '正常' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="key" label="Redis 键" min-width="220" />
    </el-table>
    <ul v-if="resource?.alerts.length" class="resource-alerts">
      <li v-for="alert in resource.alerts" :key="alert.code + alert.message">{{ alert.message }}</li>
    </ul>
    <p v-else-if="resource" class="resource-ok">无告警</p>
  </el-card>

  <el-row :gutter="10">
    <el-col v-for="item in items" :key="item.title" :span="12">
      <el-card shadow="never" class="admin-card">
        <div class="admin-card-head">
          <span class="admin-card-title">{{ item.title }}</span>
          <el-tag size="small" :type="item.enabled ? 'success' : 'info'">{{ item.enabled ? '已开放' : '尚未开放' }}</el-tag>
        </div>
        <p class="admin-card-desc">{{ item.desc }}</p>
        <el-button :disabled="!item.enabled" @click="item.route && router.push(item.route)">{{ item.action }}</el-button>
        <div class="admin-card-plan">{{ item.plan }}</div>
      </el-card>
    </el-col>
  </el-row>

  <el-alert
    class="mt10"
    type="info"
    :closable="false"
    show-icon
    title="教学统计、注册审核与评测资源已开放；模型额度随配额接口分批开放，未就绪前不展示任何占位数字。"
  />

  <el-dialog v-model="detail.visible" :title="detail.title" width="780px">
    <div v-if="overview" class="admin-summary">
      <span>应考 {{ overview.memberCount }}</span>
      <span>参加 {{ overview.startedCount }}</span>
      <span>已交 {{ overview.submittedCount }}</span>
      <span>均分 {{ overview.avgScore }}</span>
      <span>及格率 {{ overview.passRate }}%</span>
    </div>
    <h4 class="admin-subtitle">排名</h4>
    <el-table :data="ranking" size="small" max-height="220" empty-text="暂无成绩">
      <el-table-column prop="rank" label="名次" width="70" />
      <el-table-column prop="nickName" label="考生" min-width="120" />
      <el-table-column prop="score" label="总分" width="90" />
    </el-table>
    <h4 class="admin-subtitle">试卷分析</h4>
    <el-table :data="paper?.items || []" size="small" max-height="240" empty-text="暂无作答">
      <el-table-column prop="title" label="题目" min-width="160" show-overflow-tooltip />
      <el-table-column prop="answeredCount" label="作答" width="70" />
      <el-table-column prop="avgScore" label="均分" width="80" />
      <el-table-column prop="difficulty" label="难度系数" width="100" />
      <el-table-column prop="discrimination" label="区分度" width="90" />
    </el-table>
  </el-dialog>
</template>

<script setup name="AdminHome" lang="ts">
import {
  AdminActivitySummary,
  AdminActivityOverview,
  AdminPaper,
  AdminRankingRow,
  adminOverview,
  adminPaper,
  adminRanking,
  exportAdminStats,
  listAdminStats
} from '@/api/scj/adminStats';
import { adminJudgeResources, JudgeResources } from '@/api/scj/adminJudge';

const KIND_LABELS: Record<string, string> = { practice: '练习', homework: '作业', exam: '考试' };
const kindText = (kind?: string) => KIND_LABELS[kind || ''] || kind || '';

const items = [
  {
    title: '用户与注册审核',
    desc: '教师注册申请、邀请码发放、学生账号批量创建与停用。',
    action: '去审核',
    plan: '已开放：注册审核队列、院系邀请码、教师批量建学生',
    route: '/scj/application',
    enabled: true
  },
  {
    title: '模型与额度',
    desc: '大模型目录、平台密钥、院系额度与调用台账。',
    action: '去配置',
    plan: '由 LLM M1 网关计划实现',
    route: '',
    enabled: false
  }
];

const loading = ref(false);
const exporting = ref(false);
const router = useRouter();
const rows = ref<AdminActivitySummary[]>([]);
const total = ref(0);
const pageNum = ref(1);
const pageSize = ref(20);
const detail = ref({ visible: false, title: '' });
const overview = ref<AdminActivityOverview | null>(null);
const ranking = ref<AdminRankingRow[]>([]);
const paper = ref<AdminPaper | null>(null);

const resource = ref<JudgeResources | null>(null);
const resourceLoading = ref(false);
const RESOURCE_LABELS: Record<string, string> = { online: 'Worker 在线', offline: 'Worker 离线', missing: '未上报' };
const resourceLabel = computed(() => RESOURCE_LABELS[resource.value?.status || 'missing'] || '未上报');
const resourceTagType = computed<'success' | 'danger' | 'info'>(() => {
  if (resource.value?.status === 'online') return 'success';
  if (resource.value?.status === 'offline') return 'danger';
  return 'info';
});

async function loadResources() {
  resourceLoading.value = true;
  try {
    const res: any = await adminJudgeResources();
    resource.value = res.data;
  } finally {
    resourceLoading.value = false;
  }
}

async function load() {
  loading.value = true;
  try {
    const res: any = await listAdminStats(pageNum.value, pageSize.value);
    rows.value = res.rows || [];
    total.value = res.total || 0;
  } finally {
    loading.value = false;
  }
}

async function exportAll() {
  exporting.value = true;
  try {
    await exportAdminStats();
  } finally {
    exporting.value = false;
  }
}

async function openStats(row: AdminActivitySummary) {
  detail.value = { visible: true, title: row.title };
  overview.value = null;
  ranking.value = [];
  paper.value = null;
  const [o, r, p] = await Promise.all([adminOverview(row.activityId), adminRanking(row.activityId), adminPaper(row.activityId)]);
  overview.value = o.data;
  ranking.value = r.data || [];
  paper.value = p.data;
}

onMounted(() => {
  load();
  loadResources();
});
</script>

<style scoped>
.admin-card {
  height: 100%;
}
.admin-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.admin-card-title {
  font-size: 15px;
  font-weight: 600;
}
.admin-card-desc {
  margin: 0 0 12px;
  min-height: 44px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.admin-card-plan {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}
.ml8 {
  margin-left: 8px;
}
.admin-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  color: var(--el-text-color-regular);
}
.admin-subtitle {
  margin: 16px 0 8px;
  font-size: 14px;
}
.resource-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.resource-alerts {
  margin: 10px 0 0;
  padding-left: 20px;
  color: var(--el-color-warning);
  font-size: 13px;
  line-height: 1.8;
}
.resource-ok {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--el-color-success);
}
</style>
