<template>
  <div class="p-2">
    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="6">
            <el-select v-model="activityId" placeholder="全部活动" clearable style="width: 240px" @change="getList">
              <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
            </el-select>
          </el-col>
          <el-col :span="1.5"><el-button icon="Refresh" @click="getList">刷新</el-button></el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="list">
        <el-table-column label="提交号" prop="id" width="90" />
        <el-table-column label="提交时间" prop="createTime" width="170" />
        <el-table-column label="题目" prop="problemTitle" min-width="180" />
        <el-table-column label="语言" width="90">
          <template #default="scope">{{ langText(scope.row.language) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag size="small" :type="statusType(scope.row.status)">{{ statusText(scope.row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="判定" width="90">
          <template #default="scope">
            <el-tag size="small" :type="verdictType(scope.row.verdict)">{{ scope.row.verdict || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="得分" width="120">
          <template #default="scope">{{ fmt(scope.row.score) }} / {{ fmt(scope.row.maxScore) }}</template>
        </el-table-column>
        <el-table-column label="用时" width="90">
          <template #default="scope">{{ scope.row.timeMs ?? '-' }} ms</template>
        </el-table-column>
        <el-table-column label="内存" width="100">
          <template #default="scope">{{ kbToMb(scope.row.memoryKb) }} MB</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="scope">
            <el-button link type="primary" @click="openDetail(scope.row.id)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
      <el-empty v-if="!list.length && !loading" description="暂无提交记录" />
    </el-card>

    <submission-detail ref="detailRef" />
  </div>
</template>

<script setup name="ScjMySubmission" lang="ts">
import { myActivities } from '@/api/scj/activity';
import { mySubmissions } from '@/api/scj/submission';
import { ScjActivity, ScjSubmissionRow } from '@/api/scj/types';
import SubmissionDetail from '../../components/submission-detail.vue';

const activities = ref<ScjActivity[]>([]);
const list = ref<ScjSubmissionRow[]>([]);
const activityId = ref<number | undefined>(undefined);
const total = ref(0);
const loading = ref(false);
const detailRef = ref();
const queryParams = reactive({ pageNum: 1, pageSize: 10 });

const langText = (l: string) => ({ c: 'C', cpp: 'C++', python: 'Python', java: 'Java' } as Record<string, string>)[l] || l;
const fmt = (v?: number) => (v === undefined || v === null ? '-' : Number(v).toFixed(2));
const kbToMb = (kb?: number) => (kb === undefined || kb === null ? '-' : (kb / 1024).toFixed(1));
const statusText = (s: string) => ({ queued: '排队中', judging: '评测中', finished: '已完成', failed: '失败' } as Record<string, string>)[s] || s;
const statusType = (s: string) => (s === 'finished' ? 'success' : s === 'failed' ? 'danger' : 'warning');
const verdictType = (v?: string) => {
  if (v === 'AC') return 'success';
  if (!v) return 'info';
  if (v === 'PE' || v === 'CE') return 'info';
  if (v === 'TLE' || v === 'MLE' || v === 'OLE') return 'warning';
  return 'danger';
};

async function getList() {
  loading.value = true;
  try {
    const res: any = await mySubmissions({
      activityId: activityId.value,
      pageNum: queryParams.pageNum,
      pageSize: queryParams.pageSize
    });
    list.value = res.rows;
    total.value = res.total;
  } finally {
    loading.value = false;
  }
}

function openDetail(id: number) {
  detailRef.value?.open(id);
}

onMounted(async () => {
  const res = await myActivities();
  activities.value = res.data;
  getList();
});
</script>
