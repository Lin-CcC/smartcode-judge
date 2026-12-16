<template>
  <div class="p-2">
    <el-card shadow="hover" class="mb10">
      <el-form :inline="true" :model="queryParams">
        <el-form-item label="课程">
          <el-select v-model="queryParams.courseId" placeholder="全部课程" clearable style="width: 220px" @change="handleQuery">
            <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="queryParams.title" placeholder="题目标题" clearable @keyup.enter="handleQuery" />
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
            <el-button v-hasPermi="['scj:problem:edit']" type="primary" plain icon="Plus" @click="handleAdd">新增题目</el-button>
          </el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="problemList">
        <el-table-column label="ID" prop="id" width="80" />
        <el-table-column label="标题" prop="title" min-width="180" />
        <el-table-column label="题型" width="110">
          <template #default="scope">{{ typeText(scope.row.type) }}</template>
        </el-table-column>
        <el-table-column label="难度" prop="difficulty" width="80" />
        <el-table-column label="语言" prop="languages" width="160" />
        <el-table-column label="状态" width="110">
          <template #default="scope">
            <el-tag :type="scope.row.status === 'published' ? 'success' : 'warning'">
              {{ scope.row.status === 'published' ? '已发布' : '草稿' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="自检" width="100">
          <template #default="scope">
            <el-tag v-if="selftestBadge(scope.row.id) === true" type="success">通过</el-tag>
            <el-tag v-else-if="selftestBadge(scope.row.id) === false" type="info">未通过</el-tag>
            <span v-else class="text-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="提交通过率" width="190">
          <template #default="scope">
            <template v-if="statOf(scope.row.id)">
              <el-progress :percentage="toPct(statOf(scope.row.id)!.passRate)" :stroke-width="10" />
              <div class="text-muted">
                {{ statOf(scope.row.id)!.acceptCount }}/{{ statOf(scope.row.id)!.submitCount }} 次 · {{ statOf(scope.row.id)!.submitUsers }} 人提交
              </div>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="scope">
            <el-button v-hasPermi="['scj:problem:edit']" link type="primary" icon="Edit" @click="handleUpdate(scope.row)">编辑</el-button>
            <el-button v-hasPermi="['scj:problem:edit']" v-if="scope.row.status !== 'published'" link type="success" @click="handlePublish(scope.row)"
              >发布</el-button
            >
            <el-button v-hasPermi="['scj:problem:edit']" link type="danger" icon="Delete" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.title" width="980px" append-to-body top="5vh">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="所属课程" prop="courseId">
              <el-select v-model="form.courseId" placeholder="请选择课程" style="width: 100%">
                <el-option v-for="c in courses" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="标题" prop="title">
              <el-input v-model="form.title" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="题型">
              <el-select v-model="form.type" style="width: 100%">
                <el-option label="编程题" value="programming" />
                <el-option label="判断题" value="judgement" />
                <el-option label="单选题" value="single" />
                <el-option label="多选题" value="multiple" />
                <el-option label="程序填空题" value="blank" />
                <el-option label="主观题（需评阅）" value="subjective" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="难度">
              <el-input-number v-model="form.difficulty" :min="1" :max="5" />
            </el-form-item>
          </el-col>
          <el-col :span="8" v-if="form.type === 'programming' && !functionMode">
            <el-form-item label="支持语言">
              <el-checkbox-group v-model="languageList">
                <el-checkbox value="c">C</el-checkbox>
                <el-checkbox value="cpp">C++</el-checkbox>
                <el-checkbox value="python">Python</el-checkbox>
                <el-checkbox value="java">Java</el-checkbox>
              </el-checkbox-group>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16" v-if="form.type === 'programming'">
          <el-col :span="12">
            <el-form-item label="时间限制">
              <el-input-number v-model="form.timeLimitMs" :min="100" :step="100" /> ms
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="内存限制">
              <el-input-number v-model="form.memoryLimitMb" :min="16" :step="16" /> MB
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="题面" prop="statementMd">
          <el-input v-model="form.statementMd" type="textarea" :rows="4" placeholder="支持 Markdown" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="输入说明">
              <el-input v-model="form.inputSpec" type="textarea" :rows="2" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="输出说明">
              <el-input v-model="form.outputSpec" type="textarea" :rows="2" />
            </el-form-item>
          </el-col>
        </el-row>

        <template v-if="form.type === 'judgement'">
          <el-divider content-position="left">正确答案</el-divider>
          <el-radio-group v-model="judgeAnswer">
            <el-radio value="true">正确</el-radio>
            <el-radio value="false">错误</el-radio>
          </el-radio-group>
        </template>

        <template v-if="form.type === 'single' || form.type === 'multiple'">
          <el-divider content-position="left">选项与正确答案</el-divider>
          <el-table :data="optionRows" border size="small">
            <el-table-column label="标号" width="90">
              <template #default="scope">
                <el-input v-model="scope.row.key" maxlength="2" />
              </template>
            </el-table-column>
            <el-table-column label="选项内容" min-width="300">
              <template #default="scope">
                <el-input v-model="scope.row.text" />
              </template>
            </el-table-column>
            <el-table-column :label="form.type === 'multiple' ? '选中（多选，漏选得一半）' : '正确答案'" width="150">
              <template #default="scope">
                <el-checkbox
                  :model-value="answerKeys.includes(scope.row.key)"
                  @change="(checked: boolean) => toggleAnswerKey(scope.row.key, checked)"
                />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80">
              <template #default="scope">
                <el-button link type="danger" @click="optionRows.splice(scope.$index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button class="mt10" icon="Plus" @click="addOption">添加选项</el-button>
        </template>

        <template v-if="form.type === 'blank'">
          <el-divider content-position="left">各空正确答案（按顺序，逐空等分给分）</el-divider>
          <div v-for="(blank, idx) in blankAnswers" :key="idx" class="blank-row">
            <span class="mr5">第 {{ idx + 1 }} 空</span>
            <el-input v-model="blankAnswers[idx]" style="width: 320px" />
            <el-button link type="danger" class="ml10" @click="blankAnswers.splice(idx, 1)">删除</el-button>
          </div>
          <el-button class="mt10" icon="Plus" @click="blankAnswers.push('')">添加空</el-button>
        </template>

        <template v-if="form.type === 'subjective'">
          <el-divider content-position="left">评分标准（供教师评阅与 LLM 建议共用）</el-divider>
          <el-table :data="rubricRows" border size="small">
            <el-table-column label="维度" min-width="160">
              <template #default="scope">
                <el-input v-model="scope.row.name" placeholder="如：正确性" />
              </template>
            </el-table-column>
            <el-table-column label="满分" width="120">
              <template #default="scope">
                <el-input-number v-model="scope.row.max" :min="0" :max="100" size="small" />
              </template>
            </el-table-column>
            <el-table-column label="评分要点" min-width="280">
              <template #default="scope">
                <el-input v-model="scope.row.hint" placeholder="给分/扣分的具体依据" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80">
              <template #default="scope">
                <el-button link type="danger" @click="rubricRows.splice(scope.$index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button class="mt10" icon="Plus" @click="rubricRows.push({ name: '', max: 5, hint: '' })">添加维度</el-button>
        </template>

        <template v-if="form.type === 'programming'">
          <el-divider content-position="left">函数题（可选）</el-divider>
          <el-form-item label="函数题模式">
            <el-switch v-model="functionMode" @change="onFunctionModeChange" />
            <span class="text-muted ml10">学生只写函数/方法定义，系统按模板补全输入输出后再评测</span>
          </el-form-item>
          <template v-if="functionMode">
            <el-form-item label="使用语言">
              <el-select v-model="form.functionLanguage" style="width: 160px">
                <el-option v-for="l in allLanguages" :key="l" :label="l" :value="l" />
              </el-select>
              <span class="text-muted ml10">函数题只能绑定一种语言</span>
            </el-form-item>
            <el-form-item label="代码模板">
              <el-input
                v-model="form.functionTemplate"
                type="textarea"
                :rows="10"
                spellcheck="false"
                :placeholder="functionPlaceholder"
              />
            </el-form-item>
          </template>

          <el-divider content-position="left">测试用例</el-divider>
          <el-table :data="form.cases" border size="small">
            <el-table-column label="输入" min-width="220">
              <template #default="scope">
                <el-input v-model="scope.row.inputData" type="textarea" :rows="2" />
              </template>
            </el-table-column>
            <el-table-column label="期望输出" min-width="220">
              <template #default="scope">
                <el-input v-model="scope.row.expectedOutput" type="textarea" :rows="2" />
              </template>
            </el-table-column>
            <el-table-column label="分值" width="110">
              <template #default="scope">
                <el-input-number v-model="scope.row.score" :min="0" :max="100" size="small" />
              </template>
            </el-table-column>
            <el-table-column label="样例" width="80">
              <template #default="scope">
                <el-checkbox v-model="scope.row.sampleFlag" true-value="Y" false-value="N" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80">
              <template #default="scope">
                <el-button link type="danger" @click="form.cases.splice(scope.$index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button class="mt10" icon="Plus" @click="addCase">添加用例</el-button>

          <template v-if="form.id">
            <el-divider content-position="left">参考解与自测</el-divider>
            <div class="text-muted mb10">自测按「已保存」的测试用例运行；改完用例请先点下方「保 存」，再回来运行。</div>
            <el-form-item label="自测语言">
              <el-select v-model="st.language" style="width: 160px" @change="fillRefSolution">
                <el-option v-for="l in supportedLanguages" :key="l" :label="l" :value="l" />
              </el-select>
              <el-tag v-if="st.passed === true" type="success" style="margin-left: 10px">自检通过</el-tag>
              <el-tag v-else-if="st.passed === false" type="info" style="margin-left: 10px">自检未通过</el-tag>
            </el-form-item>
            <el-form-item label="参考解">
              <el-input
                v-model="st.sourceCode"
                type="textarea"
                :rows="8"
                placeholder="你自己的正确代码，用来验证题面与用例是否自洽；留空保存即删除该语言的参考解"
              />
            </el-form-item>
            <el-form-item>
              <el-button v-hasPermi="['scj:problem:edit']" @click="saveRefSolution">保存参考解</el-button>
              <el-button v-hasPermi="['scj:problem:edit']" type="primary" :loading="st.running" @click="runSelftest">编译运行</el-button>
              <span v-if="st.run" class="text-muted" style="margin-left: 10px">
                {{
                  st.run.status === 'finished' || st.run.status === 'failed'
                    ? '判定 ' + (st.run.verdict || st.run.status)
                    : '评测中：' + st.run.status
                }}
              </span>
            </el-form-item>
            <el-table v-if="st.run && st.run.cases && st.run.cases.length" :data="st.run.cases" border size="small">
              <el-table-column label="用例" prop="sortNo" width="70" />
              <el-table-column label="性质" width="80">
                <template #default="scope">{{ scope.row.sampleFlag === 'Y' ? '样例' : '隐藏' }}</template>
              </el-table-column>
              <el-table-column label="判定" prop="verdict" width="110" />
              <el-table-column label="耗时" width="90">
                <template #default="scope">{{ scope.row.timeMs == null ? '—' : scope.row.timeMs + ' ms' }}</template>
              </el-table-column>
              <el-table-column label="输出节选" prop="outputExcerpt" min-width="220" show-overflow-tooltip />
            </el-table>
            <el-input
              v-if="st.run && (st.run.failReason || st.run.compileOutput)"
              :model-value="st.run.failReason || st.run.compileOutput"
              type="textarea"
              :rows="4"
              readonly
              style="margin-top: 10px"
            />
          </template>
        </template>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="submitForm">保 存</el-button>
        <el-button @click="dialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjProblem" lang="ts">
import {
  addProblem,
  delProblem,
  getLatestSelftest,
  getProblem,
  getSelftest,
  listCases,
  listProblem,
  listSolutions,
  publishProblem,
  runSelftest as apiRunSelftest,
  saveSolution,
  updateProblem
} from '@/api/scj/problem';
import { myCourses } from '@/api/scj/course';
import { problemStats } from '@/api/scj/stats';
import { ScjCourse, ScjProblem, ScjProblemCase, ScjProblemSolution, ScjProblemStat, ScjSelftestRun } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const loading = ref(false);
const problemList = ref<ScjProblem[]>([]);
const stats = ref<Record<number, ScjProblemStat>>({});
const courses = ref<ScjCourse[]>([]);
const total = ref(0);
const queryParams = reactive({ pageNum: 1, pageSize: 10, courseId: undefined as any, title: '' });
const dialog = reactive({ visible: false, title: '' });
const formRef = ref<ElFormInstance>();
const languageList = ref<string[]>(['python']);
const allLanguages = ['python', 'java', 'c', 'cpp'];
const functionMode = ref(false);
const functionPlaceholder =
  '用 {{code}} 标记学生代码插入点，例如：\nimport sys\n\n{{code}}\n\nif __name__ == \'__main__\':\n    main()';
const optionRows = ref<{ key: string; text: string }[]>([]);
const answerKeys = ref<string[]>([]);
const judgeAnswer = ref('true');
const blankAnswers = ref<string[]>([]);
const rubricRows = ref<{ name: string; max: number; hint: string }[]>([]);
const badges = ref<Record<number, boolean | null>>({});
const st = reactive<{
  language: string;
  sourceCode: string;
  solutions: ScjProblemSolution[];
  run: ScjSelftestRun | null;
  passed: boolean | null;
  running: boolean;
}>({ language: 'python', sourceCode: '', solutions: [], run: null, passed: null, running: false });
const supportedLanguages = computed<string[]>(() => (languageList.value.length ? [...languageList.value] : ['python', 'java', 'c', 'cpp']));

function addOption() {
  optionRows.value.push({ key: String.fromCharCode(65 + optionRows.value.length), text: '' });
}

/** el-checkbox 单独使用时不支持数组 v-model，这里手动维护答案集合。 */
function toggleAnswerKey(key: string, checked: boolean) {
  const index = answerKeys.value.indexOf(key);
  if (checked && index < 0) answerKeys.value.push(key);
  if (!checked && index >= 0) answerKeys.value.splice(index, 1);
}

function onFunctionModeChange(on: boolean) {
  if (on) {
    form.functionLanguage = languageList.value[0] || 'python';
  } else {
    form.functionTemplate = undefined;
    form.functionLanguage = undefined;
  }
}

function resetTypeEditors() {
  optionRows.value = [];
  answerKeys.value = [];
  judgeAnswer.value = 'true';
  blankAnswers.value = [''];
  rubricRows.value = [];
}

function parseTypeEditors(detail: ScjProblem) {
  resetTypeEditors();
  try {
    optionRows.value = detail.optionsJson ? JSON.parse(detail.optionsJson) : [];
  } catch {
    optionRows.value = [];
  }
  try {
    const answer = detail.answerJson ? JSON.parse(detail.answerJson) : {};
    if (Array.isArray(answer.keys)) answerKeys.value = answer.keys;
    if (answer.key) answerKeys.value = [answer.key];
    if (answer.value !== undefined) judgeAnswer.value = String(answer.value);
    if (Array.isArray(answer.blanks)) blankAnswers.value = answer.blanks;
  } catch {
    answerKeys.value = [];
  }
  try {
    rubricRows.value = detail.rubricJson ? JSON.parse(detail.rubricJson) : [];
  } catch {
    rubricRows.value = [];
  }
}
const form = reactive<ScjProblem & { cases: ScjProblemCase[] }>({
  courseId: undefined,
  title: '',
  type: 'programming',
  difficulty: 1,
  statementMd: '',
  inputSpec: '',
  outputSpec: '',
  timeLimitMs: 3000,
  memoryLimitMb: 128,
  cases: []
});
const rules = {
  title: [{ required: true, message: '标题不能为空', trigger: 'blur' }],
  statementMd: [{ required: true, message: '题面不能为空', trigger: 'blur' }],
  courseId: [{ required: true, message: '请选择课程', trigger: 'change' }]
};

async function getList() {
  loading.value = true;
  try {
    const res: any = await listProblem(queryParams);
    problemList.value = res.rows;
    total.value = res.total;
    loadStats();
    loadSelftestBadges();
  } finally {
    loading.value = false;
  }
}

async function loadStats() {
  const ids = problemList.value.map((p) => p.id).filter(Boolean);
  if (!ids.length) {
    stats.value = {};
    return;
  }
  const res = await problemStats(ids);
  const map: Record<number, ScjProblemStat> = {};
  (res.data || []).forEach((s) => (map[s.problemId] = s));
  stats.value = map;
}

const statOf = (id: number) => stats.value[id];
const selftestBadge = (id: number) => badges.value[id];

async function loadSelftestBadges() {
  const ids = problemList.value.map((p) => p.id).filter(Boolean) as number[];
  const map: Record<number, boolean | null> = {};
  await Promise.all(
    ids.map(async (id) => {
      try {
        const res = await getLatestSelftest(id);
        map[id] = !!res.data?.passed;
      } catch {
        map[id] = null;
      }
    })
  );
  badges.value = map;
}

function resetSelftestPanel() {
  st.sourceCode = '';
  st.solutions = [];
  st.run = null;
  st.passed = null;
  st.running = false;
}

async function openSelftest(problemId: number) {
  resetSelftestPanel();
  st.language = supportedLanguages.value[0];
  try {
    const [latest, sols] = await Promise.all([getLatestSelftest(problemId), listSolutions(problemId)]);
    st.run = latest.data?.run || null;
    st.passed = !!latest.data?.passed;
    st.solutions = sols.data || [];
  } catch {
    st.solutions = [];
  }
  fillRefSolution();
}

function fillRefSolution() {
  const hit = st.solutions.find((s) => s.language === st.language);
  st.sourceCode = hit ? hit.sourceCode : '';
}

async function saveRefSolution() {
  if (!form.id) {
    proxy?.$modal.msgError('请先保存题目');
    return;
  }
  if (!st.sourceCode.trim()) {
    await proxy?.$modal.confirm('参考解为空会删除该语言已存的参考解，确认？');
  }
  const id = form.id as number;
  await saveSolution(id, { language: st.language, sourceCode: st.sourceCode });
  proxy?.$modal.msgSuccess('参考解已保存');
  st.solutions = (await listSolutions(id)).data || [];
  fillRefSolution();
}

async function runSelftest() {
  if (!form.id) {
    proxy?.$modal.msgError('请先保存题目再自测');
    return;
  }
  if (!st.sourceCode.trim()) {
    proxy?.$modal.msgError('请填写参考解，或从已保存的参考解里选一份');
    return;
  }
  const id = form.id as number;
  st.running = true;
  try {
    const res = await apiRunSelftest(id, { language: st.language, sourceCode: st.sourceCode });
    const runId = res.data;
    let run: ScjSelftestRun = { id: runId, problemId: id, actorRole: 'teacher', caseScope: 'all', language: st.language, status: 'queued' };
    st.run = run;
    const deadline = Date.now() + 60000;
    while (run.status === 'queued' || run.status === 'running') {
      if (Date.now() > deadline) break;
      await new Promise((r) => setTimeout(r, 1500));
      run = (await getSelftest(runId)).data;
      st.run = run;
    }
    if (run.status === 'queued' || run.status === 'running') {
      proxy?.$modal.msgWarning('评测仍在进行，稍后重新打开本题可查看结果');
    }
    const latest = await getLatestSelftest(id);
    st.passed = !!latest.data?.passed;
    badges.value = { ...badges.value, [id]: st.passed };
  } finally {
    st.running = false;
  }
}
const typeText = (t?: string) =>
  ({ programming: '编程题', judgement: '判断题', single: '单选题', multiple: '多选题', blank: '程序填空', subjective: '主观题' } as Record<string, string>)[t || 'programming'] || t;
const toPct = (v?: number) => Math.min(100, Math.max(0, Math.round(Number(v || 0))));

function handleQuery() {
  queryParams.pageNum = 1;
  getList();
}

function resetQuery() {
  queryParams.courseId = undefined;
  queryParams.title = '';
  handleQuery();
}

function addCase() {
  form.cases.push({ inputData: '', expectedOutput: '', score: 10, sortNo: form.cases.length + 1, sampleFlag: 'N' });
}

async function handleAdd() {
  resetFormFields();
  addCase();
  dialog.title = '新增题目';
  dialog.visible = true;
}

function resetFormFields() {
  Object.assign(form, {
    id: undefined,
    courseId: queryParams.courseId,
    title: '',
    type: 'programming',
    difficulty: 1,
    statementMd: '',
    inputSpec: '',
    outputSpec: '',
    timeLimitMs: 3000,
    memoryLimitMb: 128,
    languages: undefined,
    functionTemplate: undefined,
    functionLanguage: undefined,
    status: undefined,
    optionsJson: undefined,
    answerJson: undefined,
    rubricJson: undefined,
    cases: []
  });
  languageList.value = ['python'];
  functionMode.value = false;
  resetTypeEditors();
  resetSelftestPanel();
}

async function handleUpdate(row: ScjProblem) {
  const res = await getProblem(row.id as number);
  const detail = res.data;
  const casesRes = await listCases(row.id as number);
  resetFormFields();
  Object.assign(form, detail, { cases: casesRes.data.map((c) => ({ ...c })) });
  languageList.value = (detail.languages || 'python').split(',');
  functionMode.value = !!detail.functionTemplate;
  if (functionMode.value && detail.functionLanguage) {
    languageList.value = [detail.functionLanguage];
  }
  parseTypeEditors(detail);
  dialog.title = '编辑题目';
  dialog.visible = true;
  openSelftest(row.id as number);
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  const type = form.type || 'programming';
  if (type === 'programming' && !form.cases.length) {
    proxy?.$modal.msgError('编程题至少需要一个测试用例');
    return;
  }
  if (type === 'programming' && functionMode.value) {
    const template = (form.functionTemplate || '').trim();
    if (!template) {
      proxy?.$modal.msgError('函数题需要填写代码模板');
      return;
    }
    if (!template.includes('{{code}}')) {
      proxy?.$modal.msgError('代码模板需要用 {{code}} 标记学生代码插入点');
      return;
    }
    if (!form.functionLanguage) {
      proxy?.$modal.msgError('请选择函数题语言');
      return;
    }
    if (!languageList.value.includes(form.functionLanguage)) {
      // 切到函数题后单语言即生效，避免与"支持语言"多选项打架
      languageList.value = [form.functionLanguage];
    }
  }
  let optionsJson: string | undefined;
  let answerJson: string | undefined;
  let rubricJson: string | undefined;
  if (type === 'judgement') {
    answerJson = JSON.stringify({ value: judgeAnswer.value === 'true' });
  } else if (type === 'single' || type === 'multiple') {
    const filled = optionRows.value.filter((o) => o.key && o.text);
    if (filled.length < 2) {
      proxy?.$modal.msgError('至少需要两个有内容的选项');
      return;
    }
    if (answerKeys.value.length === 0) {
      proxy?.$modal.msgError('请勾选正确答案');
      return;
    }
    if (type === 'single' && answerKeys.value.length > 1) {
      proxy?.$modal.msgError('单选题只能有一个正确答案');
      return;
    }
    const keys = filled.map((o) => o.key.trim().toUpperCase());
    if (new Set(keys).size !== keys.length) {
      proxy?.$modal.msgError('选项字母不能重复');
      return;
    }
    if (answerKeys.value.some((k) => !keys.includes(k))) {
      proxy?.$modal.msgError('正确答案不在选项中，请重新勾选');
      return;
    }
    optionsJson = JSON.stringify(filled.map((o) => ({ key: o.key.trim().toUpperCase(), text: o.text })));
    answerJson = JSON.stringify(type === 'single' ? { key: answerKeys.value[0] } : { keys: answerKeys.value });
  } else if (type === 'blank') {
    const blanks = blankAnswers.value.map((b) => (b || '').trim());
    if (!blanks.length || blanks.every((b) => !b)) {
      proxy?.$modal.msgError('请至少填写一个空的正确答案');
      return;
    }
    if (blanks.some((b) => !b)) {
      proxy?.$modal.msgError('请填写全部空的正确答案（中间不能留空）');
      return;
    }
    answerJson = JSON.stringify({ blanks });
  } else if (type === 'subjective') {
    const rubric = rubricRows.value.filter((r) => r.name);
    if (!rubric.length) {
      proxy?.$modal.msgError('主观题至少需要一个评分维度');
      return;
    }
    rubricJson = JSON.stringify(rubric);
  }
  const payload = {
    ...form,
    type,
    functionTemplate: type === 'programming' && functionMode.value ? form.functionTemplate : undefined,
    functionLanguage: type === 'programming' && functionMode.value ? form.functionLanguage : undefined,
    languages: type === 'programming' && functionMode.value ? form.functionLanguage : languageList.value.join(','),
    optionsJson,
    answerJson,
    rubricJson
  };
  if (payload.id) {
    await updateProblem(payload);
    proxy?.$modal.msgSuccess('修改成功');
  } else {
    await addProblem(payload);
    proxy?.$modal.msgSuccess('新增成功');
  }
  dialog.visible = false;
  getList();
}

async function handlePublish(row: ScjProblem) {
  await publishProblem(row.id as number);
  proxy?.$modal.msgSuccess('已发布');
  getList();
}

async function handleDelete(row: ScjProblem) {
  await proxy?.$modal.confirm('确认删除题目「' + row.title + '」吗？');
  await delProblem(row.id as number);
  proxy?.$modal.msgSuccess('删除成功');
  getList();
}

onMounted(async () => {
  const res = await myCourses();
  courses.value = res.data;
  getList();
});
</script>
