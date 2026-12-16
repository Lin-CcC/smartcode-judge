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
          <el-select v-model="activityId" placeholder="选择活动" style="width: 220px" @change="onActivityChange">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="题目">
          <el-select v-model="problemId" placeholder="全部题目" clearable style="width: 200px" @change="getList">
            <el-option v-for="p in problems" :key="p.problemId" :label="p.title" :value="p.problemId" />
          </el-select>
        </el-form-item>
        <el-form-item label="考生用户ID">
          <el-input v-model="userId" placeholder="可选" clearable style="width: 200px" @keyup.enter="getList" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" :disabled="!activityId" @click="getList">搜索</el-button>
          <el-button icon="Refresh" :disabled="!activityId" @click="getList">刷新</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="hover">
      <el-table v-loading="loading" border :data="list">
        <el-table-column label="提交号" prop="id" width="90" />
        <el-table-column label="提交时间" prop="createTime" width="170" />
        <el-table-column label="考生" min-width="140">
          <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
        </el-table-column>
        <el-table-column label="题目" prop="problemTitle" min-width="160" />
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
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="scope">
            <el-button link type="primary" @click="openDetail(scope.row.id)">详情</el-button>
            <el-button v-hasPermi="['scj:activity:edit']" link type="danger" @click="handleRejudge(scope.row.id)">重测</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination
        v-show="total > 0"
        v-model:page="queryParams.pageNum"
        v-model:limit="queryParams.pageSize"
        :total="total"
        @pagination="getList"
      />
      <el-empty v-if="!activityId" description="请选择活动查看提交" />
    </el-card>

    <submission-detail ref="detailRef" />
  </div>
</template>

<script setup name="ScjSubmissionList" lang="ts">
import { listActivity, listActivityProblems } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { getProblem } from '@/api/scj/problem';
import { listActivitySubmissions, rejudgeSubmission } from '@/api/scj/submission';
import { ScjActivity, ScjCourse, ScjSubmissionRow } from '@/api/scj/types';
import SubmissionDetail from '../components/submission-detail.vue';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const problems = ref<any[]>([]);
const list = ref<ScjSubmissionRow[]>([]);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const problemId = ref<number | undefined>(undefined);
const userId = ref('');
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

async function onCourseChange(id: number) {
  activityId.value = undefined;
  problemId.value = undefined;
  list.value = [];
  total.value = 0;
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function onActivityChange() {
  problemId.value = undefined;
  queryParams.pageNum = 1;
  const res = await listActivityProblems(activityId.value as number);
  const details = await Promise.all(res.data.map((item) => getProblem(item.problemId)));
  problems.value = res.data.map((item, idx) => ({
    problemId: item.problemId,
    title: details[idx].data.title,
    score: item.score
  }));
  getList();
}

async function getList() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const res: any = await listActivitySubmissions(activityId.value, {
      problemId: problemId.value,
      userId: userId.value || undefined,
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

async function handleRejudge(id: number) {
  await proxy?.$modal.confirm('重测会以同一份源码新建一次评测，历史提交保持不变，确认？');
  await rejudgeSubmission(id);
  proxy?.$modal.msgSuccess('已提交重测，稍后刷新查看结果');
  getList();
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  const qActivity = route.query.activityId ? String(route.query.activityId) : undefined;
  const qProblem = route.query.problemId ? String(route.query.problemId) : undefined;
  if (qActivity) {
    const act = await listActivity({ pageSize: 200 });
    activities.value = (act as any).rows;
    courseId.value = activities.value.find((a) => String(a.id) === qActivity)?.courseId as any;
    activityId.value = qActivity as any;
    await onActivityChange();
    if (qProblem) {
      problemId.value = qProblem as any;
      getList();
    }
    return;
  }
  if (courses.value.length) {
    courseId.value = courses.value[0].id;
    await onCourseChange(courseId.value as number);
    if (activities.value.length) {
      activityId.value = activities.value[0].id;
      await onActivityChange();
    }
  }
});
</script>
