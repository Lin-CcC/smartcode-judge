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
            <span>进行中的题目集</span>
            <el-button link type="primary" @click="router.push('/scj/my-activity')">全部题目集</el-button>
          </div>
        </template>
        <el-table v-loading="loading" border :data="running" @row-click="openActivity">
          <el-table-column label="标题" prop="title" min-width="180" show-overflow-tooltip />
          <el-table-column label="阶段" width="90">
            <template #default="scope">
              <el-tag size="small" :type="phaseType(scope.row.phase)">{{ phaseText(scope.row.phase) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="题数" width="70">
            <template #default="scope">{{ scope.row.problemCount ?? 0 }}</template>
          </el-table-column>
          <el-table-column label="起止时间" min-width="240">
            <template #default="scope">{{ scope.row.startAt }} ~ {{ scope.row.endAt }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!loading && !running.length" description="暂无进行中的题目集，去「我的练习」查看未开始的活动" />
      </el-card>
    </el-col>

    <el-col :span="10">
      <el-card shadow="hover">
        <template #header>
          <div class="card-head">
            <span>我的最近提交</span>
            <el-button link type="primary" @click="router.push('/scj/my-submission')">全部提交</el-button>
          </div>
        </template>
        <el-table v-loading="loading" border :data="submissions">
          <el-table-column label="题目" prop="problemTitle" min-width="120" show-overflow-tooltip />
          <el-table-column label="判定" width="80">
            <template #default="scope">
              <el-tag size="small" :type="verdictType(scope.row.verdict)">{{ scope.row.verdict || scope.row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="得分" width="90">
            <template #default="scope">{{ fmt(scope.row.score) }} / {{ fmt(scope.row.maxScore) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!loading && !submissions.length" description="暂无提交" />
      </el-card>

      <el-card shadow="hover" class="mt10">
        <template #header>
          <div class="card-head">
            <span>我的成绩</span>
            <el-button link type="primary" @click="router.push('/scj/my-grade')">全部成绩</el-button>
          </div>
        </template>
        <el-table border :data="recentGrades">
          <el-table-column label="题目集" min-width="140">
            <template #default="scope">{{ titleOf(scope.row.activityId) }}</template>
          </el-table-column>
          <el-table-column label="成绩" prop="score" width="90" />
        </el-table>
        <el-empty v-if="!grades.length" description="成绩尚未发布" />
      </el-card>
    </el-col>
  </el-row>
</template>

<script setup name="StudentHome" lang="ts">
import { myActivities } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { myGrades } from '@/api/scj/grade';
import { mySubmissions } from '@/api/scj/submission';
import { ScjActivity, ScjGrade, ScjSubmissionRow } from '@/api/scj/types';

const router = useRouter();

const loading = ref(true);
const activities = ref<ScjActivity[]>([]);
const submissions = ref<ScjSubmissionRow[]>([]);
const grades = ref<ScjGrade[]>([]);
const courseCount = ref(0);

// 服务端已按自己的时钟算出 phase，前端不再拿本地时间重算一遍
const running = computed(() => activities.value.filter((a) => a.phase === 'active' || a.phase === undefined).slice(0, 6));
const recentGrades = computed(() => grades.value.slice(0, 8));

const cards = computed(() => [
  { label: '我的课程', value: courseCount.value, path: '/scj/my-course' },
  { label: '我的题目集', value: activities.value.length, path: '/scj/my-activity' },
  { label: '已发布成绩', value: grades.value.length, path: '/scj/my-grade' },
  { label: '最近提交', value: submissions.value.length, path: '/scj/my-submission' }
]);

const phaseText = (p?: string) => (({ active: '进行中', upcoming: '未开始', closed: '已结束' }) as Record<string, string>)[p || ''] || '进行中';
const phaseType = (p?: string) => (p === 'active' ? 'success' : p === 'closed' ? 'info' : 'warning');
const fmt = (v?: number) => (v === undefined || v === null ? '-' : Number(v).toFixed(2));
const verdictType = (v?: string) => {
  if (v === 'AC') return 'success';
  if (!v) return 'info';
  if (v === 'PE' || v === 'CE') return 'info';
  if (v === 'TLE' || v === 'MLE' || v === 'OLE') return 'warning';
  return 'danger';
};

const titleOf = (activityId: number) => activities.value.find((a) => a.id === activityId)?.title || `题目集 ${activityId}`;
const openActivity = () => router.push('/scj/my-activity');

onMounted(async () => {
  loading.value = true;
  try {
    const [courseRes, activityRes, gradeRes, submissionRes] = await Promise.all([
      myCourses(),
      myActivities(),
      myGrades(),
      mySubmissions({ pageNum: 1, pageSize: 6 })
    ]);
    courseCount.value = (courseRes.data || []).length;
    activities.value = activityRes.data || [];
    grades.value = gradeRes.data || [];
    submissions.value = (submissionRes as any).rows || [];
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
