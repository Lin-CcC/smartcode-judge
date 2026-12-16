<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true">
        <el-form-item label="课程">
          <el-select v-model="courseId" placeholder="选择课程" style="width: 200px" @change="onCourseChange">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="活动">
          <el-select v-model="activityId" placeholder="选择活动" style="width: 240px" @change="load">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button icon="Refresh" :disabled="!activityId" @click="load">刷新</el-button>
          <el-button type="primary" :disabled="!activityId" @click="exportPaper">导出试卷分析</el-button>
          <el-button type="success" :disabled="!activityId" @click="exportGrades">导出成绩表</el-button>
          <el-button type="warning" :disabled="!activityId" @click="exportRanking">导出排名</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <template v-if="paper">
      <el-row :gutter="10">
        <el-col v-for="card in cards" :key="card.label" :span="4">
          <el-card shadow="hover" class="stat-card">
            <div class="stat-value">{{ card.value }}</div>
            <div class="stat-label">{{ card.label }}</div>
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="hover" class="mt10">
        <template #header>逐题分析（难度系数 P＝平均得分/满分，越大越易；区分度 D＝高分组−低分组得分率）</template>
        <el-table v-loading="loading" border :data="paper.items">
          <el-table-column label="题号" type="index" width="70" />
          <el-table-column label="标题" prop="title" min-width="170" show-overflow-tooltip />
          <el-table-column label="题型" width="100">
            <template #default="scope">{{ typeText(scope.row.type) }}</template>
          </el-table-column>
          <el-table-column label="满分" prop="maxScore" width="80" />
          <el-table-column label="作答" prop="answeredCount" width="80" />
          <el-table-column label="平均得分" prop="avgScore" width="100" />
          <el-table-column label="难度系数" width="110">
            <template #default="scope">
              <el-tag :type="difficultyType(scope.row.difficulty)">{{ scope.row.difficulty }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="区分度" width="100">
            <template #default="scope">{{ scope.row.discrimination }}</template>
          </el-table-column>
          <el-table-column label="满分/零分" width="110">
            <template #default="scope">{{ scope.row.fullScoreCount }} / {{ scope.row.zeroScoreCount }}</template>
          </el-table-column>
          <el-table-column label="判定分布" min-width="150">
            <template #default="scope">
              <el-tag v-for="(v, k) in scope.row.verdicts" :key="k" size="small" class="mr5">{{ k }}:{{ v }}</el-tag>
              <span v-if="!Object.keys(scope.row.verdicts || {}).length">-</span>
            </template>
          </el-table-column>
          <el-table-column label="选项分布" min-width="170">
            <template #default="scope">
              <el-tag v-for="(v, k) in scope.row.options" :key="k" size="small" type="info" class="mr5">{{ k }}:{{ v }}</el-tag>
              <span v-if="!Object.keys(scope.row.options || {}).length">-</span>
            </template>
          </el-table-column>
          <el-table-column label="建议" prop="suggestion" min-width="220" show-overflow-tooltip />
        </el-table>
      </el-card>
    </template>
    <el-empty v-else description="请选择活动查看试卷分析" />
  </div>
</template>

<script setup name="ScjPaperAnalysis" lang="ts">
import { listActivity } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { paperAnalysis } from '@/api/scj/stats';
import { downloadCsv } from '@/api/scj/export';
import { ScjActivity, ScjCourse, ScjPaperAnalysis } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const paper = ref<ScjPaperAnalysis | null>(null);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const loading = ref(false);

const cards = computed(() => {
  const p = paper.value;
  if (!p) return [];
  return [
    { label: '考生人数', value: p.studentCount },
    { label: '试卷总分', value: Number(p.totalScore).toFixed(0) },
    { label: '平均分', value: Number(p.avgScore).toFixed(2) },
    { label: '平均得分率(%)', value: Number(p.avgScoreRate).toFixed(1) },
    { label: '及格率(%)', value: Number(p.passRate).toFixed(1) },
    { label: '最高/最低', value: `${Number(p.maxScore).toFixed(0)}/${Number(p.minScore).toFixed(0)}` }
  ];
});

const typeText = (t?: string) =>
  ({ programming: '编程题', judgement: '判断题', single: '单选题', multiple: '多选题', blank: '程序填空', subjective: '主观题', answer: '作答' } as Record<string, string>)[t || ''] || t || '';
const difficultyType = (d: number) => (Number(d) >= 0.9 ? 'info' : Number(d) <= 0.2 ? 'danger' : 'warning');

async function onCourseChange(id: number) {
  activityId.value = undefined;
  paper.value = null;
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function load() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const res = await paperAnalysis(activityId.value);
    paper.value = res.data;
  } finally {
    loading.value = false;
  }
}

async function exportPaper() {
  await downloadCsv('/scj/stats/activity/' + activityId.value + '/paper/export', `paper-${activityId.value}.csv`);
  proxy?.$modal.msgSuccess('已导出试卷分析');
}

async function exportGrades() {
  await downloadCsv('/scj/grade/activity/' + activityId.value + '/export', `grades-${activityId.value}.csv`);
  proxy?.$modal.msgSuccess('已导出成绩表');
}

async function exportRanking() {
  await downloadCsv('/scj/stats/activity/' + activityId.value + '/ranking/export', `ranking-${activityId.value}.csv`);
  proxy?.$modal.msgSuccess('已导出排名');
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
</style>
