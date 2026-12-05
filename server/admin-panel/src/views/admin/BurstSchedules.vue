<template>
  <div class="page-container">
    <h2 class="page-title">定时测试配置</h2>

    <!-- 说明提示 -->
    <el-alert 
      type="info" 
      :closable="false" 
      show-icon 
      style="margin-bottom: 20px;"
    >
      <template #title>
        定时任务说明
      </template>
      后端每秒检查一次定时任务。固定间隔任务按「触发间隔(秒)」均匀触发；随机整形在间隔上下限内随机触发（下限受系统配置 shaper.min.interval={{ shaperMinInterval }}秒 约束）。同一 PC、同一进程多任务同时触发时，整形持续时间取最大值。
    </el-alert>

    <!-- 操作区 -->
    <el-card class="action-card">
      <el-row justify="space-between" align="middle">
        <el-col :span="12">
          <span class="card-title">任务列表</span>
          <el-tag type="info" style="margin-left: 10px;">当前 {{ filteredSchedules.length }} 个</el-tag>
        </el-col>
        <el-col :span="12" style="text-align: right;">
          <el-button type="primary" @click="showCreateDialog">
            <el-icon><Plus /></el-icon>新增任务
          </el-button>
          <el-button @click="loadSchedules" :loading="loading">
            <el-icon><Refresh /></el-icon>刷新
          </el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 任务列表（Tab 切换目标类型） -->
    <el-card>
      <el-tabs v-model="targetTab" class="list-tabs">
        <el-tab-pane name="all">
          <template #label>
            <span>全部设备</span>
            <el-tag size="small" type="danger" style="margin-left: 6px;">{{ allDeviceCount }}</el-tag>
          </template>
        </el-tab-pane>
        <el-tab-pane name="online">
          <template #label>
            <span>在线设备</span>
            <el-tag size="small" type="success" style="margin-left: 6px;">{{ onlineDeviceCount }}</el-tag>
          </template>
        </el-tab-pane>
        <el-tab-pane name="single">
          <template #label>
            <span>单设备</span>
            <el-tag size="small" type="primary" style="margin-left: 6px;">{{ singleDeviceCount }}</el-tag>
          </template>
        </el-tab-pane>
      </el-tabs>

      <el-table :data="filteredSchedules" v-loading="loading" stripe style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="name" label="任务名称" width="160" />
        <el-table-column label="任务类型" width="110">
          <template #default="{ row }">
            <el-tag :type="taskTypeTag(row.taskType)" size="small">
              {{ taskTypeLabel(row.taskType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="targetTab === 'single'" label="目标设备" width="200">
          <template #default="{ row }">
            <template v-if="row.targetDevice">
              <el-tooltip :content="row.targetDevice" placement="top">
                <span class="device-id">{{ truncateId(row.targetDevice) }}</span>
              </el-tooltip>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="时间段" width="170">
          <template #default="{ row }">
            <span class="time-range">
              {{ padHour(row.hourStart) }}:00 - {{ row.hourEnd === 24 ? '23:59:59' : padHour(row.hourEnd) + ':00' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="触发间隔" width="120">
          <template #default="{ row }">
            <span class="interval-text">{{ calcInterval(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="窗口内最多" width="110">
          <template #default="{ row }">
            <span class="burst-count">{{ row.burstCount || '-' }} 次</span>
          </template>
        </el-table-column>
        <el-table-column label="参数" min-width="180">
          <template #default="{ row }">
            <template v-if="row.taskType === 'shaper' || row.taskType === 'shaper_random'">
              <span class="param-text">进程: {{ row.processName || '-' }}</span><br />
              <template v-if="row.taskType === 'shaper_random'">
                <span class="param-text">间隔 {{ row.intervalSeconds }}-{{ row.intervalSecondsMax || row.intervalSeconds }}s</span><br />
                <span class="param-text">↑{{ formatRate(row.uploadBps) }}-{{ formatRate(row.uploadBpsMax) }}</span>
                <span class="param-text"> ↓{{ formatRate(row.downloadBps) }}-{{ formatRate(row.downloadBpsMax) }}</span>
                <span class="param-text"> / {{ row.shaperDurationSecMin ?? 0 }}-{{ row.shaperDurationSecMax ?? 0 }}s</span>
              </template>
              <template v-else>
                <span class="param-text">↑{{ formatRate(row.uploadBps) }} ↓{{ formatRate(row.downloadBps) }}</span>
                <span v-if="row.shaperDurationSec" class="param-text"> / {{ row.shaperDurationSec }}s</span>
              </template>
            </template>
            <template v-else>
              <span class="param-text">测试时长: {{ row.burstDuration || 5 }} 秒</span>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-switch
              v-model="row.enabled"
              @change="handleToggleEnabled(row)"
              :loading="row._toggling"
              active-text="启用"
              inactive-text="停用"
              inline-prompt
            />
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="showEditDialog(row)">
              <el-icon><Edit /></el-icon>编辑
            </el-button>
            <el-button type="danger" size="small" @click="handleDelete(row)">
              <el-icon><Delete /></el-icon>删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增/编辑 对话框 -->
    <el-dialog 
      v-model="dialogVisible" 
      :title="isEditing ? '编辑定时任务' : '新增定时任务'" 
      width="550px"
      @close="resetForm"
    >
      <el-form 
        ref="formRef" 
        :model="form" 
        :rules="rules" 
        label-width="120px"
      >
        <el-form-item label="任务类型" prop="taskType">
          <el-radio-group v-model="form.taskType">
            <el-radio value="burst">网速测试</el-radio>
            <el-radio value="shaper">流量整形</el-radio>
            <el-radio value="shaper_random">随机整形</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="任务名称" prop="name">
          <el-input v-model="form.name" placeholder="如：凌晨任务" maxlength="100" show-word-limit />
        </el-form-item>

        <el-form-item label="目标类型" prop="targetType">
          <el-radio-group v-model="form.targetType">
            <el-radio value="all">全部设备</el-radio>
            <el-radio value="online">在线设备</el-radio>
            <el-radio value="single">单个设备</el-radio>
          </el-radio-group>
          <div v-if="form.targetType === 'online'" class="form-tip" style="margin-left: 0; width: 100%;">
            只下发给子进程当前在线的设备（pc:online 心跳判定），离线设备不下发
          </div>
        </el-form-item>

        <el-form-item 
          v-if="form.targetType === 'single'" 
          label="目标设备ID" 
          prop="targetDevice"
        >
          <el-input v-model="form.targetDevice" placeholder="输入 pcDeviceId" />
        </el-form-item>

        <el-form-item label="时间段" required>
          <el-col :span="11">
            <el-form-item prop="hourStart" style="margin-bottom: 0;">
              <el-select v-model="form.hourStart" placeholder="开始小时" style="width: 100%">
                <el-option v-for="h in 24" :key="h-1" :label="`${padHour(h-1)}:00`" :value="h-1" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="2" style="text-align: center; line-height: 32px;">至</el-col>
          <el-col :span="11">
            <el-form-item prop="hourEnd" style="margin-bottom: 0;">
              <el-select v-model="form.hourEnd" placeholder="结束小时" style="width: 100%">
                <!-- hourEnd 范围 1..24, 内部值为排他端点；24 表示当天结束(23:59:59) -->
                <el-option v-for="h in 24" :key="h" :label="h === 24 ? '23:59:59 (全天结束)' : `${padHour(h)}:00`" :value="h" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-form-item>

        <template v-if="form.taskType === 'shaper_random'">
          <el-form-item label="触发间隔(秒)" required>
            <el-input-number v-model="form.intervalSeconds" :min="shaperMinInterval" :max="3600" style="width: 140px" />
            <span style="margin: 0 8px;">~</span>
            <el-input-number v-model="form.intervalSecondsMax" :min="form.intervalSeconds" :max="3600" style="width: 140px" />
            <span class="form-tip">每次触发后随机等待该区间秒数；下限 ≥ 系统配置 {{ shaperMinInterval }} 秒</span>
          </el-form-item>
        </template>
        <el-form-item v-else label="触发间隔(秒)" prop="intervalSeconds">
          <el-input-number
            v-model="form.intervalSeconds"
            :min="1"
            :max="3600"
            :step="1"
            style="width: 200px"
          />
          <span class="form-tip">
            范围 1~3600 秒（最大 1 小时），窗口内最多 {{ calcMaxFires() }} 次
          </span>
        </el-form-item>

        <!-- 网速测试专属字段 -->
        <el-form-item v-if="form.taskType === 'burst'" label="测试时长(秒)" prop="burstDuration">
          <el-input-number 
            v-model="form.burstDuration" 
            :min="1" 
            :max="60" 
            :step="1"
            style="width: 200px"
          />
        </el-form-item>

        <!-- 流量整形 / 随机整形 -->
        <template v-if="form.taskType === 'shaper' || form.taskType === 'shaper_random'">
          <el-divider content-position="left">{{ form.taskType === 'shaper_random' ? '随机整形参数（上下限）' : '流量整形参数' }}</el-divider>

          <el-form-item label="进程名称" prop="processName">
            <el-select
              v-model="form.processNames"
              placeholder="请选择进程（可多选）"
              filterable
              multiple
              allow-create
              collapse-tags
              collapse-tags-tooltip
              style="width: 320px"
            >
              <el-option
                v-for="pn in processNameList"
                :key="pn.id"
                :label="pn.name + (pn.remark ? ` (${pn.remark})` : '')"
                :value="pn.name"
              />
            </el-select>
          </el-form-item>

          <el-form-item :label="form.taskType === 'shaper_random' ? '上传限速(B/s)' : '上传限速'">
            <el-input-number v-model="form.uploadBps" :min="0" :max="104857600" :step="100" style="width: 140px" />
            <template v-if="form.taskType === 'shaper_random'">
              <span style="margin: 0 8px;">~</span>
              <el-input-number v-model="form.uploadBpsMax" :min="form.uploadBps" :max="104857600" :step="100" style="width: 140px" />
            </template>
            <span class="form-tip">B/s</span>
          </el-form-item>

          <el-form-item :label="form.taskType === 'shaper_random' ? '下载限速(B/s)' : '下载限速'">
            <el-input-number v-model="form.downloadBps" :min="0" :max="104857600" :step="1024" style="width: 140px" />
            <template v-if="form.taskType === 'shaper_random'">
              <span style="margin: 0 8px;">~</span>
              <el-input-number v-model="form.downloadBpsMax" :min="form.downloadBps" :max="104857600" :step="1024" style="width: 140px" />
            </template>
            <span class="form-tip">B/s</span>
          </el-form-item>

          <template v-if="form.taskType === 'shaper_random'">
            <el-form-item label="整形持续(秒)">
              <el-input-number v-model="form.shaperDurationSecMin" :min="0" :max="86400" style="width: 140px" />
              <span style="margin: 0 8px;">~</span>
              <el-input-number v-model="form.shaperDurationSecMax" :min="form.shaperDurationSecMin" :max="86400" style="width: 140px" />
              <span class="form-tip">每次触发在区间内随机；同进程多任务同时触发取最大持续秒数</span>
            </el-form-item>
          </template>
          <el-form-item v-else label="整形持续(秒)" prop="shaperDurationSec">
            <el-input-number
              v-model="form.shaperDurationSec"
              :min="0"
              :max="form.intervalSeconds || 3600"
              :step="1"
              style="width: 200px"
            />
            <span class="form-tip">
              <template v-if="form.shaperDurationSec === 0">持续到下次触发或 STOP</template>
              <template v-else>{{ form.shaperDurationSec }}s 后自动停止</template>
              · 上限 = 触发间隔 ({{ form.intervalSeconds }}s)
            </span>
          </el-form-item>
        </template>

        <el-form-item label="启用状态">
          <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitting">
          {{ isEditing ? '保存修改' : '创建任务' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { getBurstSchedules, createBurstSchedule, updateBurstSchedule, deleteBurstSchedule } from '@/api/burst'
import { getProcessNames } from '@/api/processName'
import { getSystemConfigs } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

const shaperMinInterval = ref(10)
const loading = ref(false)
const schedules = ref([])
const processNameList = ref([])
const targetTab = ref('all')

const allDeviceCount = computed(() => schedules.value.filter(s => s.targetType === 'all').length)
const onlineDeviceCount = computed(() => schedules.value.filter(s => s.targetType === 'online').length)
const singleDeviceCount = computed(() => schedules.value.filter(s => s.targetType === 'single').length)
const filteredSchedules = computed(() => schedules.value.filter(s => s.targetType === targetTab.value))

// 对话框
const dialogVisible = ref(false)
const isEditing = ref(false)
const editingId = ref(null)
const formRef = ref(null)
const submitting = ref(false)

const form = reactive({
  taskType: 'burst',
  name: '',
  targetType: 'all',
  targetDevice: '',
  hourStart: 0,
  hourEnd: 1,
  intervalSeconds: 60,
  burstDuration: 5,
  enabled: true,
  processNames: ['chrome'],
  uploadBps: 0,
  downloadBps: 512000,
  uploadBpsMax: 512000,
  downloadBpsMax: 1048576,
  intervalSecondsMax: 120,
  shaperDurationSec: 0,
  shaperDurationSecMin: 10,
  shaperDurationSecMax: 60
})

const rules = {
  taskType: [
    { required: true, message: '请选择任务类型', trigger: 'change' }
  ],
  name: [
    { required: true, message: '请输入任务名称', trigger: 'blur' }
  ],
  targetType: [
    { required: true, message: '请选择目标类型', trigger: 'change' }
  ],
  targetDevice: [
    { 
      validator: (rule, value, callback) => {
        if (form.targetType === 'single' && !value) {
          callback(new Error('单设备模式必须填写设备ID'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ],
  hourStart: [
    { required: true, message: '请选择开始小时', trigger: 'change' }
  ],
  hourEnd: [
    {
      validator: (rule, value, callback) => {
        if (value === undefined || value === null) {
          callback(new Error('请选择结束小时'))
        } else if (value <= form.hourStart) {
          callback(new Error('结束小时必须大于开始小时（不支持跨天）'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ],
  intervalSeconds: [
    { required: true, message: '请输入触发间隔(秒)', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (!value || value <= 0) {
          callback(new Error('触发间隔必须大于 0'))
        } else         if (form.taskType === 'shaper' && form.shaperDurationSec > value) {
          callback(new Error('间隔(' + value + 's) 必须 ≥ 持续时间(' + form.shaperDurationSec + 's)'))
        } else if (form.taskType === 'shaper_random' && value < shaperMinInterval.value) {
          callback(new Error('间隔下限不能小于系统配置 ' + shaperMinInterval.value + ' 秒'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ],
  burstDuration: [
    { required: true, message: '请输入测试时长', trigger: 'blur' }
  ],
  shaperDurationSec: [
    {
      validator: (rule, value, callback) => {
        if (form.taskType === 'shaper' && value > form.intervalSeconds) {
          callback(new Error('持续时间不能大于触发间隔(' + form.intervalSeconds + 's)'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ],
  processName: [
    {
      validator: (rule, value, callback) => {
        if ((form.taskType === 'shaper' || form.taskType === 'shaper_random') && (!form.processNames || form.processNames.length === 0)) {
          callback(new Error('流量整形任务必须选择至少一个进程'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ]
}

const loadSchedules = async () => {
  loading.value = true
  try {
    const res = await getBurstSchedules()
    if (Array.isArray(res)) {
      schedules.value = res
    } else if (res.data) {
      schedules.value = Array.isArray(res.data) ? res.data : []
    } else {
      schedules.value = []
    }
  } catch (e) {
    console.error('加载定时任务失败:', e)
  } finally {
    loading.value = false
  }
}

const showCreateDialog = () => {
  isEditing.value = false
  editingId.value = null
  resetForm()
  form.targetType = targetTab.value
  dialogVisible.value = true
}

const showEditDialog = (row) => {
  isEditing.value = true
  editingId.value = row.id
  form.taskType = row.taskType || 'burst'
  form.name = row.name
  form.targetType = row.targetType
  form.targetDevice = row.targetDevice || ''
  form.hourStart = row.hourStart
  form.hourEnd = row.hourEnd
  // 优先用 intervalSeconds 字段；老数据兼容: 从 burstCount 反推
  if (row.intervalSeconds && row.intervalSeconds > 0) {
    form.intervalSeconds = row.intervalSeconds
  } else if (row.burstCount && row.burstCount > 0) {
    let hrs = (row.hourEnd - row.hourStart)
    if (hrs <= 0) hrs += 24
    form.intervalSeconds = Math.max(1, Math.floor(hrs * 3600 / row.burstCount))
  } else {
    form.intervalSeconds = 60
  }
  form.burstDuration = row.burstDuration || 5
  form.enabled = row.enabled
  form.processNames = row.processName ? row.processName.split(',').map(s => s.trim()).filter(Boolean) : ['chrome']
  form.uploadBps = row.uploadBps || 0
  form.downloadBps = row.downloadBps || 512000
  form.shaperDurationSec = row.shaperDurationSec || 0
  form.intervalSecondsMax = row.intervalSecondsMax || row.intervalSeconds || 120
  form.uploadBpsMax = row.uploadBpsMax ?? row.uploadBps ?? 0
  form.downloadBpsMax = row.downloadBpsMax ?? row.downloadBps ?? 0
  form.shaperDurationSecMin = row.shaperDurationSecMin ?? 0
  form.shaperDurationSecMax = row.shaperDurationSecMax ?? 0
  dialogVisible.value = true
}

const resetForm = () => {
  form.taskType = 'burst'
  form.name = ''
  form.targetType = 'all'
  form.targetDevice = ''
  form.hourStart = 0
  form.hourEnd = 1
  form.intervalSeconds = 60
  form.burstDuration = 5
  form.enabled = true
  form.processNames = ['chrome']
  form.uploadBps = 0
  form.downloadBps = 512000
  form.shaperDurationSec = 0
  form.intervalSecondsMax = 120
  form.uploadBpsMax = 512000
  form.downloadBpsMax = 1048576
  form.shaperDurationSecMin = 10
  form.shaperDurationSecMax = 60
  if (formRef.value) {
    formRef.value.resetFields()
  }
}

const handleSubmit = async () => {
  if (!formRef.value) return
  
  try {
    await formRef.value.validate()
  } catch {
    return
  }

  submitting.value = true
  try {
    const data = {
      taskType: form.taskType,
      name: form.name,
      targetType: form.targetType,
      targetDevice: form.targetType === 'single' ? form.targetDevice : null,
      hourStart: form.hourStart,
      hourEnd: form.hourEnd,
      intervalSeconds: form.intervalSeconds,
      burstDuration: form.burstDuration,
      enabled: form.enabled
    }

    if (form.taskType === 'shaper' || form.taskType === 'shaper_random') {
      data.processName = form.processNames.join(',')
      data.uploadBps = form.uploadBps
      data.downloadBps = form.downloadBps
      if (form.taskType === 'shaper_random') {
        data.intervalSecondsMax = form.intervalSecondsMax
        data.uploadBpsMax = form.uploadBpsMax
        data.downloadBpsMax = form.downloadBpsMax
        data.shaperDurationSecMin = form.shaperDurationSecMin
        data.shaperDurationSecMax = form.shaperDurationSecMax
      } else {
        data.shaperDurationSec = form.shaperDurationSec
      }
    }

    if (isEditing.value) {
      const res = await updateBurstSchedule(editingId.value, data)
      ElMessage.success(res.message || '修改成功')
    } else {
      const res = await createBurstSchedule(data)
      ElMessage.success(res.message || '创建成功')
    }
    
    dialogVisible.value = false
    loadSchedules()
  } catch (e) {
    console.error(e)
  } finally {
    submitting.value = false
  }
}

const handleToggleEnabled = async (row) => {
  row._toggling = true
  try {
    const res = await updateBurstSchedule(row.id, { enabled: row.enabled })
    ElMessage.success(res.message || (row.enabled ? '已启用' : '已停用'))
  } catch (e) {
    // 回滚
    row.enabled = !row.enabled
    console.error(e)
  } finally {
    row._toggling = false
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定要删除定时任务「${row.name}」吗？`,
      '确认删除',
      { type: 'warning' }
    )
  } catch { return }

  try {
    const res = await deleteBurstSchedule(row.id)
    ElMessage.success(res.message || '删除成功')
    loadSchedules()
  } catch (e) {
    console.error(e)
  }
}

// 工具函数
const padHour = (h) => {
  return String(h).padStart(2, '0')
}

const taskTypeLabel = (t) => {
  if (t === 'shaper') return '流量整形'
  if (t === 'shaper_random') return '随机整形'
  return '网速测试'
}
const taskTypeTag = (t) => {
  if (t === 'shaper') return 'warning'
  if (t === 'shaper_random') return 'danger'
  return 'success'
}

// 列表展示: 优先 row.intervalSeconds; 老数据走 burstCount 反推
const calcInterval = (row) => {
  if (row.taskType === 'shaper_random') {
    const min = row.intervalSeconds || '-'
    const max = row.intervalSecondsMax || min
    return `${min}~${max} 秒(随机)`
  }
  let interval
  if (row.intervalSeconds && row.intervalSeconds > 0) {
    interval = row.intervalSeconds
  } else if (row.burstCount && row.burstCount > 0) {
    let hours = row.hourEnd - row.hourStart
    if (hours <= 0) hours += 24
    interval = Math.floor((hours * 3600) / row.burstCount)
  } else {
    return '-'
  }
  if (interval >= 3600) {
    return `${(interval / 3600).toFixed(1)} 小时`
  } else if (interval >= 60) {
    return `${Math.floor(interval / 60)} 分钟`
  } else {
    return `${interval} 秒`
  }
}

// 表单提示: 当前时段 + 间隔下，窗口内能塞多少次
const calcMaxFires = () => {
  let hours = form.hourEnd - form.hourStart
  if (hours <= 0) hours += 24
  if (!form.intervalSeconds || form.intervalSeconds <= 0) return '-'
  return Math.max(1, Math.floor((hours * 3600) / form.intervalSeconds))
}

// （兼容: 旧调用点保留，但走 calcMaxFires 文案）
const calcFormInterval = () => {
  let hours = form.hourEnd - form.hourStart
  if (hours <= 0) hours += 24
  if (!form.intervalSeconds) return '-'
  const interval = form.intervalSeconds
  if (interval >= 3600) {
    return `${(interval / 3600).toFixed(1)} 小时`
  } else if (interval >= 60) {
    return `${Math.floor(interval / 60)} 分 ${interval % 60} 秒`
  } else {
    return `${interval} 秒`
  }
}

const formatRate = (bps) => {
  if (!bps || bps <= 0) return '不限'
  if (bps < 1024) return `${bps} B/s`
  const kbps = bps / 1024
  if (kbps >= 1024) {
    return `${(kbps / 1024).toFixed(1)} MB/s`
  }
  return `${Math.round(kbps)} KB/s`
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const truncateId = (id) => {
  if (!id) return '-'
  if (id.length <= 16) return id
  return id.substring(0, 8) + '...' + id.substring(id.length - 6)
}

const loadProcessNames = async () => {
  try {
    const res = await getProcessNames()
    processNameList.value = Array.isArray(res) ? res : (res.data || [])
  } catch (e) {
    console.error('加载进程名称列表失败:', e)
  }
}

const loadShaperMinInterval = async () => {
  try {
    const res = await getSystemConfigs()
    const list = Array.isArray(res) ? res : (res.data || res.content || [])
    const item = list.find(c => c.key === 'shaper.min.interval')
    if (item && item.value) {
      shaperMinInterval.value = Math.max(1, parseInt(item.value, 10) || 10)
    }
  } catch (e) {
    console.warn('加载 shaper.min.interval 失败', e)
  }
}

onMounted(() => {
  loadSchedules()
  loadProcessNames()
  loadShaperMinInterval()
})
</script>

<style lang="scss" scoped>
.action-card {
  margin-bottom: 20px;

  .card-title {
    font-size: 16px;
    font-weight: 600;
    color: #303133;
  }
}

.device-id {
  font-family: monospace;
  font-size: 12px;
  color: #606266;
  cursor: pointer;
}

.time-range {
  font-family: monospace;
  font-weight: 600;
  color: #409eff;
}

.burst-count {
  font-weight: 500;
  color: #e6a23c;
}

.interval-text {
  font-size: 13px;
  color: #606266;
}

.param-text {
  font-size: 12px;
  color: #606266;
  font-family: monospace;
}

.form-tip {
  margin-left: 12px;
  font-size: 13px;
  color: #909399;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.list-tabs {
  margin-bottom: 16px;

  :deep(.el-tabs__header) {
    margin-bottom: 0;
  }
}
</style>
