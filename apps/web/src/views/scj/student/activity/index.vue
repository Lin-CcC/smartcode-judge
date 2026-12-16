<template>
  <div class="p-2">
    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5"><el-button icon="Refresh" @click="getList">刷新</el-button></el-col>
        </el-row>
      </template>
      <el-radio-group v-model="phaseTab" class="mb8">
        <el-radio-button value="active">进行中 {{ grouped.active.length }}</el-radio-button>
        <el-radio-button value="upcoming">未开始 {{ grouped.upcoming.length }}</el-radio-button>
        <el-radio-button value="closed">已结束 {{ grouped.closed.length }}</el-radio-button>
      </el-radio-group>
      <el-table v-loading="loading" border :data="shownList">
        <el-table-column label="标题" prop="title" min-width="180" />
        <el-table-column label="题数" width="70">
          <template #default="scope">{{ scope.row.problemCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="类型" width="90">
          <template #default="scope">{{ kindText(scope.row.kind) }}</template>
        </el-table-column>
        <el-table-column label="起止时间" min-width="300">
          <template #default="scope">{{ scope.row.startAt }} ~ {{ scope.row.endAt }}</template>
        </el-table-column>
        <el-table-column label="作答状态" width="120">
          <template #default="scope">
            <el-tag :type="attemptType(scope.row)">{{ attemptText(scope.row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="考场座位" min-width="200">
          <template #default="scope">
            <template v-if="seatOf(scope.row)">
              {{ seatOf(scope.row).room }} · {{ seatOf(scope.row).seatNo }}
              <el-tag size="small" :type="seatOf(scope.row).checkinStatus === 'checked_in' ? 'success' : 'danger'">
                {{ seatOf(scope.row).checkinStatus === 'checked_in' ? '已签到' : '未签到' }}
              </el-tag>
            </template>
            <span v-else class="text-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="scope">
            <el-button
              type="primary"
              size="small"
              :disabled="scope.row.phase === 'closed' || scope.row.phase === 'upcoming'"
              @click="openWorkspace(scope.row)"
            >
              {{ phaseActionText(scope.row) }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!activityList.length" description="暂无练习或考试" />
    </el-card>

    <el-dialog
      v-model="ws.visible"
      :title="ws.activity?.title || '作答'"
      width="94%"
      top="3vh"
      append-to-body
      :close-on-click-modal="false"
      class="scj-ws"
      @closed="onWorkspaceClosed"
    >
      <div v-loading="ws.loading" class="ws-body">
        <div class="ws-left">
          <div
            v-for="(it, idx) in ws.items"
            :key="it.problemId"
            class="ws-item"
            :class="{ active: idx === ws.current }"
            @click="selectProblem(idx)"
          >
            <div class="ws-item-title">{{ idx + 1 }}. {{ it.title }}</div>
            <div class="ws-item-meta">
              <el-tag size="small" type="info">{{ it.score }} 分</el-tag>
              <el-tag size="small" :type="answered(it.problemId) ? 'success' : 'warning'">{{ answered(it.problemId) ? '已答' : '未答' }}</el-tag>
              <el-tag v-if="it.type === 'programming' && latestOf(it.problemId)" size="small" :type="verdictType(latestOf(it.problemId)?.verdict)">
                {{ latestOf(it.problemId)?.verdict || '评测中' }}
              </el-tag>
            </div>
          </div>
          <div class="ws-progress">已答 {{ answeredCount }} / {{ ws.items.length }}</div>
        </div>

        <div class="ws-right">
          <template v-if="ws.item">
            <div class="ws-problem">
              <h3>
                {{ ws.item.title }}
                <el-tag size="small" class="ml10">{{ typeText(ws.item.type) }}</el-tag>
              </h3>
              <div class="ws-limits">
                <template v-if="ws.item.type === 'programming'">
                  时间限制 {{ ws.item.timeLimitMs }} ms ｜ 内存限制 {{ ws.item.memoryLimitMb }} MB ｜ 单题 {{ ws.item.score }} 分
                </template>
                <template v-else>单题 {{ ws.item.score }} 分</template>
              </div>
              <div class="ws-statement">{{ ws.item.statementMd }}</div>
              <div v-if="ws.item.inputSpec"><b>输入说明：</b>{{ ws.item.inputSpec }}</div>
              <div v-if="ws.item.outputSpec"><b>输出说明：</b>{{ ws.item.outputSpec }}</div>
              <div v-if="ws.item.functionTemplate" class="mt10">
                <b>函数题：</b>只需在下方编写 {{ langText(ws.item.functionLanguage || '') }} 函数/方法定义，输入输出与调用由系统补全。
                <pre class="ws-sample">{{ ws.item.functionTemplate }}</pre>
              </div>
              <div v-if="ws.samples.length" class="mt10">
                <b>样例：</b>
                <div v-for="(s, i) in ws.samples" :key="s.id" class="ws-sample">
                  <div>输入 {{ i + 1 }}：<pre>{{ s.inputData }}</pre></div>
                  <div>输出 {{ i + 1 }}：<pre>{{ s.expectedOutput }}</pre></div>
                </div>
              </div>
            </div>

            <!-- 编程题 -->
            <template v-if="ws.item.type === 'programming' || !ws.item.type">
              <div class="ws-editor-bar">
                <el-select v-model="ws.language" size="small" style="width: 140px" :disabled="ws.languages.length <= 1" @change="onLanguageChange">
                  <el-option v-for="l in ws.languages" :key="l" :label="langText(l)" :value="l" />
                </el-select>
                <el-button type="primary" size="small" :loading="ws.submitting" :disabled="!editable" @click="handleSubmit">提交评测</el-button>
                <el-button size="small" :loading="ws.sampleRunning" :disabled="!editable || !ws.samples.length" @click="handleSample">
                  运行样例
                </el-button>
                <span v-if="ws.result" class="ml10">
                  结果：
                  <el-tag :type="verdictType(ws.result.verdict)">{{ ws.result.verdict || ws.result.status }}</el-tag>
                  得分 {{ ws.result.score }} ｜ {{ ws.result.timeMs }} ms
                </span>
              </div>
              <el-input v-model="ws.code" type="textarea" class="ws-code" :rows="16" spellcheck="false" @input="onInput" @paste="onPaste" />
              <div v-if="ws.result?.compileOutput" class="ws-compile">
                <b>编译输出：</b>
                <pre>{{ ws.result.compileOutput }}</pre>
              </div>
              <div v-if="ws.sampleResult" class="ws-compile">
                <b>样例自测（不计分）：</b>
                <el-tag :type="verdictType(ws.sampleResult.verdict)">{{ ws.sampleResult.verdict }}</el-tag>
                <span class="text-muted ml10">只运行公开样例，不产生提交记录</span>
                <div v-if="ws.sampleResult.compileOutput">
                  <b>编译输出：</b>
                  <pre>{{ ws.sampleResult.compileOutput }}</pre>
                </div>
                <div v-for="(c, i) in ws.sampleResult.cases || []" :key="i" class="ws-sample">
                  <div>
                    样例 {{ i + 1 }}：
                    <el-tag size="small" :type="verdictType(c.verdict)">{{ c.verdict }}</el-tag>
                    {{ c.timeMs }} ms
                  </div>
                  <pre v-if="c.output">{{ c.output }}</pre>
                </div>
              </div>
              <div v-if="ws.caseResults.length" class="mt10">
                <b>用例结果：</b>
                <el-tag v-for="c in ws.caseResults" :key="c.id" class="mr5" :type="verdictType(c.verdict)">
                  #{{ c.caseId }} {{ c.verdict }} {{ c.timeMs }}ms
                </el-tag>
              </div>
            </template>

            <!-- 判断题 -->
            <el-radio-group v-else-if="ws.item.type === 'judgement'" v-model="ws.judgeValue" :disabled="!editable" @change="onInput">
              <el-radio value="true">正确</el-radio>
              <el-radio value="false">错误</el-radio>
            </el-radio-group>

            <!-- 单选 / 多选 -->
            <template v-else-if="ws.item.type === 'single' || ws.item.type === 'multiple'">
              <el-radio-group v-if="ws.item.type === 'single'" v-model="ws.singleKey" :disabled="!editable" @change="onInput">
                <div v-for="opt in ws.options" :key="opt.key" class="opt-row">
                  <el-radio :value="opt.key">{{ opt.key }}. {{ opt.text }}</el-radio>
                </div>
              </el-radio-group>
              <el-checkbox-group v-else v-model="ws.multipleKeys" :disabled="!editable" @change="onInput">
                <div v-for="opt in ws.options" :key="opt.key" class="opt-row">
                  <el-checkbox :value="opt.key">{{ opt.key }}. {{ opt.text }}</el-checkbox>
                </div>
              </el-checkbox-group>
              <div v-if="ws.item.type === 'multiple'" class="text-muted mt5">多选题：全部选对得满分，漏选得一半，有错选不得分。</div>
            </template>

            <!-- 程序填空 -->
            <template v-else-if="ws.item.type === 'blank'">
              <div v-for="(blank, idx) in ws.blankAnswers" :key="idx" class="blank-row">
                <span class="mr5">第 {{ idx + 1 }} 空</span>
                <el-input v-model="ws.blankAnswers[idx]" style="width: 360px" :disabled="!editable" @input="onInput" />
              </div>
            </template>

            <!-- 主观题 -->
            <template v-else-if="ws.item.type === 'subjective'">
              <el-input
                v-model="ws.subjectiveText"
                type="textarea"
                :rows="14"
                :disabled="!editable"
                placeholder="在此作答，可分点陈述思路与关键步骤"
                @input="onInput"
              />
              <div class="text-muted mt5">已写 {{ (ws.subjectiveText || '').length }} 字；本题需教师评阅后计分。</div>
              <div v-if="ws.rubric.length" class="mt10">
                <b>评分标准：</b>
                <el-table border size="small" :data="ws.rubric">
                  <el-table-column label="维度" prop="name" width="160" />
                  <el-table-column label="分值" prop="max" width="90" />
                  <el-table-column label="评分要点" prop="hint" min-width="240" />
                </el-table>
              </div>
            </template>

            <div class="save-hint">{{ ws.saveHint }}</div>
          </template>
        </div>
      </div>
      <template #footer>
        <span v-if="remaining !== null && editable" class="mr10" :class="{ danger: remaining < 300 }">剩余 {{ countdown }}</span>
        <span v-if="remaining !== null && !editable" class="mr10 text-muted">已交卷，服务端截止 {{ ws.attempt?.deadlineAt || '-' }}</span>
        <span class="mr10">总分：{{ ws.attempt?.score ?? 0 }}</span>
        <el-button v-if="editable" type="warning" @click="handleFinish">交 卷</el-button>
        <el-button @click="ws.visible = false">关 闭</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="ci.visible" title="考场签到" width="460px" append-to-body :close-on-click-modal="false">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="考场">{{ ci.room }}</el-descriptions-item>
        <el-descriptions-item label="座位号">{{ ci.seatNo }}</el-descriptions-item>
        <el-descriptions-item label="准考证号">{{ ci.ticketNo }}</el-descriptions-item>
      </el-descriptions>
      <div class="text-muted mt10">请确认你就坐在该座位。正式考试须先签到，监考台以签到记录核对人数。</div>
      <template #footer>
        <el-button @click="ci.visible = false">取消</el-button>
        <el-button type="primary" :loading="ci.loading" @click="doCheckin">签到入座</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjMyActivity" lang="ts">
import { allowedLanguages, listActivityProblems, myActivities, myAttempt, startActivity, submitAttempt } from '@/api/scj/activity';
import { saveAnswer, myAnswers } from '@/api/scj/answer';
import { getProblem, listSamples } from '@/api/scj/problem';
import { addSubmission, getSubmission, listSubmissionCases, listSubmissions, runSample, getSampleRun, SampleRunResult } from '@/api/scj/submission';
import { heartbeat, reportEvent } from '@/api/scj/proctor';
import { checkin, myExams } from '@/api/scj/exam';
import { ScjActivity, ScjAnswer, ScjAttempt, ScjProblem, ScjSubmission, ScjSubmissionCase } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const loading = ref(false);
const activityList = ref<ScjActivity[]>([]);

/** 分区由服务端算（学生本地时钟不可信），这里只做分组与切换 */
const phaseTab = ref<'active' | 'upcoming' | 'closed'>('active');
const grouped = computed(() => {
  const g: Record<'active' | 'upcoming' | 'closed', ScjActivity[]> = { active: [], upcoming: [], closed: [] };
  (activityList.value || []).forEach((row) => {
    g[row.phase && row.phase in g ? row.phase : 'active'].push(row);
  });
  return g;
});
const shownList = computed(() => grouped.value[phaseTab.value]);

function phaseActionText(row: ScjActivity) {
  if (row.phase === 'upcoming') return '未开始';
  if (row.phase === 'closed') return '已结束';
  const attempt = attemptOf(row);
  return attempt?.status === 'in_progress' ? '继续作答' : attempt ? '查看作答' : '开始作答';
}
const attempts = ref<Record<number, ScjAttempt | null>>({});
const examSeats = ref<Record<number, any>>({});

const ci = reactive({
  visible: false,
  loading: false,
  sessionId: 0,
  room: '',
  seatNo: '',
  ticketNo: '',
  activityId: 0
});

interface WsItem extends ScjProblem {
  problemId: number;
  score: number;
}

const ws = reactive({
  visible: false,
  loading: false,
  activity: null as ScjActivity | null,
  attempt: null as ScjAttempt | null,
  items: [] as WsItem[],
  current: 0,
  item: null as WsItem | null,
  samples: [] as any[],
  options: [] as { key: string; text: string }[],
  rubric: [] as { name: string; max: number; hint: string }[],
  languages: [] as string[],
  language: 'python',
  code: '',
  judgeValue: '',
  singleKey: '',
  multipleKeys: [] as string[],
  blankAnswers: [] as string[],
  subjectiveText: '',
  answers: {} as Record<number, ScjAnswer>,
  submitting: false,
  result: null as ScjSubmission | null,
  caseResults: [] as ScjSubmissionCase[],
  submissions: [] as ScjSubmission[],
  sampleRunning: false,
  sampleResult: null as SampleRunResult | null,
  saveHint: ''
});

const editable = computed(() => ws.attempt?.status === 'in_progress');

const remaining = ref<number | null>(null);
let tickTimer: ReturnType<typeof setInterval> | null = null;
let beatTimer: ReturnType<typeof setInterval> | null = null;
let lastBlurReport = 0;
let deadlineWarned = false;

const countdown = computed(() => {
  const seconds = remaining.value ?? 0;
  const m = Math.floor(seconds / 60);
  const sec = seconds % 60;
  return `${m} 分 ${String(sec).padStart(2, '0')} 秒`;
});

function tickCountdown() {
  if (!ws.attempt?.deadlineAt) {
    remaining.value = null;
    return;
  }
  const left = Math.floor((new Date(ws.attempt.deadlineAt as any).getTime() - Date.now()) / 1000);
  remaining.value = Math.max(0, left);
  if (left <= 0 && editable.value && !deadlineWarned) {
    deadlineWarned = true;
    proxy?.$modal.msgWarning('已到截止时间，系统即将自动交卷');
  }
}

function startProctorLoops() {
  stopProctorLoops();
  tickTimer = setInterval(tickCountdown, 1000);
  beatTimer = setInterval(sendHeartbeat, 25000);
  sendHeartbeat();
}

function stopProctorLoops() {
  if (tickTimer) clearInterval(tickTimer);
  if (beatTimer) clearInterval(beatTimer);
  tickTimer = null;
  beatTimer = null;
}

function onWorkspaceClosed() {
  stopProctorLoops();
  activityIdForBeat.value = undefined;
}

function onVisibilityChange() {
  if (document.hidden) onWindowBlur();
}

function sendHeartbeat() {
  if (activityIdForBeat.value) heartbeat(activityIdForBeat.value).catch(() => {});
}

const activityIdForBeat = ref<number | undefined>(undefined);

function onWindowBlur() {
  if (!editable.value || !activityIdForBeat.value) return;
  const now = Date.now();
  if (now - lastBlurReport < 10000) return;
  lastBlurReport = now;
  reportEvent({ activityId: activityIdForBeat.value, type: 'blur', detail: '考试窗口失去焦点' }).catch(() => {});
}

function onPaste(event: ClipboardEvent) {
  if (!editable.value || !activityIdForBeat.value) return;
  const text = event.clipboardData?.getData('text') || '';
  if (text.length > 80) {
    reportEvent({ activityId: activityIdForBeat.value, type: 'paste', detail: `粘贴 ${text.length} 字符` }).catch(() => {});
  }
}
const answeredCount = computed(() => ws.items.filter((it) => answered(it.problemId)).length);

const kindText = (k?: string) => (k ? ({ practice: '练习', homework: '作业', exam: '考试' } as Record<string, string>)[k] || k : '');
const typeText = (t?: string) =>
  ({ programming: '编程题', judgement: '判断题', single: '单选题', multiple: '多选题', blank: '程序填空题', subjective: '主观题' } as Record<string, string>)[t || 'programming'] || t;
const langText = (l: string) => ({ c: 'C', cpp: 'C++', python: 'Python', java: 'Java' } as Record<string, string>)[l] || l;
const verdictType = (v?: string) => {
  if (v === 'AC') return 'success';
  if (!v) return 'info';
  if (v === 'PE' || v === 'CE') return 'info';
  if (v === 'TLE' || v === 'MLE' || v === 'OLE') return 'warning';
  return 'danger';
};
const attemptOf = (row: ScjActivity) => attempts.value[row.id as number];
const attemptText = (row: ScjActivity) => {
  const a = attemptOf(row);
  if (!a) return '未开始';
  return a.status === 'in_progress' ? '作答中' : '已交卷';
};
const attemptType = (row: ScjActivity) => {
  const a = attemptOf(row);
  if (!a) return 'info';
  return a.status === 'in_progress' ? 'warning' : 'success';
};
const latestOf = (problemId: number) => ws.submissions.find((s) => s.problemId === problemId);

function answered(problemId: number) {
  const item = ws.items.find((i) => i.problemId === problemId);
  if (!item) return false;
  const saved = ws.answers[problemId];
  const payload = currentPayload(problemId);
  if (payload && payload !== '{}') return true;
  return saved ? saved.payload !== '{}' && !!saved.payload : false;
}

async function getList() {
  loading.value = true;
  try {
    const res = await myActivities();
    activityList.value = res.data;
    const pairs = await Promise.all(res.data.map((a) => myAttempt(a.id as number)));
    const map: Record<number, ScjAttempt | null> = {};
    res.data.forEach((a, i) => (map[a.id as number] = pairs[i].data));
    attempts.value = map;
    await loadExamSeats();
  } finally {
    loading.value = false;
  }
}

async function loadExamSeats() {
  try {
    const res = await myExams();
    const map: Record<number, any> = {};
    (res.data || []).forEach((s) => (map[s.activityId as number] = s));
    examSeats.value = map;
  } catch {
    examSeats.value = {};
  }
}

const seatOf = (row: ScjActivity) => examSeats.value[row.id as number];

async function doCheckin() {
  ci.loading = true;
  try {
    await checkin({ sessionId: ci.sessionId });
    proxy?.$modal.msgSuccess('已签到入座，可以开始作答');
    ci.visible = false;
    await loadExamSeats();
    const activity = activityList.value.find((a) => a.id === ci.activityId);
    if (activity) await openWorkspace(activity);
  } finally {
    ci.loading = false;
  }
}

function templateOf(lang: string) {
  if (lang === 'java') return 'public class Main {\n    public static void main(String[] args) {\n        \n    }\n}\n';
  if (lang === 'c') return '#include <stdio.h>\n\nint main(void) {\n    return 0;\n}\n';
  if (lang === 'cpp') return '#include <iostream>\nusing namespace std;\n\nint main() {\n    return 0;\n}\n';
  return '# 在此编写代码\n';
}

/** 函数题只写函数定义，编辑器不预置 main/输入输出，避免学生把模板当成待填内容。 */
function starterOf(lang: string) {
  if (ws.item?.functionTemplate) {
    return lang === 'python' ? '# 只写函数定义，输入输出由系统补全\n' : '// 只写函数/方法定义，输入输出由系统补全\n';
  }
  return templateOf(lang);
}

async function openWorkspace(activity: ScjActivity) {
  const seat = seatOf(activity);
  if (seat && seat.checkinStatus !== 'checked_in') {
    Object.assign(ci, {
      visible: true,
      loading: false,
      sessionId: seat.sessionId,
      room: seat.room,
      seatNo: seat.seatNo,
      ticketNo: seat.ticketNo,
      activityId: activity.id
    });
    return;
  }
  ws.visible = true;
  activityIdForBeat.value = activity.id as number;
  stopProctorLoops();
  deadlineWarned = false;
  ws.loading = true;
  ws.activity = activity;
  ws.items = [];
  ws.item = null;
  ws.result = null;
  ws.caseResults = [];
  ws.answers = {};
  try {
    const existing = attemptOf(activity);
    const attemptRes = existing ? { data: existing } : await startActivity(activity.id as number);
    ws.attempt = attemptRes.data;
    tickCountdown();
    // 已交卷的作答只读查看，不再上报心跳与失焦，避免产生无意义的监考告警
    if (ws.attempt?.status === 'in_progress') {
      startProctorLoops();
    }
    const items = await listActivityProblems(activity.id as number);
    const details = await Promise.all(items.data.map((i) => getProblem(i.problemId)));
    ws.items = items.data.map((i, idx) => ({ ...details[idx].data, problemId: i.problemId, score: i.score })) as WsItem[];
    const subs = await listSubmissions(ws.attempt?.id as number);
    ws.submissions = subs.data;
    if (ws.attempt?.id) {
      const answers = await myAnswers(ws.attempt.id);
      const map: Record<number, ScjAnswer> = {};
      (answers.data || []).forEach((a) => (map[a.problemId as number] = a));
      ws.answers = map;
    }
    if (ws.items.length) await selectProblem(0);
  } finally {
    ws.loading = false;
  }
}

/**
 * 草稿语言不在有效集里时提示，但绝不删草稿。
 * 自动保存把源码连同 language 一起存进 scj_answer，静默丢掉学生写了一半的代码是不可接受的损失。
 */
function warnIfDraftLanguageConflict(type: string) {
  if (type !== 'programming' || !ws.item?.problemId) return;
  const saved = ws.answers[ws.item.problemId as number];
  let savedLang = '';
  try {
    savedLang = saved?.payload ? JSON.parse(saved.payload).language || '' : '';
  } catch {
    savedLang = '';
  }
  if (savedLang && !ws.languages.includes(savedLang)) {
    const tip = `你之前保存的是 ${savedLang} 草稿，本题目集要求 ${ws.languages.join('/')}，请改写后提交（草稿已保留）`;
    proxy?.$modal.msgWarning(tip);
  }
}

async function selectProblem(idx: number) {
  await flushPendingSave();
  ws.current = idx;
  ws.item = ws.items[idx];
  const type = ws.item.type || 'programming';
  if (type === 'programming') {
    const allowed = await allowedLanguages(ws.activity?.id as number, ws.item.problemId as number);
    ws.languages = (allowed.data || []).filter(Boolean);
  } else {
    ws.languages = [];
  }
  // 有效集的第一个作默认，不再硬编码"有 python 就选 python"
  ws.language = ws.languages[0];
  warnIfDraftLanguageConflict(type);
  ws.samples = type === 'programming' ? (await listSamples(ws.item.problemId as number)).data : [];
  try {
    ws.options = ws.item.optionsJson ? JSON.parse(ws.item.optionsJson) : [];
  } catch {
    ws.options = [];
  }
  try {
    ws.rubric = ws.item.rubricJson ? JSON.parse(ws.item.rubricJson) : [];
  } catch {
    ws.rubric = [];
  }
  restoreFromSaved(type);
  const latest = latestOf(ws.item.problemId);
  ws.result = type === 'programming' ? latest || null : null;
  ws.caseResults = type === 'programming' && latest ? (await listSubmissionCases(latest.id as number)).data : [];
  ws.sampleResult = null;
  ws.saveHint = '';
}

function restoreFromSaved(type: string) {
  const saved = ws.answers[ws.item!.problemId];
  let parsed: any = {};
  try {
    parsed = saved?.payload ? JSON.parse(saved.payload) : {};
  } catch {
    parsed = {};
  }
  if (type === 'programming') {
    ws.code = parsed.code || localStorage.getItem(draftKey()) || starterOf(ws.language);
  } else if (type === 'judgement') {
    ws.judgeValue = parsed.value === undefined ? '' : String(parsed.value);
  } else if (type === 'single') {
    ws.singleKey = parsed.key || '';
  } else if (type === 'multiple') {
    ws.multipleKeys = Array.isArray(parsed.keys) ? [...parsed.keys] : [];
  } else if (type === 'blank') {
    const count = (ws.item as any).blankCount || (Array.isArray(parsed.blanks) ? parsed.blanks.length : 1);
    ws.blankAnswers = Array.from({ length: count }, (_, i) => (Array.isArray(parsed.blanks) ? parsed.blanks[i] || '' : ''));
  } else if (type === 'subjective') {
    ws.subjectiveText = parsed.text || localStorage.getItem(draftKey()) || '';
  }
}

function currentPayload(problemId?: number): string | null {
  const id = problemId ?? ws.item?.problemId;
  if (!id || !ws.item || ws.item.problemId !== id) return null;
  const type = ws.item.type || 'programming';
  if (type === 'programming') {
    // 编辑器里未改动的模板代码不算作答，否则答题卡与监考进度会把"打开过"当成"答过"
    const code = ws.code.trim();
    if (!code || code === starterOf(ws.language).trim()) return null;
    return JSON.stringify({ code: ws.code, language: ws.language });
  }
  if (type === 'judgement') return ws.judgeValue ? JSON.stringify({ value: ws.judgeValue }) : null;
  if (type === 'single') return ws.singleKey ? JSON.stringify({ key: ws.singleKey }) : null;
  if (type === 'multiple') return ws.multipleKeys.length ? JSON.stringify({ keys: [...ws.multipleKeys] }) : null;
  if (type === 'blank') {
    return ws.blankAnswers.some((b) => (b || '').trim()) ? JSON.stringify({ blanks: ws.blankAnswers.map((b) => (b || '').trim()) }) : null;
  }
  if (type === 'subjective') return ws.subjectiveText.trim() ? JSON.stringify({ text: ws.subjectiveText }) : null;
  return null;
}

let saveTimer: ReturnType<typeof setTimeout> | null = null;
let pendingSave: Promise<any> | null = null;

function onInput() {
  if (!editable.value || !ws.item) return;
  saveLocalDraft();
  if (saveTimer) clearTimeout(saveTimer);
  ws.saveHint = '正在保存…';
  const problemId = ws.item.problemId;
  const payload = currentPayload(problemId);
  saveTimer = setTimeout(() => {
    pendingSave = doSave(problemId, payload).finally(() => (pendingSave = null));
  }, 1200);
}

async function flushPendingSave() {
  if (saveTimer) {
    clearTimeout(saveTimer);
    saveTimer = null;
    await doSave(ws.item?.problemId, currentPayload());
  }
  if (pendingSave) await pendingSave;
}

async function doSave(problemId: number | undefined, payload: string | null) {
  if (!problemId || !ws.attempt || !payload) {
    ws.saveHint = '';
    return;
  }
  try {
    const res = await saveAnswer({ attemptId: ws.attempt.id as number, problemId, payload });
    ws.answers[problemId] = res.data;
    ws.saveHint = '已保存 ' + new Date().toLocaleTimeString();
  } catch {
    ws.saveHint = '保存失败，可重试或稍后自动重存';
  }
}

function draftKey() {
  return `scj:draft:${ws.attempt?.id}:${ws.item?.problemId}:${ws.language}`;
}

function saveLocalDraft() {
  if (!ws.item) return;
  const type = ws.item.type || 'programming';
  if (type === 'programming') localStorage.setItem(draftKey(), ws.code);
  if (type === 'subjective') localStorage.setItem(draftKey(), ws.subjectiveText);
}

function onLanguageChange() {
  const saved = ws.answers[ws.item?.problemId as number];
  let parsed: any = {};
  try {
    parsed = saved?.payload ? JSON.parse(saved.payload) : {};
  } catch {
    parsed = {};
  }
  // 答卷里保存的是某种语言的源码，切换语言时不能把旧语言代码灌进新编辑器
  const savedCode = parsed.code && (!parsed.language || parsed.language === ws.language) ? parsed.code : null;
  ws.code = savedCode || localStorage.getItem(draftKey()) || starterOf(ws.language);
  onInput();
}

async function handleSubmit() {
  if (!ws.attempt || !ws.item) return;
  ws.submitting = true;
  try {
    await doSave(ws.item.problemId, currentPayload());
    const res = await addSubmission({
      attemptId: ws.attempt.id as number,
      problemId: ws.item.problemId,
      language: ws.language,
      sourceCode: ws.code
    });
    const subId = res.data;
    await pollSubmission(subId);
    ws.submissions = (await listSubmissions(ws.attempt.id as number)).data;
    const refreshed = await myAttempt(ws.activity?.id as number);
    if (refreshed.data) ws.attempt = refreshed.data;
  } finally {
    ws.submitting = false;
  }
}

async function pollSubmission(id: number) {
  for (let i = 0; i < 60; i++) {
    const res = await getSubmission(id);
    const sub = res.data;
    ws.result = sub;
    if (sub.status === 'finished') {
      ws.caseResults = (await listSubmissionCases(id)).data;
      const map: Record<string, string> = { AC: '通过', WA: '答案错误', TLE: '超时', MLE: '内存超限', RE: '运行错误', CE: '编译错误', PE: '格式错误', OLE: '输出超限', SE: '系统错误' };
      proxy?.$modal.msgSuccess(`评测完成：${map[sub.verdict || ''] || sub.verdict}，得分 ${sub.score}`);
      return;
    }
    await new Promise((r) => setTimeout(r, 1000));
  }
  proxy?.$modal.msgError('评测超时，请稍后在提交记录中查看');
}

async function handleSample() {
  if (!ws.attempt || !ws.item || !ws.samples.length) return;
  ws.sampleRunning = true;
  ws.sampleResult = null;
  try {
    await doSave(ws.item.problemId, currentPayload());
    const res = await runSample({
      attemptId: ws.attempt.id as number,
      problemId: ws.item.problemId,
      language: ws.language,
      sourceCode: ws.code
    });
    await pollSample(res.data.runId);
  } finally {
    ws.sampleRunning = false;
  }
}

async function pollSample(runId: string) {
  for (let i = 0; i < 30; i++) {
    const res = await getSampleRun(runId);
    if (res.data.status === 'finished') {
      ws.sampleResult = res.data;
      return;
    }
    await new Promise((r) => setTimeout(r, 1000));
  }
  proxy?.$modal.msgWarning('样例仍在排队：请确认评测服务已启动后重试');
}

async function handleFinish() {
  await proxy?.$modal.confirm('交卷后不可再提交，确认交卷吗？');
  // 每题切换/输入时已落库，这里只需把当前题的防抖保存冲掉
  await flushPendingSave();
  await submitAttempt(ws.attempt?.id as number);
  proxy?.$modal.msgSuccess('已交卷');
  ws.visible = false;
  onWorkspaceClosed();
  getList();
}

const route = useRoute();

async function autoOpenFromQuery() {
  if (String(route.query.auto ?? '') !== '1') return;
  const id = Number(route.query.activityId);
  if (!Number.isFinite(id) || id <= 0) return;
  const target = activityList.value.find((a) => Number(a.id) === id);
  if (!target) {
    proxy?.$modal.msgWarning('未找到该考试，请联系监考');
    return;
  }
  if (target.status === 'closed') {
    proxy?.$modal.msgWarning('该考试已归档，无法作答');
    return;
  }
  try {
    await openWorkspace(target);
  } catch (e: any) {
    proxy?.$modal.msgWarning(e?.message || '进入答题失败，请稍后重试');
  }
}

onMounted(async () => {
  window.addEventListener('blur', onWindowBlur);
  document.addEventListener('visibilitychange', onVisibilityChange);
  await getList();
  await autoOpenFromQuery();
});

onUnmounted(() => {
  stopProctorLoops();
  window.removeEventListener('blur', onWindowBlur);
  document.removeEventListener('visibilitychange', onVisibilityChange);
});
</script>

<style scoped>
.ws-body {
  display: flex;
  gap: 12px;
  min-height: 60vh;
}
.ws-left {
  width: 250px;
  border-right: 1px solid var(--el-border-color-light);
  padding-right: 8px;
  max-height: 70vh;
  overflow: auto;
}
.ws-item {
  padding: 8px;
  border-radius: 6px;
  cursor: pointer;
  margin-bottom: 6px;
  border: 1px solid transparent;
}
.ws-item:hover {
  background: var(--el-fill-color-light);
}
.ws-item.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.ws-item-title {
  font-size: 13px;
  margin-bottom: 4px;
}
.ws-item-meta {
  display: flex;
  gap: 6px;
}
.ws-progress {
  margin-top: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.ws-right {
  flex: 1;
  min-width: 0;
  max-height: 70vh;
  overflow: auto;
  padding-right: 4px;
}
.ws-statement {
  white-space: pre-wrap;
  margin: 8px 0;
  line-height: 1.6;
}
.ws-sample pre,
.ws-compile pre {
  background: var(--el-fill-color-light);
  padding: 6px 8px;
  border-radius: 4px;
  margin: 4px 0 8px;
  white-space: pre-wrap;
}
.ws-editor-bar {
  display: flex;
  align-items: center;
  margin: 12px 0 6px;
}
.ws-code :deep(textarea) {
  font-family: Consolas, 'Courier New', monospace;
  font-size: 13px;
  line-height: 1.5;
}
.opt-row {
  margin-bottom: 6px;
}
.blank-row {
  display: flex;
  align-items: center;
  margin-bottom: 8px;
}
.save-hint {
  margin-top: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.text-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
