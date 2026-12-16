<template>
  <div class="p-2">
    <el-row :gutter="12" class="mb10">
      <el-col :span="6">
        <el-card shadow="never">
          <div class="stat-label">本月已用（分）</div>
          <div class="stat-value">{{ quota.usedFen ?? '-' }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <div class="stat-label">本月额度（分）</div>
          <div class="stat-value">{{ quota.limitFen > 0 ? quota.limitFen : '不限' }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <div class="stat-label">剩余（分）</div>
          <div class="stat-value">{{ quota.remainingFen < 0 ? '不限' : quota.remainingFen }}</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never">
          <div class="stat-label">本月 token（入 / 出）</div>
          <div class="stat-value">{{ quota.promptTokens ?? 0 }} / {{ quota.completionTokens ?? 0 }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" class="mb10">
      <template #header>
        <div class="card-head">
          <span>数据外发告知</span>
          <el-tag size="small" type="info">版本 {{ policy.version || '-' }}</el-tag>
        </div>
      </template>
      <p class="notice">
        使用 AI 评阅时，平台会把<b>题面与学生作答正文</b>发送到所选模型端点，用于生成评分建议；<b>不会发送参考答案</b>。
        建议分数只作参考，最终成绩必须由教师终审。平台侧调用会产生费用并计入你的本月额度；自带 KEY 的调用不计平台额度。
      </p>
      <el-table border size="small" :data="sceneRows">
        <el-table-column prop="label" label="场景" width="220" />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="row.agreed ? 'success' : 'warning'">{{ row.agreed ? '已同意' : '未同意' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button v-if="!row.agreed" link type="primary" @click="agree(row.scene)">阅读并同意</el-button>
            <span v-else class="muted">已记录（含 IP 与时间）</span>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="220">
          <template #default="{ row }">{{ row.hint }}</template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>我的 API-KEY（自带 KEY，不占平台额度）</span>
          <div>
            <el-button type="primary" icon="Plus" @click="openCreate">新增 KEY</el-button>
            <el-button icon="Refresh" @click="loadAll">刷新</el-button>
          </div>
        </div>
      </template>
      <el-alert :closable="false" type="info" class="mb10">
        KEY 加密入库，界面只显示末 4 位；端点由管理员目录决定，填不了自定义地址。重测每分钟最多 10 次。
      </el-alert>
      <el-table v-loading="loading" border :data="credentials">
        <el-table-column prop="modelName" label="模型" width="180" />
        <el-table-column prop="label" label="备注名" width="140">
          <template #default="{ row }">{{ row.label || '-' }}</template>
        </el-table-column>
        <el-table-column label="KEY" width="120">
          <template #default="{ row }">****{{ row.keyTail }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'valid' ? 'success' : 'danger'">
              {{ row.status === 'valid' ? '可用' : '失效' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastCheckAt" label="最近校验" width="170">
          <template #default="{ row }">{{ row.lastCheckAt || '未校验' }}</template>
        </el-table-column>
        <el-table-column label="失败原因" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.lastError || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :loading="row.__testing" @click="doTest(row)">重测</el-button>
            <el-button link type="danger" @click="doDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !credentials.length" description="还没有自带 KEY；使用平台额度评阅时无需填写" />
    </el-card>

    <el-dialog v-model="dialog.visible" title="新增 API-KEY" width="520px" append-to-body>
      <el-form ref="formRef" :model="dialog.form" :rules="rules" label-width="110px">
        <el-form-item label="模型" prop="modelId">
          <el-select v-model="dialog.form.modelId" style="width: 100%" placeholder="选择支持自带 KEY 的模型">
            <el-option v-for="m in byokModels" :key="m.id" :label="m.displayName" :value="m.id as number" />
          </el-select>
        </el-form-item>
        <el-form-item label="API-KEY" prop="apiKey">
          <el-input v-model="dialog.form.apiKey" type="password" show-password placeholder="粘贴服务商 KEY" />
        </el-form-item>
        <el-form-item label="备注名">
          <el-input v-model="dialog.form.label" maxlength="32" placeholder="如 个人账号" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjLlmCredential" lang="ts">
import {
  ScjLlmCredential,
  ScjLlmModel,
  agreeConsent,
  createCredential,
  deleteCredential,
  listCredentials,
  llmModels,
  llmPolicy,
  myLlmQuota,
  testCredential
} from '@/api/scj/llm';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const loading = ref(false);
const credentials = ref<ScjLlmCredential[]>([]);
const models = ref<ScjLlmModel[]>([]);
const quota = ref<any>({});
const policy = ref<{ version?: string; scenes?: Record<string, boolean> }>({});

const SCENE_LABELS: Record<string, { label: string; hint: string }> = {
  review: { label: 'AI 评阅（教师发起）', hint: '评审主观题时把作答正文发给模型' },
  generate: { label: 'AI 出题（教师发起）', hint: '根据题面生成候选题目' },
  chat: { label: 'AI 答疑（学生发起）', hint: 'M2 开放后生效' }
};

const sceneRows = computed(() =>
  Object.keys(SCENE_LABELS).map((scene) => ({
    scene,
    label: SCENE_LABELS[scene].label,
    hint: SCENE_LABELS[scene].hint,
    agreed: !!policy.value.scenes?.[scene]
  }))
);

const byokModels = computed(() => models.value.filter((m) => m.supportsByok === 'Y'));

const formRef = ref();
const dialog = reactive({
  visible: false,
  saving: false,
  form: { modelId: undefined as number | undefined, apiKey: '', label: '' }
});
const rules = {
  modelId: [{ required: true, message: '请选择模型', trigger: 'change' }],
  apiKey: [{ required: true, message: 'API-KEY 必填', trigger: 'blur' }]
};

async function loadAll() {
  loading.value = true;
  try {
    const [credRes, quotaRes, policyRes, modelRes] = await Promise.all([listCredentials(), myLlmQuota(), llmPolicy(), llmModels()]);
    credentials.value = credRes.data || [];
    quota.value = quotaRes.data || {};
    policy.value = policyRes.data || {};
    models.value = modelRes.data || [];
  } finally {
    loading.value = false;
  }
}

async function agree(scene: string) {
  await agreeConsent(scene);
  proxy?.$modal.msgSuccess('已记录同意（含版本、IP 与时间）');
  policy.value = (await llmPolicy()).data || {};
}

function openCreate() {
  dialog.form = { modelId: byokModels.value[0]?.id, apiKey: '', label: '' };
  dialog.visible = true;
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  dialog.saving = true;
  try {
    const res = await createCredential({
      modelId: dialog.form.modelId as number,
      apiKey: dialog.form.apiKey.trim(),
      label: dialog.form.label.trim() || undefined
    });
    proxy?.$modal.msgSuccess(`已保存，KEY 末 4 位 ****${res.data?.keyTail}`);
    dialog.visible = false;
    await loadAll();
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '保存失败');
  } finally {
    dialog.saving = false;
  }
}

async function doTest(row: ScjLlmCredential) {
  (row as any).__testing = true;
  try {
    const res = await testCredential(row.id as number);
    const status = res.data?.status;
    if (status === 'valid') proxy?.$modal.msgSuccess('KEY 校验通过');
    else proxy?.$modal.msgError(res.data?.lastError || 'KEY 校验失败');
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '重测失败');
  } finally {
    (row as any).__testing = false;
    await loadAll();
  }
}

async function doDelete(row: ScjLlmCredential) {
  await proxy?.$modal.confirm(`删除 KEY ****${row.keyTail}？删除后该模型的评阅将不能用自带 KEY。`);
  await deleteCredential(row.id as number);
  proxy?.$modal.msgSuccess('已删除');
  await loadAll();
}

onMounted(loadAll);
</script>

<style scoped>
.mb10 {
  margin-bottom: 10px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.stat-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.stat-value {
  font-size: 22px;
  font-weight: 600;
  margin-top: 4px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.notice {
  margin: 0 0 12px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
}
</style>
