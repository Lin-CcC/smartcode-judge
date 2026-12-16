<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true">
        <el-form-item label="活动">
          <el-select v-model="activityId" placeholder="选择考试/练习" style="width: 260px" @change="refresh">
            <el-option v-for="a in activities" :key="a.id" :label="`${a.title}（${kindText(a.kind)}）`" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-switch v-model="auto" active-text="自动刷新(5s)" />
        </el-form-item>
        <el-form-item>
          <el-button icon="Refresh" :disabled="!activityId" @click="refresh">刷新</el-button>
          <el-button v-hasPermi="['scj:activity:edit']" type="warning" :disabled="!activityId" @click="autoSubmit">超时强制交卷</el-button>
        </el-form-item>
        <el-form-item>
          <el-tag type="danger" v-if="alertCount">预警 {{ alertCount }} 人</el-tag>
          <el-tag type="success" v-else>暂无预警</el-tag>
          <el-tag class="ml10" type="info">应考 {{ rows.length }}</el-tag>
          <el-tag class="ml10" :type="checkedInCount === rows.length && rows.length ? 'success' : 'warning'">
            已签到 {{ checkedInCount }}
          </el-tag>
          <el-tag class="ml10" type="info">在线 {{ onlineCount }}</el-tag>
          <el-tag class="ml10" type="danger" v-if="notStartedCount">未开考 {{ notStartedCount }}</el-tag>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="hover">
      <el-table v-loading="loading" border :data="rows">
        <el-table-column label="座位" prop="seatNo" width="80" />
        <el-table-column label="考生" min-width="120">
          <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
        </el-table-column>
        <el-table-column label="在线" width="90">
          <template #default="scope">
            <el-tag size="small" :type="scope.row.online ? 'success' : 'danger'">{{ scope.row.online ? '在线' : '离线' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="签到" width="160">
          <template #default="scope">{{ scope.row.checkedInAt || '未签到' }}</template>
        </el-table-column>
        <el-table-column label="作答进度" width="120">
          <template #default="scope">{{ scope.row.answered }} / {{ scope.row.total }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="scope">
            <el-tag size="small" :type="statusType(scope.row.status)">{{ statusText(scope.row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="截止时间" prop="deadlineAt" width="160" />
        <el-table-column label="预警" min-width="260">
          <template #default="scope">
            <el-tag v-for="a in scope.row.alerts" :key="a" size="small" type="danger" class="mr5">{{ a }}</el-tag>
            <span v-if="!scope.row.alerts.length" class="text-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="scope">
            <el-button
              v-hasPermi="['scj:activity:edit']"
              link
              type="primary"
              :disabled="!!scope.row.checkedInAt || !sessionId"
              @click="checkInFor(scope.row)"
            >
              {{ scope.row.checkedInAt ? '已签到' : '代签到' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!activityId" description="选择活动查看监考看板" />
    </el-card>

    <el-card shadow="hover" class="mt10">
      <template #header>异常事件（待处理 {{ openIncidents.length }}）</template>
      <el-table border :data="openIncidents">
        <el-table-column label="时间" prop="createTime" width="170" />
        <el-table-column label="考生" prop="nickName" width="140" />
        <el-table-column label="类型" prop="type" width="130" />
        <el-table-column label="级别" width="90">
          <template #default="scope">
            <el-tag size="small" :type="scope.row.level === 'critical' ? 'danger' : scope.row.level === 'warn' ? 'warning' : 'info'">
              {{ scope.row.level }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="详情" prop="detail" min-width="220" />
        <el-table-column label="操作" width="100">
          <template #default="scope">
            <el-button v-hasPermi="['scj:activity:edit']" link type="primary" @click="handle(scope.row)">标记已处理</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!openIncidents.length" description="暂无待处理事件" />
    </el-card>
  </div>
</template>

<script setup name="ScjProctorBoard" lang="ts">
import { listActivity } from '@/api/scj/activity';
import { checkin, listSessions, triggerAutoSubmit } from '@/api/scj/exam';
import { handleIncident, proctorBoard, proctorIncidents } from '@/api/scj/proctor';
import { ScjActivity, ScjExamIncident, ScjProctorRow } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const activities = ref<ScjActivity[]>([]);
const rows = ref<ScjProctorRow[]>([]);
const openIncidents = ref<ScjExamIncident[]>([]);
const activityId = ref<number | undefined>(undefined);
const sessionId = ref<number | undefined>(undefined);
const auto = ref(true);
const loading = ref(false);
let timer: ReturnType<typeof setInterval> | null = null;

const alertCount = computed(() => rows.value.filter((r) => r.alerts.length).length);
const onlineCount = computed(() => rows.value.filter((r) => r.online).length);
const checkedInCount = computed(() => rows.value.filter((r) => r.checkedInAt).length);
const notStartedCount = computed(() => rows.value.filter((r) => r.status === 'not_started').length);
const kindText = (k?: string) => ({ practice: '练习', homework: '作业', exam: '考试' } as Record<string, string>)[k || ''] || k || '';
const statusText = (s?: string) =>
  ({ not_started: '未开考', in_progress: '作答中', submitted: '已交卷', graded: '已评分' } as Record<string, string>)[s || ''] || s || '';
const statusType = (s?: string) => {
  if (s === 'in_progress') return 'warning';
  if (s === 'not_started') return 'info';
  return 'success';
};

async function refresh() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const [board, incidents, sessions] = await Promise.all([
      proctorBoard(activityId.value),
      proctorIncidents(activityId.value, 'open'),
      listSessions(activityId.value)
    ]);
    rows.value = board.data;
    openIncidents.value = incidents.data;
    // 与后端一致：看板名册取最新一场次的座位
    sessionId.value = (sessions.data || []).slice().sort((a, b) => Number(b.id) - Number(a.id))[0]?.id;
  } finally {
    loading.value = false;
  }
}

async function checkInFor(row: ScjProctorRow) {
  await proxy?.$modal.confirm(`确认为座位 ${row.seatNo || ''} 的考生 ${row.nickName || row.userId} 代签到？`);
  await checkin({ sessionId: sessionId.value as number, userId: row.userId });
  proxy?.$modal.msgSuccess('已代签到');
  refresh();
}

async function handle(row: ScjExamIncident) {
  await handleIncident(row.id);
  proxy?.$modal.msgSuccess('已标记处理');
  refresh();
}

async function autoSubmit() {
  await proxy?.$modal.confirm('将对所有超过服务端截止时间仍未交卷的作答执行强制交卷，确认？');
  const res = await triggerAutoSubmit();
  proxy?.$modal.msgSuccess(`已强制交卷 ${res.data} 份`);
  refresh();
}

watch(auto, (on) => {
  if (timer) clearInterval(timer);
  timer = null;
  if (on) timer = setInterval(refresh, 5000);
});

onMounted(async () => {
  // 监考台面向教师，须用教师可见的活动列表（myActivities 只含本人作为成员的教学班，教师为空）
  const res: any = await listActivity({ pageSize: 200 });
  const all: ScjActivity[] = res.rows || [];
  activities.value = all.filter((a) => a.kind === 'exam' && a.status !== 'draft');
  const preferred = activities.value[0]?.id;
  activityId.value = route.query.activityId ? Number(route.query.activityId) : preferred;
  await refresh();
  if (auto.value) timer = setInterval(refresh, 5000);
});

onUnmounted(() => {
  if (timer) clearInterval(timer);
});
</script>

<style scoped>
.text-muted {
  color: var(--el-text-color-secondary);
}
</style>
