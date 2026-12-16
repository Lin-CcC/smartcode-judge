<template>
  <div class="apply-page">
    <el-card shadow="never" class="apply-card">
      <template #header>
        <div class="apply-head">
          <span class="apply-title">教师注册申请</span>
          <el-button link type="primary" @click="router.push('/login')">返回登录</el-button>
        </div>
      </template>

      <el-alert v-if="enabled === false" type="warning" :closable="false" show-icon title="教师自助注册当前已关闭，请联系院系管理员直接建号。" />

      <template v-else>
        <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
          <el-form-item label="登录名" prop="userName">
            <el-input v-model="form.userName" maxlength="30" placeholder="字母开头，4-30 位字母数字下划线" />
          </el-form-item>
          <el-form-item label="姓名" prop="nickName">
            <el-input v-model="form.nickName" maxlength="30" />
          </el-form-item>
          <el-form-item label="工号" prop="staffNo">
            <el-input v-model="form.staffNo" maxlength="32" />
          </el-form-item>
          <el-form-item label="手机号" prop="phonenumber">
            <el-input v-model="form.phonenumber" maxlength="20" placeholder="手机号与邮箱至少填一项" />
          </el-form-item>
          <el-form-item label="邮箱" prop="email">
            <el-input v-model="form.email" maxlength="64" />
          </el-form-item>
          <el-form-item label="职称/课程" prop="titleInfo">
            <el-input v-model="form.titleInfo" maxlength="120" placeholder="如：讲师，《程序设计基础》" />
          </el-form-item>
          <el-form-item label="邀请码" prop="inviteCode">
            <el-input v-model="form.inviteCode" maxlength="32" placeholder="有院系邀请码可填，命中后自动通过审核" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password maxlength="30" placeholder="6-30 位，审核通过后用此密码登录" />
          </el-form-item>
          <el-form-item label="验证码" prop="code">
            <div class="captcha-row">
              <el-input v-model="form.code" maxlength="8" placeholder="图中字符" />
              <img v-if="captchaUrl" :src="captchaUrl" class="captcha-img" alt="验证码" @click="loadCaptcha" />
              <el-button v-else link type="primary" @click="loadCaptcha">获取验证码</el-button>
            </div>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="submitting" @click="submit">提交申请</el-button>
          </el-form-item>
        </el-form>

        <el-divider content-position="left">查询进度</el-divider>
        <el-form :model="lookup" inline>
          <el-form-item label="申请单号">
            <el-input v-model="lookup.applyNo" placeholder="RA20261031-0001" style="width: 200px" />
          </el-form-item>
          <el-form-item label="工号后四位">
            <el-input v-model="lookup.staffNoTail" maxlength="8" style="width: 130px" />
          </el-form-item>
          <el-form-item>
            <el-button :loading="querying" @click="query">查询</el-button>
          </el-form-item>
        </el-form>
        <el-descriptions v-if="progress" :column="2" border size="small">
          <el-descriptions-item label="单号">{{ progress.applyNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusText(progress.status) }}</el-descriptions-item>
          <el-descriptions-item label="姓名">{{ progress.nickName }}</el-descriptions-item>
          <el-descriptions-item label="审核时间">{{ progress.reviewTime || '-' }}</el-descriptions-item>
          <el-descriptions-item v-if="progress.reviewNote" label="驳回理由" :span="2">{{ progress.reviewNote }}</el-descriptions-item>
        </el-descriptions>
      </template>
    </el-card>
  </div>
</template>

<script setup name="ScjTeacherApply" lang="ts">
import { ElMessageBox } from 'element-plus';
import { applyTeacher, applyProgress, registerCaptcha, registerConfig, ApplyProgress, TeacherApplyForm } from '@/api/scj/register';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const router = useRouter();

const enabled = ref<boolean | null>(null);
const captchaUrl = ref('');
const submitting = ref(false);
const querying = ref(false);
const progress = ref<ApplyProgress | null>(null);
const formRef = ref<ElFormInstance>();

const form = reactive<TeacherApplyForm>({
  userName: '',
  nickName: '',
  staffNo: '',
  phonenumber: '',
  email: '',
  titleInfo: '',
  inviteCode: '',
  password: '',
  code: '',
  uuid: ''
});

const lookup = reactive({ applyNo: '', staffNoTail: '' });

const STATUS: Record<string, string> = {
  pending: '待审核',
  approved: '已通过（请用注册密码登录后修改）',
  rejected: '已驳回',
  expired: '已过期',
  activated: '已激活'
};
const statusText = (status?: string) => STATUS[status || ''] || status || '-';

const rules: ElFormRules = {
  userName: [
    { required: true, message: '登录名不能为空', trigger: 'blur' },
    { pattern: /^[A-Za-z][A-Za-z0-9_]{3,29}$/, message: '字母开头，4-30 位字母数字下划线', trigger: 'blur' }
  ],
  nickName: [{ required: true, message: '姓名不能为空', trigger: 'blur' }],
  staffNo: [{ required: true, message: '工号不能为空', trigger: 'blur' }],
  password: [
    { required: true, message: '密码不能为空', trigger: 'blur' },
    { min: 6, max: 30, message: '密码长度 6-30 位', trigger: 'blur' }
  ],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  code: [{ required: true, message: '验证码不能为空', trigger: 'blur' }]
};

async function loadCaptcha() {
  try {
    const res = await registerCaptcha();
    captchaUrl.value = 'data:image/png;base64,' + res.data.img;
    form.uuid = res.data.uuid;
    form.code = '';
  } catch {
    captchaUrl.value = '';
  }
}

function submit() {
  formRef.value?.validate(async (valid: boolean) => {
    if (!valid) return;
    if (!form.phonenumber && !form.email) {
      proxy.$modal.msgWarning('手机号与邮箱至少填写一项');
      return;
    }
    submitting.value = true;
    try {
      const res = await applyTeacher({ ...form, deptId: null });
      const receipt = res.data;
      lookup.applyNo = receipt.applyNo;
      lookup.staffNoTail = form.staffNo.slice(-4);
      await ElMessageBox.alert(
        receipt.status === 'approved'
          ? `申请单号 ${receipt.applyNo}，命中邀请码已自动通过，请直接用注册密码登录。`
          : `申请单号 ${receipt.applyNo}，请保存该单号用于查询进度。`,
        '提交成功',
        { type: 'success' }
      );
      formRef.value?.resetFields();
      await loadCaptcha();
    } finally {
      submitting.value = false;
    }
  });
}

async function query() {
  if (!lookup.applyNo || !lookup.staffNoTail) {
    proxy.$modal.msgWarning('请填写单号与工号后四位');
    return;
  }
  querying.value = true;
  try {
    const res = await applyProgress(lookup.applyNo.trim(), lookup.staffNoTail.trim());
    progress.value = res.data;
  } finally {
    querying.value = false;
  }
}

onMounted(async () => {
  try {
    const res = await registerConfig();
    enabled.value = !!res.data.enabled;
  } catch {
    enabled.value = null;
  }
  if (enabled.value !== false) {
    await loadCaptcha();
  }
});
</script>

<style scoped>
.apply-page {
  display: flex;
  justify-content: center;
  min-height: 100vh;
  padding: 40px 16px;
  background: #f3f5f9;
}
.apply-card {
  width: 660px;
  height: fit-content;
}
.apply-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.apply-title {
  font-size: 17px;
  font-weight: 600;
}
.captcha-row {
  display: flex;
  gap: 10px;
  align-items: center;
  width: 100%;
}
.captcha-img {
  height: 36px;
  cursor: pointer;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}
</style>
