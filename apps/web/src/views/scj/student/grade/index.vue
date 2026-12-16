<template>
  <div class="p-2">
    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5"><el-button icon="Refresh" @click="getList">刷新</el-button></el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="rows">
        <el-table-column label="活动" min-width="200">
          <template #default="scope">{{ titleOf(scope.row.activityId) }}</template>
        </el-table-column>
        <el-table-column label="成绩" prop="score" width="120" />
        <el-table-column label="题目明细" min-width="360">
          <template #default="scope">
            <el-tag v-for="d in detailRows(scope.row)" :key="d.problemId" class="mr5" type="info">
              题目{{ d.problemId }}：{{ d.score }}/{{ d.maxScore }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布时间" prop="updateTime" width="180" />
      </el-table>
      <el-empty v-if="!rows.length" description="暂无已发布成绩" />
    </el-card>
  </div>
</template>

<script setup name="ScjMyGrade" lang="ts">
import { myActivities } from '@/api/scj/activity';
import { myGrades } from '@/api/scj/grade';
import { ScjActivity, ScjGrade } from '@/api/scj/types';

const loading = ref(false);
const rows = ref<ScjGrade[]>([]);
const titles = ref<Record<number, string>>({});

const titleOf = (id?: number) => (id ? titles.value[id] || '活动 ' + id : '-');
const detailRows = (row: ScjGrade): any[] => {
  try {
    return JSON.parse(row.detailJson || '[]');
  } catch {
    return [];
  }
};

async function getList() {
  loading.value = true;
  try {
    const [g, a] = await Promise.all([myGrades(), myActivities()]);
    rows.value = g.data;
    const map: Record<number, string> = {};
    a.data.forEach((item: ScjActivity) => (map[item.id as number] = item.title));
    titles.value = map;
  } finally {
    loading.value = false;
  }
}

onMounted(getList);
</script>
