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
          <el-select v-model="activityId" placeholder="选择活动" style="width: 260px" @change="load">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="warning" :disabled="!activityId" @click="handleRecompute">重建成绩</el-button>
          <el-button icon="Refresh" :disabled="!activityId" @click="load">刷新</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <template v-if="ov">
      <el-row :gutter="10">
        <el-col v-for="card in cards" :key="card.label" :span="4">
          <el-card shadow="hover" class="stat-card">
            <div class="stat-value">{{ card.value }}</div>
            <div class="stat-label">{{ card.label }}</div>
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="hover" class="mt10">
        <template #header>
          <span>{{ ov.title }}</span>
          <el-tag class="ml10" size="small">{{ kindText(ov.kind) }}</el-tag>
          <el-tag class="ml5" size="small" :type="statusType(ov.status)">{{ statusText(ov.status) }}</el-tag>
          <span class="ml10 text-muted">{{ ov.startAt }} ~ {{ ov.endAt }} ｜ 班级：{{ ov.className || '-' }}</span>
        </template>
        <el-table border size="small" :data="ov.scoreBuckets">
          <el-table-column label="分数段（得分率）" prop="label" width="200" />
          <el-table-column label="人数" prop="count" width="100" />
          <el-table-column label="占比" min-width="320">
            <template #default="scope">
              <el-progress :percentage="pct(scope.row.count)" :stroke-width="12" />
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="hover" class="mt10">
        <template #header>题目分析</template>
        <el-table border :data="ov.problems">
          <el-table-column label="题号" width="80">
            <template #default="scope">{{ scope.row.sortNo || scope.$index + 1 }}</template>
          </el-table-column>
          <el-table-column label="标题" prop="title" min-width="200" />
          <el-table-column label="分值" prop="score" width="90" />
          <el-table-column label="提交数" prop="submitCount" width="90" />
          <el-table-column label="通过提交" prop="acceptCount" width="100" />
          <el-table-column label="提交人数" prop="submitUsers" width="100" />
          <el-table-column label="通过人数" prop="acceptUsers" width="100" />
          <el-table-column label="通过率" width="160">
            <template #default="scope">
              <el-progress :percentage="toPct(scope.row.passRate)" :stroke-width="12" />
            </template>
          </el-table-column>
          <el-table-column label="平均得分" prop="avgScore" width="110" />
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="scope">
              <el-button link type="primary" @click="toSubmissions(scope.row.problemId)">提交记录</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>
    <el-empty v-else description="请选择活动查看概览" />
  </div>
</template>

<script setup name="ScjActivityOverview" lang="ts">
import { listActivity } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { activityOverview, recomputeActivity } from '@/api/scj/stats';
import { ScjActivity, ScjActivityOverview as Overview, ScjCourse } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const router = useRouter();
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const ov = ref<Overview | null>(null);
const loading = ref(false);

const cards = computed(() => {
  const o = ov.value;
  if (!o) return [];
  return [
    { label: '应考人数', value: o.memberCount },
    { label: '开始作答', value: o.startedCount },
    { label: '已交卷', value: o.submittedCount },
    { label: '提交总数', value: o.submissionCount },
    { label: '平均分', value: Number(o.avgScore).toFixed(2) },
    { label: '及格率(%)', value: Number(o.passRate).toFixed(1) }
  ];
});

const kindText = (k?: string) => ({ practice: '练习', homework: '作业', exam: '考试' } as Record<string, string>)[k || ''] || k || '';
const statusText = (s?: string) => ({ draft: '草稿', published: '进行中', closed: '已关闭' } as Record<string, string>)[s || ''] || s || '';
const statusType = (s?: string) => (s === 'published' ? 'success' : s === 'closed' ? 'info' : 'warning');
const toPct = (v?: number) => Math.min(100, Math.max(0, Number(v || 0)));
const pct = (count: number) => (ov.value && ov.value.gradedCount ? Math.round((count / ov.value.gradedCount) * 100) : 0);

async function onCourseChange(id: number) {
  activityId.value = undefined;
  ov.value = null;
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function load() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const res = await activityOverview(activityId.value);
    ov.value = res.data;
  } finally {
    loading.value = false;
  }
}

async function handleRecompute() {
  await proxy?.$modal.confirm('将按当前提交事实重算全班成绩，确认重建？');
  const res = await recomputeActivity(activityId.value as number);
  proxy?.$modal.msgSuccess(`已重算 ${res.data} 名考生成绩`);
  load();
}

function toSubmissions(problemId: number) {
  router.push({ path: '/scj/submission', query: { activityId: activityId.value, problemId } });
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  const qActivity = route.query.activityId ? String(route.query.activityId) : undefined;
  if (qActivity) {
    const all: any = await listActivity({ pageSize: 200 });
    activities.value = all.rows;
    const target = activities.value.find((a) => String(a.id) === qActivity);
    courseId.value = target?.courseId as any;
    activityId.value = qActivity as any;
    await load();
    return;
  }
  if (courses.value.length) {
    courseId.value = courses.value[0].id;
    await onCourseChange(courseId.value as number);
    if (activities.value.length) {
      activityId.value = activities.value[0].id;
      await load();
    }
  }
});
</script>

<style scoped>
.stat-card {
  text-align: center;
}
.stat-value {
  font-size: 22px;
  font-weight: 600;
}
.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
}
.text-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
