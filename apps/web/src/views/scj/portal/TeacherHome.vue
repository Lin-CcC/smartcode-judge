<template>
  <el-row :gutter="10">
    <el-col v-for="card in cards" :key="card.label" :span="6">
      <el-card shadow="hover" class="stat-card" @click="router.push(card.path)">
        <div class="stat-value">{{ card.value }}</div>
        <div class="stat-label">{{ card.label }}</div>
      </el-card>
    </el-col>
  </el-row>

  <el-row :gutter="10" class="mt10">
    <el-col :span="14">
      <el-card shadow="hover">
        <template #header>
          <div class="card-head">
            <span>已发布的题目集</span>
            <el-button link type="primary" @click="router.push('/scj/activity')">全部作业与考试</el-button>
          </div>
        </template>
        <el-table v-loading="loading" border :data="activities">
          <el-table-column label="标题" prop="title" min-width="170" show-overflow-tooltip />
          <el-table-column label="类型" width="80">
            <template #default="scope">{{ kindText(scope.row.kind) }}</template>
          </el-table-column>
          <el-table-column label="起止时间" min-width="240">
            <template #default="scope">{{ scope.row.startAt }} ~ {{ scope.row.endAt }}</template>
          </el-table-column>
          <el-table-column label="操作" width="130">
            <template #default="scope">
              <el-button link type="primary" @click.stop="go('/scj/activity-overview', scope.row)">概览</el-button>
              <el-button link type="primary" @click.stop="go('/scj/ranking', scope.row)">排名</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!loading && !activities.length" description="还没有发布中的题目集，去「作业考试」发布一个" />
      </el-card>
    </el-col>

    <el-col :span="10">
      <el-card shadow="hover">
        <template #header>
          <div class="card-head">
            <span>最近提交</span>
            <el-button link type="primary" @click="router.push('/scj/submission')">全部提交</el-button>
          </div>
        </template>
        <el-table v-loading="loading" border :data="submissions">
          <el-table-column label="题目" prop="problemTitle" min-width="120" show-overflow-tooltip />
          <el-table-column label="考生" width="80">
            <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
          </el-table-column>
          <el-table-column label="判定" width="80">
            <template #default="scope">
              <el-tag size="small" :type="verdictType(scope.row.verdict)">{{ scope.row.verdict || scope.row.status }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!loading && !submissions.length" description="暂无提交" />
      </el-card>
    </el-col>
  </el-row>
</template>

<script setup name="TeacherHome" lang="ts">
import { listActivity } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { listProblem } from '@/api/scj/problem';
import { listActivitySubmissions } from '@/api/scj/submission';
import { ScjActivity, ScjSubmissionRow } from '@/api/scj/types';

const router = useRouter();

const loading = ref(true);
const activities = ref<ScjActivity[]>([]);
const submissions = ref<ScjSubmissionRow[]>([]);
const counters = reactive({ courses: 0, problems: 0, activities: 0 });

const cards = computed(() => [
  { label: '我的课程', value: counters.courses, path: '/scj/course' },
  { label: '题库题目', value: counters.problems, path: '/scj/problem' },
  { label: '作业与考试', value: counters.activities, path: '/scj/activity' },
  { label: '已发布中', value: activities.value.length, path: '/scj/activity' }
]);

const KIND_LABELS: Record<string, string> = { practice: '练习', homework: '作业', exam: '考试' };
const kindText = (k?: string) => KIND_LABELS[k || ''] || k || '';
const verdictType = (v?: string) => {
  if (v === 'AC') return 'success';
  if (!v) return 'info';
  if (v === 'PE' || v === 'CE') return 'info';
  if (v === 'TLE' || v === 'MLE' || v === 'OLE') return 'warning';
  return 'danger';
};
const go = (path: string, row: ScjActivity) => router.push({ path, query: { activityId: row.id } });

onMounted(async () => {
  loading.value = true;
  try {
    const [courseRes, problemRes, activityRes, recentRes] = await Promise.all([
      myCourses(),
      listProblem({ pageNum: 1, pageSize: 1 }),
      listActivity({ pageNum: 1, pageSize: 1 }),
      listActivity({ status: 'published', pageNum: 1, pageSize: 5 })
    ]);
    counters.courses = (courseRes.data || []).length;
    counters.problems = (problemRes as any).total;
    counters.activities = (activityRes as any).total;
    activities.value = (recentRes as any).rows || [];
    if (activities.value.length) {
      const res: any = await listActivitySubmissions(activities.value[0].id as number, { pageNum: 1, pageSize: 6 });
      submissions.value = res.rows || [];
    }
  } finally {
    loading.value = false;
  }
});
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
</style>
