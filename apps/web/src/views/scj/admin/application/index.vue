<template>
  <div class="p-2">
    <el-card shadow="never" class="mb10">
      <el-form :inline="true">
        <el-form-item label="状态">
          <el-select v-model="query.status" style="width: 150px" @change="reload">
            <el-option label="待审核" value="pending" />
            <el-option label="已通过" value="approved" />
            <el-option label="已驳回" value="rejected" />
            <el-option label="已过期" value="expired" />
            <el-option label="全部" value="" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input v-model="query.keyword" placeholder="登录名/姓名/工号" clearable style="width: 200px" @keyup.enter="reload" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="reload">查询</el-button>
          <el-button icon="Refresh" @click="load">刷新</el-button>
        </el-form-item>
        <el-form-item>
          <el-tag type="warning">待办 {{ pending }}</el-tag>
        </el-form-item>
      </el-form>
      <div class="mb8">
        <el-button type="success" plain :disabled="!selection.length" @click="batch('approve')">批量通过</el-button>
        <el-button type="danger" plain :disabled="!selection.length" @click="batch('reject')">批量驳回</el-button>
        <span class="tip">批量处理逐条提交：已处理过的条目会单独失败，不影响其余条目。</span>
      </div>
      <el-table v-loading="loading" border :data="rows" @selection-change="(rows: any[]) => (selection = rows)">
        <el-table-column type="selection" width="44" :selectable="(row: any) => row.status === 'pending'" />
        <el-table-column prop="applyNo" label="单号" width="150" />
        <el-table-column prop="userName" label="登录名" min-width="120" />
        <el-table-column prop="nickName" label="姓名" width="110" />
        <el-table-column prop="staffNo" label="工号" width="110" />
        <el-table-column label="联系方式" min-width="170">
          <template #default="{ row }">{{ row.phonenumber || row.email || '-' }}</template>
        </el-table-column>
        <el-table-column prop="titleInfo" label="职称/课程" min-width="140" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="tagType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="提交时间" width="160" />
        <el-table-column label="审核留痕" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reviewNote || (row.reviewTime ? row.reviewTime : '-') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'pending'">
              <el-button link type="success" @click="approve(row)">通过</el-button>
              <el-button link type="danger" @click="openReject(row)">驳回</el-button>
            </template>
            <span v-else class="tip">已处理</span>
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

    <el-dialog v-model="rejectDialog.visible" title="驳回申请" width="460px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="申请" v-if="rejectDialog.row">
          {{ rejectDialog.row.nickName }}（{{ rejectDialog.row.userName }}）
        </el-form-item>
        <el-form-item label="理由" required>
          <el-input v-model="rejectDialog.note" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="至少 4 个字，会展示给申请人" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialog.visible = false">取消</el-button>
        <el-button type="danger" :loading="rejectDialog.loading" @click="confirmReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjAdminApplication" lang="ts">
import { ElMessageBox } from 'element-plus';
import {
  approveApplication,
  batchApplications,
  listApplications,
  pendingCount,
  rejectApplication,
  ScjApplication
} from '@/api/scj/application';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const STATUS: Record<string, string> = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
  expired: '已过期',
  activated: '已激活'
};
const statusText = (status?: string) => STATUS[status || ''] || status || '-';
const tagType = (status?: string) => {
  if (status === 'pending') return 'warning';
  if (status === 'approved' || status === 'activated') return 'success';
  if (status === 'rejected') return 'danger';
  return 'info';
};

const loading = ref(false);
const rows = ref<ScjApplication[]>([]);
const total = ref(0);
const pending = ref(0);
const selection = ref<ScjApplication[]>([]);
const query = reactive({ status: 'pending', keyword: '', pageNum: 1, pageSize: 20 });
const rejectDialog = reactive({ visible: false, row: null as ScjApplication | null, note: '', loading: false });

async function load() {
  loading.value = true;
  try {
    const res: any = await listApplications({
      status: query.status || undefined,
      keyword: query.keyword || undefined,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    });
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

async function loadPending() {
  const res = await pendingCount();
  pending.value = Number(res.data || 0);
}

async function refreshAll() {
  await Promise.all([load(), loadPending()]);
}

async function approve(row: ScjApplication) {
  await proxy.$modal.confirm(`确认通过 ${row.nickName}（${row.userName}）的注册申请？通过后即建号并启用。`);
  await approveApplication(row.id);
  proxy.$modal.msgSuccess('已通过并建号');
  await refreshAll();
}

function openReject(row: ScjApplication) {
  rejectDialog.row = row;
  rejectDialog.note = '';
  rejectDialog.visible = true;
}

async function confirmReject() {
  const row = rejectDialog.row;
  if (!row) return;
  if ((rejectDialog.note || '').trim().length < 4) {
    proxy.$modal.msgWarning('驳回理由至少 4 个字');
    return;
  }
  rejectDialog.loading = true;
  try {
    await rejectApplication(row.id, rejectDialog.note.trim());
    rejectDialog.visible = false;
    proxy.$modal.msgSuccess('已驳回');
    await refreshAll();
  } finally {
    rejectDialog.loading = false;
  }
}

async function batch(action: 'approve' | 'reject') {
  const ids = selection.value.filter((row) => row.status === 'pending').map((row) => row.id);
  if (!ids.length) {
    proxy.$modal.msgWarning('请选择待审核的申请');
    return;
  }
  let note = '';
  if (action === 'reject') {
    const input = await ElMessageBox.prompt('请输入驳回理由（至少 4 个字），将写入每一条申请', '批量驳回', {
      inputPattern: /^.{4,}$/,
      inputErrorMessage: '驳回理由至少 4 个字'
    });
    note = input.value;
  } else {
    await proxy.$modal.confirm(`确认通过选中的 ${ids.length} 条申请？`);
  }
  const res = await batchApplications({ ids, action, note });
  const results = res.data || [];
  const failed = results.filter((item) => !item.ok);
  if (failed.length) {
    ElMessageBox.alert(
      `成功 ${results.length - failed.length} 条，失败 ${failed.length} 条：${failed.map((f) => `${f.id} ${f.message || ''}`).join('；')}`,
      '批量结果',
      { type: 'warning' }
    );
  } else {
    proxy.$modal.msgSuccess(`已处理 ${results.length} 条`);
  }
  await refreshAll();
}

onMounted(refreshAll);
</script>

<style scoped>
.tip {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
