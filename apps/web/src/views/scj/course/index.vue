<template>
  <div class="p-2">
    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <el-col :span="1.5">
            <el-button v-hasPermi="['scj:course:edit']" type="primary" plain icon="Plus" @click="handleAdd">新增课程</el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button icon="Refresh" @click="getList">刷新</el-button>
          </el-col>
        </el-row>
      </template>
      <el-table v-loading="loading" border :data="courseList">
        <el-table-column label="编号" prop="code" width="180" />
        <el-table-column label="课程名称" prop="name" min-width="160" />
        <el-table-column label="学期" prop="term" width="120" />
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.status === 'active' ? 'success' : 'info'">{{ scope.row.status === 'active' ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="说明" prop="description" min-width="200" show-overflow-tooltip />
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="scope">
            <el-button link type="primary" icon="User" @click="openClasses(scope.row)">班级</el-button>
            <el-button v-hasPermi="['scj:course:edit']" link type="primary" icon="Edit" @click="handleUpdate(scope.row)">修改</el-button>
            <el-button v-hasPermi="['scj:course:edit']" link type="danger" icon="Delete" @click="handleDelete(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.title" width="560px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="课程编号" prop="code">
          <el-input v-model="form.code" placeholder="如 CS101-2026" />
        </el-form-item>
        <el-form-item label="课程名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入课程名称" />
        </el-form-item>
        <el-form-item label="学期" prop="term">
          <el-input v-model="form.term" placeholder="如 2026秋" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio value="active">启用</el-radio>
            <el-radio value="disabled">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="语言要求">
          <el-select v-model="courseLanguages" multiple clearable style="width: 100%" placeholder="不选即不限">
            <el-option v-for="l in LANG_OPTIONS" :key="l.value" :label="l.label" :value="l.value" />
          </el-select>
          <div class="form-tip">留空即不限。题目集未单独指定语言时跟随这里；已发布的题目集在发布时固定了要求，不受本次修改影响。</div>
        </el-form-item>
        <el-form-item label="课程说明" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="submitForm">确 定</el-button>
        <el-button @click="dialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="classDrawer.visible" :title="'班级管理 - ' + classDrawer.courseName" size="60%">
      <el-row :gutter="10" class="mb8">
        <el-col :span="1.5">
          <el-button v-hasPermi="['scj:course:edit']" type="primary" plain icon="Plus" @click="classDialog.visible = true">新建班级</el-button>
        </el-col>
      </el-row>
      <el-table :data="classList" border>
        <el-table-column label="班级名称" prop="name" min-width="140" />
        <el-table-column label="加入码" prop="joinCode" width="200" />
        <el-table-column label="操作" width="160">
          <template #default="scope">
            <el-button link type="primary" @click="openMembers(scope.row)">成员</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-divider content-position="left">成员列表<span v-if="memberClass">（{{ memberClass.name }}）</span></el-divider>
      <el-row :gutter="10" class="mb8">
        <el-col :span="1.5">
          <el-button v-hasPermi="['scj:course:edit']" type="primary" plain icon="Plus" @click="memberDialog.visible = true">添加成员</el-button>
        </el-col>
        <el-col :span="1.5">
          <el-button v-hasPermi="['scj:user:student']" type="primary" plain icon="Upload" :disabled="!memberClass" @click="openImport">批量建学生</el-button>
        </el-col>
      </el-row>
      <el-table :data="memberList" border>
        <el-table-column label="用户ID" prop="userId" width="220" />
        <el-table-column label="角色" prop="memberRole" width="120" />
        <el-table-column label="状态" prop="status" width="100" />
      </el-table>
    </el-drawer>

    <el-dialog v-model="classDialog.visible" title="新建班级" width="480px" append-to-body>
      <el-form :model="classForm" label-width="90px">
        <el-form-item label="班级名称">
          <el-input v-model="classForm.name" />
        </el-form-item>
        <el-form-item label="加入码">
          <el-input v-model="classForm.joinCode" placeholder="留空自动生成" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="submitClass">确 定</el-button>
        <el-button @click="classDialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="memberDialog.visible" title="添加成员（用户ID，逗号分隔）" width="480px" append-to-body>
      <el-input v-model="memberIdsText" placeholder="例如 2115255328594157569" />
      <template #footer>
        <el-button type="primary" @click="submitMembers">确 定</el-button>
        <el-button @click="memberDialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importDialog.visible" :title="'批量建学生 - ' + (memberClass?.name || '')" width="620px" append-to-body>
      <el-alert
        class="mb8"
        type="info"
        :closable="false"
        title="每行一名学生：学号,姓名[,密码]。密码留空用系统初始密码；账号创建后自动加入本班。"
      />
      <el-input v-model="importDialog.text" type="textarea" :rows="8" placeholder="20230001,张三&#10;20230002,李四,Init@123" />
      <el-table v-if="importDialog.results.length" :data="importDialog.results" size="small" border class="mt10" max-height="220">
        <el-table-column prop="userName" label="学号" width="140" />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.ok ? 'success' : 'danger'">{{ row.ok ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="message" label="说明" min-width="200" show-overflow-tooltip />
      </el-table>
      <template #footer>
        <el-button type="primary" :loading="importDialog.loading" @click="submitImport">开始导入</el-button>
        <el-button @click="importDialog.visible = false">关 闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ScjCourse" lang="ts">
import { addClass, addCourse, addMembers, delCourse, listClasses, listMembers, myCourses, updateCourse } from '@/api/scj/course';
import { importStudents, ImportRowResult } from '@/api/scj/student';
import { ScjClazz, ScjClassMember, ScjCourse } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const loading = ref(false);
const courseList = ref<ScjCourse[]>([]);
const dialog = reactive({ visible: false, title: '' });
const formRef = ref<ElFormInstance>();
const form = reactive<ScjCourse>({ code: '', name: '', term: '', description: '', status: 'active', languages: '' });

const LANG_OPTIONS = [
  { value: 'c', label: 'C' },
  { value: 'cpp', label: 'C++' },
  { value: 'java', label: 'Java' },
  { value: 'python', label: 'Python' }
];

// 界面用数组、后端收逗号串：转换只在这一处，避免两个页面各写一遍 split/join
const courseLanguages = computed<string[]>({
  get: () =>
    (form.languages || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean),
  set: (v) => {
    form.languages = v.join(',');
  }
});
const rules = {
  code: [{ required: true, message: '课程编号不能为空', trigger: 'blur' }],
  name: [{ required: true, message: '课程名称不能为空', trigger: 'blur' }]
};

const classDrawer = reactive({ visible: false, courseId: 0 as number | string, courseName: '' });
const classList = ref<ScjClazz[]>([]);
const memberClass = ref<ScjClazz>();
const memberList = ref<ScjClassMember[]>([]);
const classDialog = reactive({ visible: false });
const classForm = reactive<ScjClazz>({ courseId: undefined, name: '', joinCode: '' });
const memberDialog = reactive({ visible: false });
const memberIdsText = ref('');

async function getList() {
  loading.value = true;
  try {
    const res = await myCourses();
    courseList.value = res.data;
  } finally {
    loading.value = false;
  }
}

function resetForm() {
  Object.assign(form, { id: undefined, code: '', name: '', term: '', description: '', status: 'active', languages: '' });
  formRef.value?.clearValidate();
}

function handleAdd() {
  resetForm();
  dialog.title = '新增课程';
  dialog.visible = true;
}

function handleUpdate(row: ScjCourse) {
  resetForm();
  Object.assign(form, row);
  dialog.title = '修改课程';
  dialog.visible = true;
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  if (form.id) {
    await updateCourse(form);
    proxy?.$modal.msgSuccess('修改成功');
  } else {
    await addCourse(form);
    proxy?.$modal.msgSuccess('新增成功');
  }
  dialog.visible = false;
  getList();
}

async function handleDelete(row: ScjCourse) {
  await proxy?.$modal.confirm('确认删除课程「' + row.name + '」吗？');
  await delCourse(row.id as number);
  proxy?.$modal.msgSuccess('删除成功');
  getList();
}

async function openClasses(row: ScjCourse) {
  classDrawer.visible = true;
  classDrawer.courseId = row.id as number;
  classDrawer.courseName = row.name;
  memberList.value = [];
  memberClass.value = undefined;
  const res = await listClasses(row.id as number);
  classList.value = res.data;
}

async function submitClass() {
  if (!classForm.name?.trim()) {
    proxy?.$modal.msgError('班级名称不能为空');
    return;
  }
  await addClass({ ...classForm, courseId: classDrawer.courseId });
  proxy?.$modal.msgSuccess('已创建');
  classDialog.visible = false;
  classForm.name = '';
  classForm.joinCode = '';
  const res = await listClasses(classDrawer.courseId);
  classList.value = res.data;
}

async function openMembers(row: ScjClazz) {
  memberClass.value = row;
  const res = await listMembers(row.id as number);
  memberList.value = res.data;
}

async function submitMembers() {
  if (!memberClass.value) return;
  const ids = memberIdsText.value
    .split(/[,，\s]+/)
    .map((x) => x.trim())
    .filter((x) => !!x);
  if (!ids.length) {
    proxy?.$modal.msgError('请填写用户 ID');
    return;
  }
  const invalid = ids.filter((x) => !/^\d{1,20}$/.test(x));
  if (invalid.length) {
    proxy?.$modal.msgError('用户 ID 不合法：' + invalid.join('、'));
    return;
  }
  await addMembers(memberClass.value.id as number, { userIds: ids, role: 'student' });
  proxy?.$modal.msgSuccess('已添加');
  memberDialog.visible = false;
  memberIdsText.value = '';
  openMembers(memberClass.value);
}

const importDialog = reactive({ visible: false, loading: false, text: '', results: [] as ImportRowResult[] });

function openImport() {
  if (!memberClass.value) {
    proxy?.$modal.msgWarning('请先在上方班级列表选择一个班级');
    return;
  }
  importDialog.text = '';
  importDialog.results = [];
  importDialog.visible = true;
}

async function submitImport() {
  if (!memberClass.value) return;
  const students = importDialog.text
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => !!line)
    .map((line) => {
      const [userName, nickName, password] = line.split(/[,，\t]/).map((x) => (x || '').trim());
      return { userName, nickName, password: password || undefined };
    })
    .filter((row) => !!row.userName);
  if (!students.length) {
    proxy?.$modal.msgWarning('请按「学号,姓名[,密码]」填写至少一行');
    return;
  }
  importDialog.loading = true;
  try {
    const res = await importStudents(memberClass.value.id as number, students);
    importDialog.results = res.data || [];
    const failed = importDialog.results.filter((row) => !row.ok).length;
    if (failed) {
      proxy?.$modal.msgWarning(`导入完成：成功 ${importDialog.results.length - failed} 人，失败 ${failed} 人`);
    } else {
      proxy?.$modal.msgSuccess(`导入完成：成功 ${importDialog.results.length} 人`);
    }
    openMembers(memberClass.value);
  } finally {
    importDialog.loading = false;
  }
}

onMounted(getList);
</script>

<style scoped>
.form-tip {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
