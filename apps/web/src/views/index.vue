<template>
  <div class="p-2 scj-home">
    <el-card shadow="hover" class="hero">
      <div class="hero-top">
        <div class="hero-main">
          <h2>{{ portalHeading }}</h2>
          <p class="hero-brand">智程云评 · 程序设计实验练习与考试平台</p>
          <p class="hero-desc">{{ portalDesc }}</p>
        </div>
        <div class="hero-side">
          <el-tag class="portal-tag" size="small" :type="portalTagType" effect="dark">{{ portalLabel }}</el-tag>
          <div class="hero-greet">{{ greeting }}，{{ userStore.nickname || '同学' }}</div>
          <el-button v-if="userStore.portals.length > 1" link type="primary" @click="cyclePortal">切换到{{ nextPortalLabel }}端</el-button>
        </div>
      </div>
    </el-card>

    <AdminHome v-if="portal === 'admin'" class="mt10" />
    <TeacherHome v-else-if="portal === 'teacher'" class="mt10" />
    <StudentHome v-else class="mt10" />
  </div>
</template>

<script setup name="Index" lang="ts">
import { useUserStore } from '@/store/modules/user';
import { useScjPortalStore } from '@/store/modules/scjPortal';
import AdminHome from './scj/portal/AdminHome.vue';
import TeacherHome from './scj/portal/TeacherHome.vue';
import StudentHome from './scj/portal/StudentHome.vue';

const userStore = useUserStore();
const portalStore = useScjPortalStore();
portalStore.restore();

const LABELS: Record<string, string> = { student: '学习中心', teacher: '教学管理', admin: '平台管理' };
const DESCS: Record<string, string> = {
  student: '从「我的练习」进入题目集作答，交卷后等待教师发布成绩。',
  teacher: '从「课程管理」建课建班，「题库管理」出题并自测，「作业考试」发布题目集。',
  admin: '教学统计与评测资源已开放（只读聚合列与 Worker 心跳）；用户审核在「注册审核」页，模型额度随配额接口分批开放。'
};
const TAG_TYPES: Record<string, 'success' | 'warning' | 'info'> = { student: 'info', teacher: 'success', admin: 'warning' };

// 端归属由服务端 /scj/portal/my 给出，前端不复制角色→端映射；多端用户选过的端按账号记住
// 选择状态放在 scjPortal store：首页与侧栏必须读同一个「当前端」，否则会出现首页是教师端、侧栏是学生端
const portal = computed(() => portalStore.current);
const portalHeading = computed(() => LABELS[portal.value] || portal.value);
const portalLabel = computed(() => LABELS[portal.value] || portal.value);
const portalDesc = computed(() => DESCS[portal.value] || '');
const portalTagType = computed(() => TAG_TYPES[portal.value] || 'info');
const nextPortalLabel = computed(() => {
  const next = portalStore.next;
  return next ? LABELS[next] || next : '其他端';
});
const greeting = computed(() => {
  const h = new Date().getHours();
  if (h < 6) return '夜深了';
  if (h < 12) return '上午好';
  if (h < 18) return '下午好';
  return '晚上好';
});

function cyclePortal() {
  portalStore.cycle();
}
</script>

<style scoped>
.hero h2 {
  margin: 0 0 6px;
}
.hero-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}
.hero-brand {
  margin: 0 0 6px;
  font-size: 13px;
  letter-spacing: 0.5px;
  color: var(--el-text-color-secondary);
}
.hero-desc {
  margin: 0;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}
.hero-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  white-space: nowrap;
}
.hero-greet {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.scj-home :deep(.stat-card) {
  text-align: center;
  cursor: pointer;
}
.scj-home :deep(.stat-value) {
  font-size: 26px;
  font-weight: 600;
}
.scj-home :deep(.stat-label) {
  margin-top: 4px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
