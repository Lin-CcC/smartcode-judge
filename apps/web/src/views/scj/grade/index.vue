<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true">
        <el-form-item label="课程">
          <el-select v-model="courseId" placeholder="选择课程" clearable style="width: 220px" @change="onCourseChange">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="活动">
          <el-select v-model="activityId" placeholder="选择活动" style="width: 260px" @change="loadGrades">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button v-hasPermi="['scj:grade:publish']" type="success" :disabled="!activityId" @click="handlePublish">发布成绩</el-button>
          <el-button icon="Refresh" :disabled="!activityId" @click="loadGrades">刷新</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="hover">
      <el-table v-loading="loading" border :data="gradeList">
        <el-table-column label="考生" min-width="160">
          <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
        </el-table-column>
        <el-table-column label="用户ID" prop="userId" width="200" />
        <el-table-column label="总分" prop="score" width="120" />
        <el-table-column label="发布状态" width="120">
          <template #default="scope">
            <el-tag :type="scope.row.published === 'Y' ? 'success' : 'info'">{{ scope.row.published === 'Y' ? '已发布' : '未发布' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="题目得分明细" min-width="360">
          <template #default="scope">
            <span v-if="detailRows(scope.row).length === 0">-</span>
            <el-tag v-for="d in detailRows(scope.row)" :key="d.problemId" class="mr5" :type="d.verdict === 'AC' ? 'success' : 'info'">
              题目{{ d.problemId }}：{{ d.score }}/{{ d.maxScore }}{{ d.verdict ? ` ${d.verdict}` : '' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" prop="updateTime" width="180" />
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="scope">
            <el-button v-hasPermi="['scj:grade:publish']" link type="primary" @click="openAdjust(scope.row)">调分</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!activityId" description="请选择活动查看成绩" />
    </el-card>

    <el-dialog v-model="adjust.visible" title="成绩调整（必须填写原因，逐次留痕）" width="460px">
      <el-form label-width="90px">
        <el-form-item label="考生">{{ adjust.nickName || adjust.userId }}</el-form-item>
        <el-form-item label="当前总分">{{ adjust.current }}</el-form-item>
        <el-form-item label="调整值">
          <el-input-number v-model="adjust.delta" :step="0.5" />
          <span class="ml10 text-muted">正数加分，负数扣分</span>
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="adjust.reason" type="textarea" :rows="3" placeholder="例如：卷面书写不规范扣 2 分（至少 4 字）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="submitAdjust">确 定</el-button>
        <el-button @click="adjust.visible = false">取 消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjGrade" lang="ts">
import { getActivity, listActivity } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { adjustGrade, listGrades, publishGrades } from '@/api/scj/grade';
import { ScjActivity, ScjCourse, ScjGrade } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const gradeList = ref<ScjGrade[]>([]);
const loading = ref(false);

function detailRows(row: ScjGrade): any[] {
  try {
    return JSON.parse(row.detailJson || '[]');
  } catch {
    return [];
  }
}

async function onCourseChange(id: number) {
  activityId.value = undefined;
  gradeList.value = [];
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function loadGrades() {
  if (!activityId.value) return;
  loading.value = true;
  try {
    const res = await listGrades(activityId.value);
    gradeList.value = res.data;
  } finally {
    loading.value = false;
  }
}

const adjust = reactive({ visible: false, userId: undefined as any, nickName: '', current: 0, delta: 0, reason: '' });

function openAdjust(row: any) {
  adjust.userId = row.userId;
  adjust.nickName = row.nickName;
  adjust.current = Number(row.score);
  adjust.delta = 0;
  adjust.reason = '';
  adjust.visible = true;
}

async function submitAdjust() {
  if (!adjust.reason || adjust.reason.trim().length < 4) {
    proxy?.$modal.msgError('请填写调整原因（至少 4 字）');
    return;
  }
  if (!adjust.delta || Number(adjust.delta) === 0) {
    proxy?.$modal.msgError('调整值不能为 0');
    return;
  }
  if (adjust.current + Number(adjust.delta) < 0) {
    proxy?.$modal.msgError('调整后总分不能为负数');
    return;
  }
  await adjustGrade(activityId.value as number, { userId: adjust.userId, delta: adjust.delta, reason: adjust.reason });
  proxy?.$modal.msgSuccess('已调整并留痕');
  adjust.visible = false;
  loadGrades();
}

async function handlePublish() {
  await proxy?.$modal.confirm('确认发布该活动成绩？发布后学生可见。');
  await publishGrades(activityId.value as number);
  proxy?.$modal.msgSuccess('已发布');
  loadGrades();
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  const q = route.query.activityId ? String(route.query.activityId) : undefined;
  if (q) {
    const act = await getActivity(q);
    courseId.value = act.data.courseId as any;
    await onCourseChange(courseId.value as number);
    activityId.value = q as any;
    await loadGrades();
  }
});
</script>
