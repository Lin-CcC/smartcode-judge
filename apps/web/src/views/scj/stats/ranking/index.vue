<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true">
        <el-form-item label="课程">
          <el-select v-model="courseId" placeholder="选择课程" style="width: 220px" @change="onCourseChange">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="活动">
          <el-select v-model="activityId" placeholder="选择活动" style="width: 240px" @change="loadRanking">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="考生">
          <el-input v-model="userFilter" placeholder="昵称/用户ID 过滤" clearable style="width: 180px" />
        </el-form-item>
        <el-form-item>
          <el-button icon="Refresh" :disabled="!activityId" @click="loadRanking">刷新</el-button>
          <el-button type="warning" :disabled="!activityId" @click="handleRecompute">重建排名</el-button>
          <el-button type="primary" :disabled="!rows.length" @click="exportCsv">导出 CSV</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="hover">
      <el-table v-loading="loading" border :data="filtered">
        <el-table-column label="排名" prop="rank" width="70" fixed />
        <el-table-column label="考生" min-width="160" fixed>
          <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
        </el-table-column>
        <el-table-column label="用户ID" prop="userId" width="190" />
        <el-table-column label="总分" width="100" sortable :sort-method="(a: any, b: any) => Number(a.score) - Number(b.score)">
          <template #default="scope">
            <b>{{ Number(scope.row.score).toFixed(2) }}</b>
          </template>
        </el-table-column>
        <el-table-column v-for="(col, idx) in problemCols" :key="col.problemId" :label="`第${idx + 1}题`" width="120">
          <template #header>
            <el-tooltip :content="col.title" placement="top">
              <span>第{{ idx + 1 }}题<span class="text-muted">/{{ col.maxScore }}</span></span>
            </el-tooltip>
          </template>
          <template #default="scope">
            <span :class="cellClass(itemOf(scope.row, col.problemId))">
              {{ cellText(itemOf(scope.row, col.problemId)) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag size="small" :type="statusType(scope.row.status)">{{ statusText(scope.row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="开始时间" prop="startedAt" width="170" />
        <el-table-column label="交卷时间" prop="submittedAt" width="170" />
      </el-table>
      <el-empty v-if="!activityId" description="请选择活动查看排名" />
    </el-card>
  </div>
</template>

<script setup name="ScjRanking" lang="ts">
import { listActivity } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { activityRanking, recomputeActivity } from '@/api/scj/stats';
import { ScjActivity, ScjCourse, ScjRankingItem, ScjRankingRow } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const rows = ref<ScjRankingRow[]>([]);
const userFilter = ref('');
const loading = ref(false);

const problemCols = computed<ScjRankingItem[]>(() => (rows.value.length ? rows.value[0].problems : []));

const filtered = computed(() => {
  const key = userFilter.value.trim().toLowerCase();
  if (!key) return rows.value;
  return rows.value.filter((r) => String(r.nickName || '').toLowerCase().includes(key) || String(r.userId).includes(key));
});

const itemOf = (row: ScjRankingRow, problemId: number) => row.problems.find((p) => p.problemId === problemId);
const cellText = (item?: ScjRankingItem) => (item ? `${Number(item.score).toFixed(0)}/${Number(item.maxScore ?? 0).toFixed(0)}` : '-');
const cellClass = (item?: ScjRankingItem) => {
  if (!item) return '';
  if (item.verdict === 'AC') return 'cell-ac';
  if (Number(item.score) > 0) return 'cell-partial';
  return 'cell-zero';
};
const statusText = (s?: string) => ({ in_progress: '作答中', submitted: '已交卷', graded: '已评分' } as Record<string, string>)[s || ''] || '未开始';
const statusType = (s?: string) => (s === 'in_progress' ? 'warning' : s ? 'success' : 'info');

async function onCourseChange(id: number) {
  activityId.value = undefined;
  rows.value = [];
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function loadRanking() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const res = await activityRanking(activityId.value);
    rows.value = res.data;
  } finally {
    loading.value = false;
  }
}

async function handleRecompute() {
  await proxy?.$modal.confirm('将按当前提交事实重算全班成绩与排名，确认重建？');
  const res = await recomputeActivity(activityId.value as number);
  proxy?.$modal.msgSuccess(`已重算 ${res.data} 名考生成绩`);
  loadRanking();
}

function exportCsv() {
  const header = ['排名', '考生', '用户ID', '总分', ...problemCols.value.map((_, i) => `第${i + 1}题`), '状态', '交卷时间'];
  const lines = [header.join(',')];
  for (const row of rows.value) {
    const cells = [
      row.rank,
      `"${(row.nickName || '').replace(/"/g, '""')}"`,
      row.userId,
      Number(row.score).toFixed(2),
      ...problemCols.value.map((col) => {
        const item = itemOf(row, col.problemId);
        return item ? Number(item.score).toFixed(2) : '0';
      }),
      statusText(row.status),
      row.submittedAt || ''
    ];
    lines.push(cells.join(','));
  }
  const blob = new Blob(['\ufeff' + lines.join('\n')], { type: 'text/csv;charset=utf-8' });
  const link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = `ranking-${activityId.value}.csv`;
  link.click();
  URL.revokeObjectURL(link.href);
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  const qActivity = route.query.activityId ? String(route.query.activityId) : undefined;
  if (qActivity) {
    const all: any = await listActivity({ pageSize: 200 });
    activities.value = all.rows;
    courseId.value = activities.value.find((a) => String(a.id) === qActivity)?.courseId as any;
    activityId.value = qActivity as any;
    await loadRanking();
    return;
  }
  if (courses.value.length) {
    courseId.value = courses.value[0].id;
    await onCourseChange(courseId.value as number);
    if (activities.value.length) {
      activityId.value = activities.value[0].id;
      await loadRanking();
    }
  }
});
</script>

<style scoped>
.text-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cell-ac {
  color: var(--el-color-success);
  font-weight: 600;
}
.cell-partial {
  color: var(--el-color-warning);
}
.cell-zero {
  color: var(--el-text-color-secondary);
}
</style>
