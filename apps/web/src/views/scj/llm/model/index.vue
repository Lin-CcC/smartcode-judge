<template>
  <div class="p-2">
    <el-tabs v-model="tab" @tab-change="onTab">
      <el-tab-pane label="模型目录" name="models">
        <el-card shadow="never">
          <el-alert :closable="false" type="info" class="mb10">
            模型代码与端点只有管理端可见；平台 KEY 只写不读，列表只显示「已设置/未设置」。启用前必须先通过连通测试。
          </el-alert>
          <div class="mb10">
            <el-button type="primary" icon="Plus" @click="openCreate">新增模型</el-button>
            <el-button icon="Refresh" @click="loadModels">刷新</el-button>
          </div>
          <el-table v-loading="modelLoading" border :data="models">
            <el-table-column prop="code" label="代码" width="150" />
            <el-table-column prop="displayName" label="显示名" width="160" />
            <el-table-column label="端点 / 模型名" min-width="240">
              <template #default="{ row }">
                <div>{{ row.baseUrl }}</div>
                <div class="muted">{{ row.modelName }} ｜ {{ zoneText(row.networkZone) }}</div>
              </template>
            </el-table-column>
            <el-table-column label="连通测试" width="150">
              <template #default="{ row }">
                <el-tag size="small" :type="probeTag(row.probeStatus)">{{ probeText(row.probeStatus) }}</el-tag>
                <div v-if="row.probeLatencyMs" class="muted">{{ row.probeLatencyMs }} ms</div>
                <el-tooltip v-if="row.probeError" :content="row.probeError" placement="top">
                  <div class="muted ellipsis">{{ row.probeError }}</div>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="启用" width="80">
              <template #default="{ row }">
                <el-tag size="small" :type="row.enabled === 'Y' ? 'success' : 'info'">{{ row.enabled === 'Y' ? '启用' : '停用' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="单价（分/千 token）" width="160">
              <template #default="{ row }">入 {{ row.priceIn ?? 0 }} ／ 出 {{ row.priceOut ?? 0 }}</template>
            </el-table-column>
            <el-table-column label="平台 KEY" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.hasPlatformKey ? 'success' : 'warning'">{{ row.hasPlatformKey ? '已设置' : '未设置' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="自带 KEY" width="90">
              <template #default="{ row }">{{ row.supportsByok === 'Y' ? '允许' : '禁止' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="260" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                <el-button link type="primary" :loading="row.__probing" @click="doProbe(row)">测试</el-button>
                <el-button v-if="row.enabled !== 'Y'" link type="success" @click="doEnable(row)">启用</el-button>
                <el-button v-else link type="warning" @click="doDisable(row)">停用</el-button>
                <el-button link type="primary" @click="openKey(row)">KEY</el-button>
                <el-button link type="danger" @click="doDelete(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="额度覆盖" name="quota">
        <el-card shadow="never">
          <el-alert :closable="false" type="info" class="mb10"> 额度单位是分。本月行优先于 <b>*</b> 行；都未配置时用全局额度。0 表示不限。 </el-alert>
          <el-form :inline="true" :model="quotaQuery">
            <el-form-item label="用户 ID">
              <el-input v-model="quotaQuery.userId" placeholder="留空看全部" style="width: 180px" clearable />
            </el-form-item>
            <el-form-item label="月份">
              <el-input v-model="quotaQuery.period" placeholder="yyyy-MM 或 *" style="width: 140px" clearable />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" icon="Search" @click="loadQuotas">查询</el-button>
              <el-button type="success" icon="Plus" @click="openQuota">新增/覆盖</el-button>
            </el-form-item>
          </el-form>
          <el-table v-loading="quotaLoading" border :data="quotas">
            <el-table-column prop="id" label="ID" width="90" />
            <el-table-column prop="scopeId" label="用户 ID" width="200" />
            <el-table-column prop="period" label="月份" width="110" />
            <el-table-column label="额度（分）" width="140">
              <template #default="{ row }">{{ row.limitFen > 0 ? row.limitFen : '不限' }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
            <el-table-column prop="createTime" label="创建时间" width="170" />
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button link type="danger" @click="doDeleteQuota(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="全局用量" name="usage">
        <el-card shadow="never">
          <div class="mb10">
            <el-button icon="Refresh" @click="loadUsage">刷新本月汇总</el-button>
          </div>
          <el-table v-loading="usageLoading" border :data="usage">
            <el-table-column prop="modelCode" label="模型" width="150" />
            <el-table-column prop="scene" label="场景" width="110" />
            <el-table-column prop="source" label="来源" width="110" />
            <el-table-column prop="calls" label="调用次数" width="110" />
            <el-table-column prop="promptTokens" label="输入 token" width="130" />
            <el-table-column prop="completionTokens" label="输出 token" width="130" />
            <el-table-column label="费用（分）" width="120">
              <template #default="{ row }">{{ row.costFen }}</template>
            </el-table-column>
            <el-table-column label="估算行" width="100">
              <template #default="{ row }">{{ row.estimatedCalls }}</template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!usageLoading && !usage.length" description="本月暂无调用" />
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="form.visible" :title="form.id ? '编辑模型' : '新增模型'" width="620px" append-to-body>
      <el-form ref="formRef" :model="form.model" :rules="rules" label-width="130px">
        <el-form-item label="模型代码" prop="code">
          <el-input v-model="form.model.code" maxlength="64" :disabled="!!form.id" placeholder="如 deepseek-chat" />
        </el-form-item>
        <el-form-item label="显示名" prop="displayName">
          <el-input v-model="form.model.displayName" maxlength="64" />
        </el-form-item>
        <el-form-item label="Base URL" prop="baseUrl">
          <el-input v-model="form.model.baseUrl" placeholder="https://api.example.com/v1" />
        </el-form-item>
        <el-form-item label="网络区域">
          <el-select v-model="form.model.networkZone" style="width: 100%">
            <el-option label="互联网（仅 https）" value="internet" />
            <el-option label="校内（http 需在允许清单）" value="campus" />
          </el-select>
        </el-form-item>
        <el-form-item label="请求体模型名" prop="modelName">
          <el-input v-model="form.model.modelName" maxlength="64" />
        </el-form-item>
        <el-form-item label="默认场景">
          <el-input v-model="form.model.defaultForScenes" placeholder="如 review,generate（逗号分隔）" />
        </el-form-item>
        <el-form-item label="输入单价（分/千）">
          <el-input-number v-model="form.model.priceIn" :min="0" :max="1000000" />
        </el-form-item>
        <el-form-item label="输出单价（分/千）">
          <el-input-number v-model="form.model.priceOut" :min="0" :max="1000000" />
        </el-form-item>
        <el-form-item label="最大输出 token">
          <el-input-number v-model="form.model.maxOutputTokens" :min="1" :max="8192" />
        </el-form-item>
        <el-form-item label="允许自带 KEY">
          <el-switch v-model="form.model.supportsByok" active-value="Y" inactive-value="N" />
        </el-form-item>
        <el-form-item label="允许学生使用">
          <el-switch v-model="form.model.allowStudent" active-value="Y" inactive-value="N" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.model.remark" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="form.visible = false">取消</el-button>
        <el-button type="primary" :loading="form.saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="keyDialog.visible" title="设置平台 KEY" width="480px" append-to-body>
      <el-alert :closable="false" type="warning" class="mb10"> KEY 只写不读：保存后列表只显示「已设置」，任何接口都不会回显内容。 </el-alert>
      <el-form label-width="100px">
        <el-form-item label="模型">
          <span>{{ keyDialog.model?.displayName }}（{{ keyDialog.model?.code }}）</span>
        </el-form-item>
        <el-form-item label="API-KEY">
          <el-input v-model="keyDialog.apiKey" type="password" show-password placeholder="粘贴平台 KEY" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="keyDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="keyDialog.saving" @click="submitKey">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="quotaDialog.visible" title="设置额度覆盖" width="480px" append-to-body>
      <el-form :model="quotaDialog" label-width="110px">
        <el-form-item label="用户 ID">
          <el-input v-model="quotaDialog.userId" placeholder="必填，用户 ID" />
        </el-form-item>
        <el-form-item label="月份">
          <el-input v-model="quotaDialog.period" placeholder="yyyy-MM，留空为 *（长期）" />
        </el-form-item>
        <el-form-item label="额度（分）">
          <el-input-number v-model="quotaDialog.limitFen" :min="0" :max="100000000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="quotaDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="quotaDialog.saving" @click="submitQuota">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjLlmModelAdmin" lang="ts">
import {
  ScjLlmModel,
  ScjLlmQuota,
  createLlmModel,
  deleteLlmModel,
  deleteQuota,
  disableLlmModel,
  enableLlmModel,
  listQuotas,
  llmAdminModels,
  probeLlmModel,
  saveQuota,
  setPlatformKey,
  updateLlmModel,
  usageSummary
} from '@/api/scj/llm';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const tab = ref('models');
const models = ref<ScjLlmModel[]>([]);
const quotas = ref<ScjLlmQuota[]>([]);
const usage = ref<any[]>([]);
const modelLoading = ref(false);
const quotaLoading = ref(false);
const usageLoading = ref(false);
const quotaQuery = reactive({ userId: '', period: '' });

const formRef = ref();
const form = reactive({
  visible: false,
  saving: false,
  id: undefined as number | undefined,
  model: blankModel()
});
const keyDialog = reactive({ visible: false, saving: false, model: null as ScjLlmModel | null, apiKey: '' });
const quotaDialog = reactive({ visible: false, saving: false, userId: '', period: '', limitFen: 0 });

const rules = {
  code: [{ required: true, message: '模型代码必填', trigger: 'blur' }],
  displayName: [{ required: true, message: '显示名必填', trigger: 'blur' }],
  baseUrl: [{ required: true, message: 'Base URL 必填', trigger: 'blur' }],
  modelName: [{ required: true, message: '请求体模型名必填', trigger: 'blur' }]
};

function blankModel(): ScjLlmModel {
  return {
    code: '',
    displayName: '',
    baseUrl: '',
    networkZone: 'internet',
    modelName: '',
    priceIn: 0,
    priceOut: 0,
    maxOutputTokens: 1024,
    supportsByok: 'N',
    allowStudent: 'N',
    remark: ''
  };
}

const probeText = (s?: string) => ({ passed: '已通过', failed: '未通过', unprobed: '未测试' })[s || 'unprobed'] || s || '未测试';
const probeTag = (s?: string) => (({ passed: 'success', failed: 'danger', unprobed: 'info' })[s || 'unprobed'] as any) || 'info';
const zoneText = (z?: string) => (z === 'campus' ? '校内' : '互联网');

async function loadModels() {
  modelLoading.value = true;
  try {
    models.value = (await llmAdminModels()).data || [];
  } finally {
    modelLoading.value = false;
  }
}

async function onTab() {
  if (tab.value === 'models') await loadModels();
  if (tab.value === 'quota') await loadQuotas();
  if (tab.value === 'usage') await loadUsage();
}

function openCreate() {
  form.id = undefined;
  form.model = blankModel();
  form.visible = true;
}

function openEdit(row: ScjLlmModel) {
  form.id = row.id;
  form.model = { ...blankModel(), ...row, enabled: undefined } as ScjLlmModel;
  form.visible = true;
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  form.saving = true;
  try {
    if (form.id) {
      await updateLlmModel(form.id, form.model);
      proxy?.$modal.msgSuccess('已保存');
    } else {
      await createLlmModel(form.model);
      proxy?.$modal.msgSuccess('已创建，请先做连通测试再启用');
    }
    form.visible = false;
    await loadModels();
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '保存失败');
  } finally {
    form.saving = false;
  }
}

async function doProbe(row: ScjLlmModel) {
  (row as any).__probing = true;
  try {
    const res = await probeLlmModel(row.id as number);
    const data = res.data || ({} as any);
    if (data.status === 'passed')
      proxy?.$modal.msgSuccess(`端点可达（${data.latencyMs ?? '-'} ms）${data.authRequired ? '；KEY 未校验通过，但端点可达' : ''}`);
    else proxy?.$modal.msgError(data.message || '连通测试未通过');
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '连通测试失败');
  } finally {
    (row as any).__probing = false;
    await loadModels();
  }
}

async function doEnable(row: ScjLlmModel) {
  try {
    await enableLlmModel(row.id as number);
    proxy?.$modal.msgSuccess('已启用');
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '启用失败');
  }
  await loadModels();
}

async function doDisable(row: ScjLlmModel) {
  await disableLlmModel(row.id as number);
  proxy?.$modal.msgSuccess('已停用');
  await loadModels();
}

async function doDelete(row: ScjLlmModel) {
  await proxy?.$modal.confirm(`确定删除模型「${row.displayName}」？已被引用的模型会被拒绝删除。`);
  try {
    await deleteLlmModel(row.id as number);
    proxy?.$modal.msgSuccess('已删除');
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '删除失败');
  }
  await loadModels();
}

function openKey(row: ScjLlmModel) {
  keyDialog.model = row;
  keyDialog.apiKey = '';
  keyDialog.visible = true;
}

async function submitKey() {
  if (!keyDialog.apiKey.trim()) {
    proxy?.$modal.msgWarning('请粘贴 API-KEY');
    return;
  }
  keyDialog.saving = true;
  try {
    await setPlatformKey(keyDialog.model?.id as number, keyDialog.apiKey.trim());
    proxy?.$modal.msgSuccess('已保存，列表只显示「已设置」');
    keyDialog.visible = false;
    await loadModels();
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '保存失败');
  } finally {
    keyDialog.saving = false;
  }
}

async function loadQuotas() {
  quotaLoading.value = true;
  try {
    quotas.value = (await listQuotas({ userId: quotaQuery.userId || undefined, period: quotaQuery.period || undefined })).data || [];
  } finally {
    quotaLoading.value = false;
  }
}

function openQuota() {
  quotaDialog.userId = quotaQuery.userId;
  quotaDialog.period = quotaQuery.period;
  quotaDialog.limitFen = 0;
  quotaDialog.visible = true;
}

async function submitQuota() {
  if (!quotaDialog.userId) {
    proxy?.$modal.msgWarning('请填写用户 ID');
    return;
  }
  quotaDialog.saving = true;
  try {
    await saveQuota({ userId: quotaDialog.userId, period: quotaDialog.period || '*', limitFen: quotaDialog.limitFen });
    proxy?.$modal.msgSuccess('已保存');
    quotaDialog.visible = false;
    await loadQuotas();
  } catch (e: any) {
    proxy?.$modal.msgError(e?.message || '保存失败');
  } finally {
    quotaDialog.saving = false;
  }
}

async function doDeleteQuota(row: ScjLlmQuota) {
  await proxy?.$modal.confirm(`删除用户 ${row.scopeId} 的 ${row.period} 额度覆盖？`);
  await deleteQuota(row.id as number);
  proxy?.$modal.msgSuccess('已删除');
  await loadQuotas();
}

async function loadUsage() {
  usageLoading.value = true;
  try {
    usage.value = (await usageSummary()).data || [];
  } finally {
    usageLoading.value = false;
  }
}

onMounted(loadModels);
</script>

<style scoped>
.mb10 {
  margin-bottom: 10px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
