<template>
  <div class="p-2">
    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5">
            <el-button type="primary" plain icon="Plus" @click="joinDialog.visible = true">加入班级</el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button icon="Refresh" @click="getList">刷新</el-button>
          </el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="courseList">
        <el-table-column label="编号" prop="code" width="200" />
        <el-table-column label="课程名称" prop="name" min-width="180" />
        <el-table-column label="学期" prop="term" width="120" />
        <el-table-column label="说明" prop="description" min-width="240" show-overflow-tooltip />
      </el-table>
      <el-empty v-if="!courseList.length" description="尚未加入任何班级，请输入教师提供的加入码" />
    </el-card>

    <el-dialog v-model="joinDialog.visible" title="加入班级" width="420px" append-to-body>
      <el-input v-model="joinCode" placeholder="请输入班级加入码" />
      <template #footer>
        <el-button type="primary" @click="submitJoin">确 定</el-button>
        <el-button @click="joinDialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjMyCourse" lang="ts">
import { joinClass, myCourses } from '@/api/scj/course';
import { ScjCourse } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const loading = ref(false);
const courseList = ref<ScjCourse[]>([]);
const joinDialog = reactive({ visible: false });
const joinCode = ref('');

async function getList() {
  loading.value = true;
  try {
    const res = await myCourses();
    courseList.value = res.data;
  } finally {
    loading.value = false;
  }
}

async function submitJoin() {
  if (!joinCode.value.trim()) {
    proxy?.$modal.msgError('请输入加入码');
    return;
  }
  await joinClass(joinCode.value.trim());
  proxy?.$modal.msgSuccess('加入成功');
  joinDialog.visible = false;
  joinCode.value = '';
  getList();
}

onMounted(getList);
</script>
