<template>
  <div class="p-2">
    <el-row :gutter="10">
      <el-col :span="10">
        <el-card shadow="hover">
          <template #header>
            考场
            <el-button v-hasPermi="['scj:activity:edit']" class="fr" size="small" type="primary" @click="roomDialog.visible = true">
              新增考场
            </el-button>
          </template>
          <el-table border :data="rooms">
            <el-table-column label="教学楼" prop="building" width="120" />
            <el-table-column label="考场" prop="roomNo" width="100" />
            <el-table-column label="容量" prop="capacity" width="80" />
            <el-table-column label="状态" prop="status" width="90" />
          </el-table>
          <el-empty v-if="!rooms.length" description="还没有考场" />
        </el-card>
      </el-col>

      <el-col :span="14">
        <el-card shadow="hover">
          <template #header>场次</template>
          <el-form :inline="true">
            <el-form-item label="活动">
              <el-select v-model="activityId" placeholder="选择活动" style="width: 220px" @change="loadSessions">
                <el-option v-for="a in activities" :key="a.id" :label="a.title" :value="a.id" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button v-hasPermi="['scj:activity:edit']" type="primary" :disabled="!activityId" @click="openSession">新建场次</el-button>
            </el-form-item>
          </el-form>
          <el-table border :data="sessions">
            <el-table-column label="ID" prop="id" width="70" />
            <el-table-column label="起止时间" min-width="300">
              <template #default="scope">{{ scope.row.startAt }} ~ {{ scope.row.endAt }}</template>
            </el-table-column>
            <el-table-column label="时长" prop="durationMin" width="80" />
            <el-table-column label="状态" width="100">
              <template #default="scope">
                <el-tag size="small" :type="scope.row.status === 'published' ? 'success' : scope.row.status === 'closed' ? 'info' : 'warning'">
                  {{ sessionText(scope.row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="300" fixed="right">
              <template #default="scope">
                <el-button link type="primary" @click="doAssign(scope.row)">分座</el-button>
                <el-button link type="primary" @click="doConflicts(scope.row)">查冲突</el-button>
                <el-button link type="success" @click="doPublish(scope.row)">发布</el-button>
                <el-button link type="warning" @click="showSeats(scope.row)">座位</el-button>
                <el-button link type="danger" @click="doClose(scope.row)">归档</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!sessions.length" description="该活动还没有场次" />
        </el-card>
      </el-col>
    </el-row>

    <el-dialog v-model="roomDialog.visible" title="新增考场" width="460px">
      <el-form label-width="90px">
        <el-form-item label="教学楼"><el-input v-model="roomDialog.form.building" /></el-form-item>
        <el-form-item label="考场号"><el-input v-model="roomDialog.form.roomNo" /></el-form-item>
        <el-form-item label="容量"><el-input-number v-model="roomDialog.form.capacity" :min="1" :max="500" /></el-form-item>
        <el-form-item label="设备"><el-input v-model="roomDialog.form.equipment" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="saveRoom">保 存</el-button>
        <el-button @click="roomDialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="sessionDialog.visible" title="新建场次" width="520px">
      <el-form label-width="90px">
        <el-form-item label="教学班">
          <el-select v-model="sessionDialog.classId" :disabled="sessionDialog.classOptions.length <= 1" placeholder="多班活动请选择本场次面向的班级" style="width: 100%">
            <el-option v-for="c in sessionDialog.classOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="考场">
          <el-select v-model="sessionDialog.roomId" style="width: 100%">
            <el-option v-for="r in rooms" :key="r.id" :label="`${r.building} ${r.roomNo}（${r.capacity}）`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="起止时间">
          <el-date-picker
            v-model="sessionDialog.range"
            type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            start-placeholder="开始"
            end-placeholder="结束"
          />
        </el-form-item>
        <el-form-item label="时长(分)"><el-input-number v-model="sessionDialog.durationMin" :min="5" :max="600" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button type="primary" @click="saveSession">保 存</el-button>
        <el-button @click="sessionDialog.visible = false">取 消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="seatDialog.visible" title="座位与准考证" width="620px">
      <el-table border max-height="420" :data="seatDialog.rows">
        <el-table-column label="座位" prop="seatNo" width="90" />
        <el-table-column label="准考证号" prop="ticketNo" width="200" />
        <el-table-column label="用户ID" prop="userId" min-width="180" />
        <el-table-column label="签到" width="110">
          <template #default="scope">{{ scope.row.checkedInAt || '未签到' }}</template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup name="ScjExamArrange" lang="ts">
import { getActivity, myActivities } from '@/api/scj/activity';
import {
  addRoom,
  addSession,
  assignSeats,
  closeSession,
  listRooms,
  listSeats,
  listSessions,
  publishSession,
  sessionConflicts
} from '@/api/scj/exam';
import { ScjActivity, ScjExamRoom, ScjExamSeat, ScjExamSession } from '@/api/scj/types';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const activities = ref<ScjActivity[]>([]);
const rooms = ref<ScjExamRoom[]>([]);
const sessions = ref<ScjExamSession[]>([]);
const activityId = ref<number | undefined>(undefined);

const roomDialog = reactive({ visible: false, form: { building: '', roomNo: '', capacity: 40, equipment: '机房' } as any });
const sessionDialog = reactive({
  visible: false,
  classId: undefined as number | undefined,
  classOptions: [] as { id: number; name: string }[],
  roomId: undefined as any,
  range: [] as string[],
  durationMin: 120
});
const seatDialog = reactive({ visible: false, rows: [] as ScjExamSeat[] });

const sessionText = (s?: string) => ({ draft: '草稿', published: '已发布', closed: '已归档' } as Record<string, string>)[s || ''] || s;

async function loadRooms() {
  const res = await listRooms();
  rooms.value = res.data;
}

async function loadSessions() {
  sessions.value = [];
  if (!activityId.value) return;
  const res = await listSessions(activityId.value);
  sessions.value = res.data;
}

async function saveRoom() {
  await addRoom(roomDialog.form);
  proxy?.$modal.msgSuccess('已新增考场');
  roomDialog.visible = false;
  loadRooms();
}

async function openSession() {
  sessionDialog.classOptions = [];
  sessionDialog.classId = undefined;
  if (activityId.value) {
    // 场次只面向一个班：多班活动必须让教师选本场排哪个班的名册，否则分座会混班。
    const detail = (await getActivity(activityId.value)).data;
    const ids = detail.classIds || (detail.classId ? [detail.classId] : []);
    const names = detail.classNames || [];
    sessionDialog.classOptions = ids.map((id, index) => ({ id, name: names[index] || `班级 ${id}` }));
    sessionDialog.classId = sessionDialog.classOptions[0]?.id;
  }
  sessionDialog.roomId = rooms.value[0]?.id;
  sessionDialog.range = [];
  sessionDialog.durationMin = 120;
  sessionDialog.visible = true;
}

async function saveSession() {
  if (!sessionDialog.roomId || sessionDialog.range?.length !== 2) {
    proxy?.$modal.msgError('请选择考场与起止时间');
    return;
  }
  await addSession({
    activityId: activityId.value as number,
    classId: sessionDialog.classId,
    roomId: sessionDialog.roomId,
    startAt: sessionDialog.range[0],
    endAt: sessionDialog.range[1],
    durationMin: sessionDialog.durationMin
  });
  proxy?.$modal.msgSuccess('已创建场次');
  sessionDialog.visible = false;
  loadSessions();
}

async function doAssign(row: ScjExamSession) {
  const res = await assignSeats(row.id as number);
  proxy?.$modal.msgSuccess(`已为 ${res.data} 名考生分座`);
  loadSessions();
}

async function doConflicts(row: ScjExamSession) {
  const res = await sessionConflicts(row.id as number);
  if (!res.data.length) {
    proxy?.$modal.msgSuccess('无排考冲突');
  } else {
    proxy?.$modal.msgError(res.data.join('；'));
  }
}

async function doPublish(row: ScjExamSession) {
  await publishSession(row.id as number);
  proxy?.$modal.msgSuccess('场次已发布，准考证对考生可见');
  loadSessions();
}

async function doClose(row: ScjExamSession) {
  await proxy?.$modal.confirm('归档后该场次不再参与冲突校验，确认？');
  await closeSession(row.id as number);
  proxy?.$modal.msgSuccess('已归档');
  loadSessions();
}

async function showSeats(row: ScjExamSession) {
  const res = await listSeats(row.id as number);
  seatDialog.rows = res.data;
  seatDialog.visible = true;
}

onMounted(async () => {
  const [actRes] = await Promise.all([myActivities(), loadRooms()]);
  activities.value = actRes.data;
});
</script>
