<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true" :model="queryParams">
        <el-form-item label="课程">
          <el-select v-model="queryParams.courseId" placeholder="全部课程" clearable style="width: 220px" @change="handleQuery">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
          <el-button icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5">
            <el-button v-hasPermi="['scj:activity:edit']" type="primary" plain icon="Plus" @click="handleAdd">新建练习/考试</el-button>
          </el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="activityList">
        <el-table-column label="ID" prop="id" width="70" />
        <el-table-column label="标题" prop="title" min-width="160" />
        <el-table-column label="教学班" min-width="140">
          <template #default="scope">
            <span v-if="scope.row.classNames?.length">{{ scope.row.classNames.join('、') }}</span>
            <el-tag v-else size="small">未关联</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="100">
          <template #default="scope">{{ kindText(scope.row.kind) }}</template>
        </el-table-column>
        <el-table-column label="时间" min-width="300">
          <template #default="scope">{{ scope.row.startAt }} ~ {{ scope.row.endAt }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="scope">
            <el-tag :type="statusType(scope.row.status)">{{ statusText(scope.row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="430" fixed="right">
          <template #default="scope">
            <el-button v-hasPermi="['scj:activity:edit']" v-if="scope.row.status === 'draft'" link type="primary" icon="Edit" @click="handleUpdate(scope.row)"
              >编辑</el-button
            >
            <el-button v-hasPermi="['scj:activity:edit']" v-if="scope.row.status === 'draft'" link type="success" @click="handlePublish(scope.row)"
              >发布</el-button
            >
            <el-button v-hasPermi="['scj:activity:edit']" v-if="scope.row.status === 'published'" link type="warning" @click="handleClose(scope.row)"
              >结束</el-button
            >
            <el-button link type="primary" @click="openGrades(scope.row)">成绩</el-button>
            <el-button link type="primary" @click="goStats(scope.row, '/scj/activity-overview')">概览</el-button>
            <el-button link type="primary" @click="goStats(scope.row, '/scj/ranking')">排名</el-button>
            <el-button link type="primary" @click="goStats(scope.row, '/scj/submission')">提交</el-button>
            <el-button link type="primary" @click="goStats(scope.row, '/scj/paper-analysis')">试卷分析</el-button>
            <el-button v-hasPermi="['scj:activity:edit']" v-if="scope.row.status === 'draft'" link type="danger" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.title" width="900px" append-to-body top="6vh">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="课程" prop="courseId">
              <el-select v-model="form.courseId" style="width: 100%" @change="onCourseChange">
                <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="教学班" prop="classIds">
              <el-select v-model="form.classIds" multiple collapse-tags collapse-tags-tooltip placeholder="可多选，一个题目集覆盖多个班" style="width: 100%">
                <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="标题" prop="title">
              <el-input v-model="form.title" />
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="类型">
              <el-select v-model="form.kind">
                <el-option label="练习" value="practice" />
                <el-option label="作业" value="homework" />
                <el-option label="考试" value="exam" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="时长(分)">
              <el-input-number v-model="form.durationMin" :min="0" :max="600" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="起止时间" prop="timeRange">
          <el-date-picker
            v-model="timeRange"
            type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            range-separator="至"
            start-placeholder="开始"
            end-placeholder="结束"
            style="width: 100%"
          />
        </el-form-item>

        <el-form-item label="语言要求">
          <el-checkbox v-model="inheritCourse" :disabled="locked" style="margin-right: 10px">继承课程默认</el-checkbox>
          <el-select
            v-if="!inheritCourse"
            v-model="activityLanguages"
            multiple
            clearable
            :disabled="locked"
            placeholder="不选即不限"
            style="width: 220px"
          >
            <el-option v-for="l in LANG_OPTIONS" :key="l.value" :label="l.label" :value="l.value" />
          </el-select>
          <div v-if="locked" class="form-tip">已发布的题目集语言限定不可修改（服务端同步强制），需要改动请复制为新的题目集。</div>
          <div v-else class="form-tip">发布时会把此刻的要求固化到本题目集，之后改课程不会影响它。</div>
        </el-form-item>

        <el-divider content-position="left">题目与分值</el-divider>
        <el-row class="mb8" justify="space-between" align="middle">
          <el-radio-group v-model="problemScope" size="small" @change="reloadProblems">
            <el-radio-button label="course">本课程题库</el-radio-button>
            <el-radio-button label="all">全部共享题库</el-radio-button>
          </el-radio-group>
          <span class="form-tip">共享题可被全体教师引用，编辑权仍属于出题教师</span>
        </el-row>
        <el-table :data="form.problems" border size="small">
          <el-table-column label="题目" min-width="260">
            <template #default="scope">
              <el-select v-model="scope.row.problemId" filterable placeholder="选择题目" style="width: 100%">
                <el-option
                  v-for="p in problems"
                  :key="p.id"
                  :label="p.title + (p.status === 'published' ? '' : '（未发布）') + (isShared(p) ? '（共享）' : '')"
                  :value="p.id"
                />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="分值" width="150">
            <template #default="scope">
              <el-input-number v-model="scope.row.score" :min="1" :max="100" size="small" />
            </template>
          </el-table-column>
          <el-table-column label="排序" width="110">
            <template #default="scope">
              <el-input-number v-model="scope.row.sortNo" :min="1" size="small" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="80">
            <template #default="scope">
              <el-button link type="danger" @click="form.problems.splice(scope.$index, 1)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button class="mt10" icon="Plus" @click="addProblemItem">添加题目</el-button>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="submitForm">保 存</el-button>
        <el-button @click="dialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjActivity" lang="ts">
import {
  addActivity,
  closeActivity,
  delActivity,
  getActivity,
  listActivity,
  listActivityProblems,
  publishActivity,
  updateActivity
} from '@/api/scj/activity';
import { listClasses, myCourses } from '@/api/scj/course';
import { listProblem } from '@/api/scj/problem';
import { ScjActivity, ScjActivityProblem, ScjClazz, ScjCourse, ScjProblem } from '@/api/scj/types';
import { useUserStore } from '@/store/modules/user';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const router = useRouter();
const userStore = useUserStore();

const loading = ref(false);
const activityList = ref<ScjActivity[]>([]);
const courses = ref<ScjCourse[]>([]);
const classes = ref<ScjClazz[]>([]);
const problems = ref<ScjProblem[]>([]);
const total = ref(0);
const queryParams = reactive({ pageNum: 1, pageSize: 10, courseId: undefined as any });
const dialog = reactive({ visible: false, title: '' });
const formRef = ref<ElFormInstance>();
const timeRange = ref<[string, string] | null>(null);
const form = reactive<ScjActivity & { problems: ScjActivityProblem[] }>({
  courseId: undefined,
  classId: undefined,
  classIds: [],
  title: '',
  kind: 'practice',
  durationMin: 120,
  languages: '',
  problems: []
});

const LANG_OPTIONS = [
  { value: 'c', label: 'C' },
  { value: 'cpp', label: 'C++' },
  { value: 'java', label: 'Java' },
  { value: 'python', label: 'Python' }
];

const inheritCourse = ref(true);
const problemScope = ref<'course' | 'all'>('course');

const isShared = (p: ScjProblem) => p.ownerId != null && String(p.ownerId) !== String(userStore.userId);

// 教师列表页不返回开考人数，所以这里用"已发布"作锁定条件；
// 真正的强约束在服务端（有 attempt 即拒绝修改），界面只是不邀请一次注定失败的编辑。
const locked = computed(() => !!form.id && form.status === 'published');

const activityLanguages = computed<string[]>({
  get: () =>
    (form.languages || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean),
  set: (v) => {
    form.languages = v.join(',');
  }
});
const rules = {
  courseId: [{ required: true, message: '请选择课程', trigger: 'change' }],
  classIds: [{ required: true, type: 'array', min: 1, message: '请至少选择一个教学班', trigger: 'change' }],
  title: [{ required: true, message: '标题不能为空', trigger: 'blur' }]
};

const kindText = (k?: string) => (k ? (({ practice: '练习', homework: '作业', exam: '考试' } as Record<string, string>)[k] || k) : '');
const statusText = (s?: string) => (s ? (({ draft: '草稿', published: '进行中', closed: '已结束' } as Record<string, string>)[s] || s) : '');
const statusType = (s?: string) => (s && ({ draft: 'info', published: 'success', closed: 'warning' } as Record<string, string>)[s]) || 'info';

async function getList() {
  loading.value = true;
  try {
    const res: any = await listActivity(queryParams);
    activityList.value = res.rows;
    total.value = res.total;
  } finally {
    loading.value = false;
  }
}

function handleQuery() {
  queryParams.pageNum = 1;
  getList();
}

function resetQuery() {
  queryParams.courseId = undefined;
  handleQuery();
}

async function reloadProblems() {
  if (!form.courseId) return;
  const query = problemScope.value === 'all'
    ? { pageSize: 100, status: 'published' }
    : { courseId: form.courseId, pageSize: 100 };
  const p = await listProblem(query as any);
  problems.value = (p as any).rows;
}

async function onCourseChange(courseId: number) {
  form.classId = undefined;
  form.classIds = [];
  form.problems = [];
  const c = await listClasses(courseId);
  classes.value = c.data;
  await reloadProblems();
}

function addProblemItem() {
  form.problems.push({ problemId: undefined as any, score: 100, sortNo: form.problems.length + 1 });
}

async function handleAdd() {
  Object.assign(form, {
    id: undefined,
    courseId: queryParams.courseId,
    classId: undefined,
    classIds: [],
    title: '',
    kind: 'practice',
    durationMin: 120,
    languages: '',
    status: 'draft',
    problems: []
  });
  inheritCourse.value = true;
  problemScope.value = 'course';
  timeRange.value = null;
  classes.value = [];
  problems.value = [];
  if (form.courseId) await onCourseChange(form.courseId);
  dialog.title = '新建练习/考试';
  dialog.visible = true;
}

async function handleUpdate(row: ScjActivity) {
  const res = await getActivity(row.id as number);
  const detail = res.data;
  const items = await listActivityProblems(row.id as number);
  await onCourseChange(detail.courseId as number);
  Object.assign(form, detail, { problems: items.data.map((i) => ({ ...i })) });
  inheritCourse.value = !(form.languages || '').trim();
  problemScope.value = 'course';
  timeRange.value = [detail.startAt as string, detail.endAt as string];
  dialog.title = '编辑活动';
  dialog.visible = true;
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  if (!timeRange.value) {
    proxy?.$modal.msgError('请选择起止时间');
    return;
  }
  if (!form.problems.length) {
    proxy?.$modal.msgError('请至少添加一道题目');
    return;
  }
  if (form.problems.some((p) => !p.problemId)) {
    proxy?.$modal.msgError('存在未选择题目的行，请先补全或删除');
    return;
  }
  if (form.problems.some((p) => !p.score || Number(p.score) <= 0)) {
    proxy?.$modal.msgError('题目分值必须大于 0');
    return;
  }
  const ids = form.problems.map((p) => String(p.problemId));
  if (new Set(ids).size !== ids.length) {
    proxy?.$modal.msgError('同一题目不能重复添加');
    return;
  }
  if (String(timeRange.value[0]) >= String(timeRange.value[1])) {
    proxy?.$modal.msgError('开始时间必须早于结束时间');
    return;
  }
  const payload = {
    ...form,
    // 主班列仍需回填，历史接口与场次/统计默认按它取；归属真值在多班关联表。
    classId: form.classIds?.[0],
    startAt: timeRange.value[0],
    endAt: timeRange.value[1],
    // 勾了"继承课程"就必须把残留值清成空串，否则上一次编辑选中的语言会被连带提交
    languages: inheritCourse.value ? '' : form.languages
  };
  if (payload.id) {
    await updateActivity(payload);
    proxy?.$modal.msgSuccess('修改成功');
  } else {
    await addActivity(payload);
    proxy?.$modal.msgSuccess('新增成功');
  }
  dialog.visible = false;
  getList();
}

async function handlePublish(row: ScjActivity) {
  await publishActivity(row.id as number);
  proxy?.$modal.msgSuccess('已发布');
  getList();
}

async function handleClose(row: ScjActivity) {
  await proxy?.$modal.confirm('确认结束「' + row.title + '」吗？');
  await closeActivity(row.id as number);
  proxy?.$modal.msgSuccess('已结束');
  getList();
}

async function handleDelete(row: ScjActivity) {
  await proxy?.$modal.confirm('确认删除「' + row.title + '」吗？');
  await delActivity(row.id as number);
  proxy?.$modal.msgSuccess('删除成功');
  getList();
}

function openGrades(row: ScjActivity) {
  router.push({ path: '/scj/grade', query: { activityId: row.id } });
}

function goStats(row: ScjActivity, path: string) {
  router.push({ path, query: { activityId: row.id } });
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  getList();
});
</script>

<style scoped>
.form-tip {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
