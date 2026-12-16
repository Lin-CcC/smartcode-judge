<template>
  <div class="p-2">
    <el-card shadow="never">
      <el-form :inline="true">
        <el-form-item label="状态">
          <el-select v-model="query.status" style="width: 150px" @change="reload">
            <el-option label="可用" value="active" />
            <el-option label="已用满" value="exhausted" />
            <el-option label="已过期" value="expired" />
            <el-option label="已吊销" value="revoked" />
            <el-option label="全部" value="" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="reload">查询</el-button>
          <el-button type="success" icon="Plus" @click="openCreate">生成邀请码</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" border :data="rows">
        <el-table-column prop="code" label="邀请码" width="170">
          <template #default="{ row }">
            <span class="code">{{ row.code }}</span>
            <el-button link type="primary" @click="copy(row.code)">复制</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="roleKey" label="授予角色" width="130" />
        <el-table-column label="使用情况" width="130">
          <template #default="{ row }">{{ row.usedCount }} / {{ row.maxUses > 0 ? row.maxUses : '不限' }}</template>
        </el-table-column>
        <el-table-column prop="validUntil" label="有效期至" width="170">
          <template #default="{ row }">{{ row.validUntil || '长期' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="tagType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="160" />
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'active'" link type="danger" @click="revoke(row)">吊销</el-button>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        class="mt10"
        layout="total, prev, pager, next"
        :total="total"
        @current-change="load"
      />
    </el-card>

    <el-dialog v-model="createDialog.visible" title="生成邀请码" width="480px" append-to-body>
      <el-form :model="createDialog.form" label-width="100px">
        <el-form-item label="邀请码">
          <el-input v-model="createDialog.form.code" maxlength="32" placeholder="留空自动生成" />
        </el-form-item>
        <el-form-item label="授予角色">
          <el-select v-model="createDialog.form.roleKey" style="width: 100%">
            <el-option label="SCJ教师" value="scj_teacher" />
            <el-option label="SCJ学生" value="scj_student" />
          </el-select>
        </el-form-item>
        <el-form-item label="最大次数">
          <el-input-number v-model="createDialog.form.maxUses" :min="0" :max="9999" />
          <span class="muted ml8">0 表示不限</span>
        </el-form-item>
        <el-form-item label="有效期至">
          <el-date-picker v-model="createDialog.form.validUntil" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="留空长期有效" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="createDialog.form.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="createDialog.loading" @click="confirmCreate">生成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjAdminInvite" lang="ts">
import { createInviteCode, InviteCodeForm, listInviteCodes, revokeInviteCode, ScjInviteCode } from '@/api/scj/invite';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const STATUS: Record<string, string> = { active: '可用', exhausted: '已用满', expired: '已过期', revoked: '已吊销' };
const statusText = (status?: string) => STATUS[status || ''] || status || '-';
const tagType = (status?: string) => (status === 'active' ? 'success' : status === 'revoked' ? 'danger' : 'info');

const loading = ref(false);
const rows = ref<ScjInviteCode[]>([]);
const total = ref(0);
const query = reactive({ status: 'active', pageNum: 1, pageSize: 20 });
const createDialog = reactive({
  visible: false,
  loading: false,
  form: { code: '', roleKey: 'scj_teacher', maxUses: 1, validUntil: '', remark: '' } as InviteCodeForm
});

async function load() {
  loading.value = true;
  try {
    const res: any = await listInviteCodes({ status: query.status || undefined, pageNum: query.pageNum, pageSize: query.pageSize });
    rows.value = res.rows || [];
    total.value = res.total || 0;
  } finally {
    loading.value = false;
  }
}

function reload() {
  query.pageNum = 1;
  load();
}

function openCreate() {
  createDialog.form = { code: '', roleKey: 'scj_teacher', maxUses: 1, validUntil: '', remark: '' };
  createDialog.visible = true;
}

async function confirmCreate() {
  createDialog.loading = true;
  try {
    const res = await createInviteCode(createDialog.form);
    createDialog.visible = false;
    proxy.$modal.msgSuccess(`已生成：${res.data.code}`);
    await reload();
  } finally {
    createDialog.loading = false;
  }
}

async function revoke(row: ScjInviteCode) {
  await proxy.$modal.confirm(`确认吊销邀请码 ${row.code}？吊销后不能再被使用。`);
  await revokeInviteCode(row.id);
  proxy.$modal.msgSuccess('已吊销');
  await load();
}

async function copy(code: string) {
  try {
    await navigator.clipboard.writeText(code);
    proxy.$modal.msgSuccess('已复制');
  } catch {
    proxy.$modal.msgWarning('浏览器拒绝了剪贴板访问，请手动复制');
  }
}

onMounted(load);
</script>

<style scoped>
.code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  margin-right: 6px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.ml8 {
  margin-left: 8px;
}
</style>
