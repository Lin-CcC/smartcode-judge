<template>
  <el-dialog v-model="visible" title="提交详情" width="900px" append-to-body>
    <div v-loading="loading">
      <template v-if="detail">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="题目">{{ detail.problemTitle }}（#{{ detail.problemId }}）</el-descriptions-item>
          <el-descriptions-item label="考生">{{ detail.nickName || detail.userId }}</el-descriptions-item>
          <el-descriptions-item label="语言">{{ langText(detail.language) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="verdictType(detail.verdict)">{{ detail.verdict || detail.status }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="分数">{{ fmt(detail.score) }} / {{ fmt(detail.maxScore) }}</el-descriptions-item>
          <el-descriptions-item label="提交时间">{{ detail.createTime }}</el-descriptions-item>
          <el-descriptions-item label="用时">{{ detail.timeMs ?? '-' }} ms / 上限 {{ detail.timeLimitMs ?? '-' }} ms</el-descriptions-item>
          <el-descriptions-item label="内存">{{ kbToMb(detail.memoryKb) }} MB / 上限 {{ detail.memoryLimitMb ?? '-' }} MB</el-descriptions-item>
          <el-descriptions-item label="评测时间">{{ detail.judgeAt || '-' }}</el-descriptions-item>
        </el-descriptions>

        <div class="mt10">
          <b>测试点（{{ detail.cases?.length || 0 }}）</b>
          <el-table border size="small" :data="detail.cases || []" max-height="260" class="mt5">
            <el-table-column label="#" width="60">
              <template #default="scope">{{ scope.row.sortNo ?? scope.row.caseId }}</template>
            </el-table-column>
            <el-table-column label="结果" width="90">
              <template #default="scope">
                <el-tag size="small" :type="verdictType(scope.row.verdict)">{{ scope.row.verdict }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="用时" width="100">
              <template #default="scope">{{ scope.row.timeMs ?? '-' }} ms</template>
            </el-table-column>
            <el-table-column label="内存" width="110">
              <template #default="scope">{{ kbToMb(scope.row.memoryKb) }} MB</template>
            </el-table-column>
            <el-table-column label="得分" width="110">
              <template #default="scope">{{ fmt(scope.row.earnedScore) }} / {{ fmt(scope.row.caseScore) }}</template>
            </el-table-column>
            <el-table-column label="输出摘录" min-width="200" show-overflow-tooltip>
              <template #default="scope">{{ oneLine(scope.row.outputExcerpt) }}</template>
            </el-table-column>
          </el-table>
        </div>

        <div v-if="detail.compileOutput" class="mt10">
          <b>编译输出</b>
          <pre class="code-box">{{ detail.compileOutput }}</pre>
        </div>
        <div class="mt10">
          <b>源码</b>
          <pre class="code-box">{{ detail.sourceCode }}</pre>
        </div>
      </template>
      <el-empty v-else-if="!loading" description="无数据" />
    </div>
    <template #footer>
      <el-button @click="visible = false">关 闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup name="ScjSubmissionDetail" lang="ts">
import { getSubmissionDetail } from '@/api/scj/submission';
import { ScjSubmissionDetail } from '@/api/scj/types';

const visible = ref(false);
const loading = ref(false);
const detail = ref<ScjSubmissionDetail | null>(null);

const langText = (l?: string) => ({ c: 'C', cpp: 'C++', python: 'Python', java: 'Java' } as Record<string, string>)[l || ''] || l || '-';
const fmt = (v?: number | string) => (v === undefined || v === null ? '-' : Number(v).toFixed(2));
const kbToMb = (kb?: number) => (kb === undefined || kb === null ? '-' : (kb / 1024).toFixed(1));
const oneLine = (t?: string) => (t || '').replace(/\s+/g, ' ').slice(0, 120);
const verdictType = (v?: string) => {
  if (v === 'AC') return 'success';
  if (!v) return 'info';
  if (v === 'PE' || v === 'CE') return 'info';
  if (v === 'TLE' || v === 'MLE' || v === 'OLE') return 'warning';
  return 'danger';
};

async function open(id: number | string) {
  visible.value = true;
  loading.value = true;
  detail.value = null;
  try {
    const res = await getSubmissionDetail(id);
    detail.value = res.data;
  } finally {
    loading.value = false;
  }
}

defineExpose({ open });
</script>

<style scoped>
.code-box {
  background: var(--el-fill-color-light);
  padding: 8px;
  border-radius: 4px;
  max-height: 260px;
  overflow: auto;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 12px;
  white-space: pre-wrap;
}
</style>
