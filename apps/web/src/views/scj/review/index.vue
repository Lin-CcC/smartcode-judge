<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true">
        <el-form-item label="课程">
          <el-select v-model="courseId" placeholder="选择课程" style="width: 190px" @change="onCourseChange">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="活动">
          <el-select v-model="activityId" placeholder="选择活动" style="width: 210px" @change="onActivityChange">
            <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="主观题">
          <el-select v-model="problemId" placeholder="选择题" style="width: 220px" @change="load">
            <el-option v-for="p in subjectiveProblems" :key="p.problemId" :label="p.title" :value="p.problemId" />
          </el-select>
        </el-form-item>
        <el-form-item label="评阅后端">
          <el-select v-model="source" style="width: 150px" @change="onSourceChange">
            <el-option label="本地启发式" value="local" />
            <el-option label="平台模型" value="platform" />
            <el-option label="我的 API-KEY" value="byok" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="source === 'platform'" label="模型">
          <el-select v-model="modelId" style="width: 200px" placeholder="自动（场景默认）" clearable>
            <el-option v-for="m in models" :key="m.id" :label="m.displayName" :value="m.id as number" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="source === 'byok'" label="KEY">
          <el-select v-model="credentialId" style="width: 220px" placeholder="选择我的 KEY">
            <el-option v-for="c in credentials" :key="c.id" :label="`${c.modelName} ****${c.keyTail}`" :value="c.id as number" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :disabled="!problemId" @click="startBatch">批量生成建议</el-button>
          <el-button icon="Refresh" :disabled="!problemId" @click="load">刷新</el-button>
        </el-form-item>
      </el-form>
      <el-alert v-if="config" :closable="false" type="info">
        评阅后端：<b>{{ config.provider === 'local' ? '本地启发式（不联网，不判断正确性）' : 'OpenAI 兼容端点 ' + config.model }}</b> ｜ 允许外发：{{
          config.allowRemote ? '是' : '否（数据不出校）'
        }}
        ｜ LLM 只出建议，最终分数必须由教师终审。
      </el-alert>
      <el-alert v-if="config && !config.enabled" :closable="false" type="warning" class="mt10">
        云端总闸已关闭：即使选择平台模型或自带 KEY，也会退回本地启发式并在建议里标注 fallback=disabled。
      </el-alert>
      <el-alert v-if="source !== 'local' && policy.scenes && policy.scenes.review === false" :closable="false" type="warning" class="mt10">
        尚未同意数据外发告知（版本 {{ policy.version }}）：评阅会把题面与作答正文发给模型端点。点击「同意并继续」后才会发起调用。
      </el-alert>
      <el-alert v-if="source === 'byok' && !credentials.length" :closable="false" type="error" class="mt10">
        还没有自带 KEY，请先到「我的 AI 用量与 KEY」新增，或改用平台模型。
      </el-alert>
    </el-card>

    <el-card shadow="hover">
      <el-table v-loading="loading" border :data="rows">
        <el-table-column label="考生" min-width="140">
          <template #default="scope">{{ scope.row.nickName || scope.row.userId }}</template>
        </el-table-column>
        <el-table-column label="字数" prop="wordCount" width="90" />
        <el-table-column label="建议分" width="110">
          <template #default="scope">{{ suggested(scope.row) }}</template>
        </el-table-column>
        <el-table-column label="置信度" width="100">
          <template #default="scope">
            <el-tag size="small" :type="Number(scope.row.confidence || 0) < 0.5 ? 'warning' : 'success'">
              {{ scope.row.confidence ?? '-' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="评阅状态" width="120">
          <template #default="scope">
            <el-tag size="small" :type="decided(scope.row) ? 'success' : 'danger'">
              {{ decided(scope.row) ? '已终审' : '待终审' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="110">
          <template #default="scope">
            <el-tag size="small" :type="sourceTag(scope.row.source)">
              {{ sourceText(scope.row.source) }}
            </el-tag>
            <div v-if="scope.row.errorCode" class="text-muted">{{ scope.row.errorCode }}</div>
          </template>
        </el-table-column>
        <el-table-column label="终分" width="100">
          <template #default="scope">{{ finalScore(scope.row) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="scope">
            <el-button link type="primary" @click="openDrawer(scope.row)">评阅</el-button>
            <el-button link type="primary" :loading="scope.row.__reviewing" @click="reReview(scope.row)">重评</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!problemId" description="请选择活动与主观题" />
      <el-empty v-else-if="!loading && !rows.length" description="该题暂无作答" />
    </el-card>

    <el-drawer v-model="drawer.visible" title="主观题评阅" size="55%">
      <div v-if="drawer.review">
        <h4>{{ drawer.problemTitle }}</h4>
        <div class="text-muted">考生：{{ drawer.review.nickName || drawer.review.userId }} ｜ 满分 {{ drawer.maxScore }}</div>
        <el-divider content-position="left">学生作答</el-divider>
        <pre class="answer-box">{{ drawer.answerText }}</pre>
        <el-divider content-position="left">评分标准</el-divider>
        <el-table border size="small" :data="drawer.rubric">
          <el-table-column label="维度" prop="name" width="140" />
          <el-table-column label="满分" prop="max" width="80" />
          <el-table-column label="要点" prop="hint" min-width="200" />
        </el-table>
        <el-divider content-position="left">模型建议</el-divider>
        <div v-if="drawer.suggestion.dimensions.length">
          <el-table border size="small" :data="drawer.suggestion.dimensions">
            <el-table-column label="维度" prop="name" width="140" />
            <el-table-column label="得分/满分" width="130">
              <template #default="scope">{{ scope.row.score }} / {{ scope.row.max }}</template>
            </el-table-column>
            <el-table-column label="证据" prop="evidence" min-width="240" show-overflow-tooltip />
          </el-table>
          <div class="mt10">
            建议总分 <b>{{ drawer.suggestion.total }}</b> ｜ 置信度 {{ drawer.review.confidence }} ｜ {{ drawer.suggestion.comment }}
          </div>
        </div>
        <el-empty v-else description="无可用建议（{{ drawer.review.errorCode || drawer.review.status }}）" />
        <el-divider content-position="left">终审</el-divider>
        <el-form-item label="终分">
          <el-input-number v-model="drawer.finalScore" :min="0" :max="Number(drawer.maxScore || 0)" :step="0.5" />
        </el-form-item>
        <el-form-item label="评语">
          <el-input v-model="drawer.comment" type="textarea" :rows="3" />
        </el-form-item>
      </div>
      <template #footer>
        <el-button type="success" :disabled="!drawer.review" @click="decide('accept')">接受建议</el-button>
        <el-button type="primary" :disabled="!drawer.review" @click="decide('override')">按此分改分</el-button>
        <el-button type="danger" :disabled="!drawer.review" @click="decide('reject')">拒绝建议判 0</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="consent.visible" title="数据外发告知" width="560px" append-to-body>
      <p class="consent-text">
        发起 AI 评阅时，平台会把<b>题面与学生作答正文</b>发送到模型端点，用于生成评分建议；
        <b>不会发送参考答案</b>。建议分数只作参考，最终成绩必须由教师终审。 平台侧调用产生费用并计入你的本月额度；自带 KEY 不计平台额度。
      </p>
      <p class="text-muted">同意会记录版本 {{ policy.version }}、IP 与时间；未同意前不会发起任何外发调用。</p>
      <template #footer>
        <el-button @click="consent.visible = false">暂不调用</el-button>
        <el-button type="primary" :loading="consent.saving" @click="agreeAndRun">同意并继续</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjSubjectiveReview" lang="ts">
import { listActivity, listActivityProblems } from '@/api/scj/activity';
import { myCourses } from '@/api/scj/course';
import { getProblem } from '@/api/scj/problem';
import { reviewAnswers } from '@/api/scj/answer';
import {
  ScjLlmCredential,
  ScjLlmModel,
  agreeConsent,
  batchReview as batchReviewApi,
  listCredentials,
  llmConfig,
  llmModels,
  llmPolicy,
  listReviews,
  reviewOne,
  decideReview
} from '@/api/scj/llm';
import { ScjActivity, ScjCourse, ScjLlmReview } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const route = useRoute();

const courses = ref<ScjCourse[]>([]);
const activities = ref<ScjActivity[]>([]);
const problems = ref<any[]>([]);
const rows = ref<ScjLlmReview[]>([]);
const answersByAttempt = ref<Record<string, any>>({});
const config = ref<any>(null);
const courseId = ref<number | undefined>(undefined);
const activityId = ref<number | undefined>(undefined);
const problemId = ref<number | undefined>(undefined);
const loading = ref(false);

const source = ref<'local' | 'platform' | 'byok'>('local');
const modelId = ref<number | undefined>(undefined);
const credentialId = ref<number | undefined>(undefined);
const models = ref<ScjLlmModel[]>([]);
const credentials = ref<ScjLlmCredential[]>([]);
const policy = ref<{ version?: string; scenes?: Record<string, boolean> }>({});
const consent = reactive({
  visible: false,
  saving: false,
  pending: null as null | (() => Promise<void>)
});

const drawer = reactive({
  visible: false,
  review: null as ScjLlmReview | null,
  problemTitle: '',
  answerText: '',
  rubric: [] as any[],
  suggestion: { dimensions: [] as any[], total: 0, comment: '' },
  maxScore: 0,
  finalScore: 0,
  comment: ''
});

const subjectiveProblems = computed(() => problems.value.filter((p) => p.type === 'subjective'));
const parse = (row: ScjLlmReview) => {
  try {
    return JSON.parse(row.parsedJson || '{}');
  } catch {
    return {};
  }
};
const suggested = (row: ScjLlmReview) => {
  const total = parse(row).total;
  return total === undefined ? '-' : Number(total).toFixed(2);
};
const decided = (row: ScjLlmReview) => !!row.decision;
const finalScore = (row: ScjLlmReview) => (row.decision ? Number(row.decision.finalScore).toFixed(2) : '未评');

async function onCourseChange(id: number) {
  activityId.value = undefined;
  problemId.value = undefined;
  rows.value = [];
  const res: any = await listActivity({ courseId: id, pageSize: 100 });
  activities.value = res.rows;
}

async function onActivityChange() {
  problemId.value = undefined;
  rows.value = [];
  const res = await listActivityProblems(activityId.value as number);
  const details = await Promise.all(res.data.map((i) => getProblem(i.problemId)));
  problems.value = res.data.map((item, idx) => ({
    problemId: item.problemId,
    score: item.score,
    type: details[idx].data.type,
    title: details[idx].data.title,
    rubricJson: details[idx].data.rubricJson
  }));
  if (subjectiveProblems.value.length) {
    problemId.value = subjectiveProblems.value[0].problemId;
    await load();
  }
}

async function load() {
  if (!activityId.value || !problemId.value) return;
  loading.value = true;
  try {
    const [res, answerRes] = await Promise.all([listReviews(activityId.value, problemId.value), reviewAnswers(activityId.value, problemId.value)]);
    rows.value = res.data;
    answersByAttempt.value = (answerRes.data || []).reduce((acc: Record<string, any>, item: any) => {
      acc[String(item.attemptId)] = item;
      return acc;
    }, {});
  } finally {
    loading.value = false;
  }
}

const sourceText = (s?: string) => ({ local: '本地', platform: '平台', byok: '自带 KEY' })[s || ''] || s || '本地';
const sourceTag = (s?: string) => (({ local: 'info', platform: 'success', byok: 'warning' })[s || ''] as any) || 'info';

function backendOpts() {
  const body: any = { source: source.value };
  if (source.value === 'platform' && modelId.value) body.modelId = modelId.value;
  if (source.value === 'byok') {
    const cred = credentials.value.find((c) => c.id === credentialId.value);
    if (cred) {
      body.credentialId = cred.id;
      body.modelId = cred.modelId;
    }
  }
  return body;
}

async function withConsent(action: () => Promise<void>) {
  if (source.value === 'local' || policy.value.scenes?.review) {
    await action();
    return;
  }
  consent.pending = action;
  consent.visible = true;
}

async function agreeAndRun() {
  consent.saving = true;
  try {
    await agreeConsent('review');
    policy.value = (await llmPolicy()).data || {};
    consent.visible = false;
    const pending = consent.pending;
    consent.pending = null;
    if (pending) await pending();
  } finally {
    consent.saving = false;
  }
}

async function startBatch() {
  await withConsent(async () => {
    const res = await batchReviewApi({ activityId: activityId.value as number, problemId: problemId.value as number, ...backendOpts() });
    proxy?.$modal.msgSuccess(`已为 ${res.data} 份作答生成建议`);
    await load();
  });
}

async function reReview(row: ScjLlmReview) {
  await withConsent(async () => {
    (row as any).__reviewing = true;
    try {
      await reviewOne({ activityId: activityId.value as number, problemId: problemId.value as number, userId: row.userId, ...backendOpts() });
      proxy?.$modal.msgSuccess('已重新生成建议');
      await load();
    } finally {
      (row as any).__reviewing = false;
    }
  });
}

async function openDrawer(row: ScjLlmReview) {
  drawer.review = row;
  const item = problems.value.find((p) => p.problemId === row.problemId);
  drawer.problemTitle = item?.title || '';
  drawer.maxScore = Number(item?.score || 0);
  try {
    drawer.rubric = item?.rubricJson ? JSON.parse(item.rubricJson) : [];
  } catch {
    drawer.rubric = [];
  }
  const parsed = parse(row);
  drawer.suggestion = {
    dimensions: parsed.dimensions || [],
    total: Number(parsed.total || 0),
    comment: parsed.comment || ''
  };
  drawer.finalScore = Number(parsed.total || 0);
  drawer.comment = '';
  const mine = answersByAttempt.value[String(row.attemptId)] || null;
  try {
    drawer.answerText = mine?.payload ? JSON.parse(mine.payload).text || '' : '';
  } catch {
    drawer.answerText = '';
  }
  drawer.visible = true;
}

async function decide(kind: string) {
  const body: any = { reviewId: drawer.review?.id, decision: kind, comment: drawer.comment };
  if (kind === 'override') body.finalScore = drawer.finalScore;
  await decideReview(body);
  proxy?.$modal.msgSuccess('已记录终审结果并更新成绩');
  drawer.visible = false;
  load();
}

async function loadAux() {
  const [policyRes, modelRes, credRes] = await Promise.all([llmPolicy(), llmModels(), listCredentials()]);
  policy.value = policyRes.data || {};
  models.value = modelRes.data || [];
  credentials.value = credRes.data || [];
  if (!credentialId.value && credentials.value.length) credentialId.value = credentials.value[0].id;
}

async function onSourceChange() {
  if (!policy.value.version) await loadAux();
}

onMounted(async () => {
  const [courseRes, configRes] = await Promise.all([myCourses(), llmConfig()]);
  courses.value = courseRes.data;
  config.value = configRes.data;
  loadAux();
  const qActivity = route.query.activityId ? String(route.query.activityId) : undefined;
  if (qActivity) {
    const all: any = await listActivity({ pageSize: 200 });
    activities.value = all.rows;
    courseId.value = activities.value.find((a) => String(a.id) === qActivity)?.courseId as any;
    activityId.value = qActivity as any;
    await onActivityChange();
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

<style scoped>
.answer-box {
  background: var(--el-fill-color-light);
  padding: 10px;
  border-radius: 4px;
  white-space: pre-wrap;
  max-height: 260px;
  overflow: auto;
}
.text-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
