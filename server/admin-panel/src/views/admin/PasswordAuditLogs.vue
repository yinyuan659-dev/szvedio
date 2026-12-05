<template>
  <div class="pwd-audit-logs">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>密码变更审计开关</span>
          <el-button :loading="configLoading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>打开后，<b>任何一次改动账号密码 / 绑定码</b>都会被记下来，专门回答「密码到底是谁改的」。</div>
        <div>· 记录内容：时间、<b>被改账号</b>、改的是<b>登录密码还是绑定码</b>、<b>触发接口</b>、<b>操作者</b>、旧值 → 新值。</div>
        <div>· 覆盖全部改密路径：本人自助改密、PC端改设备密码、密保重置、管理员重置、代理重置、子进程账号自愈校准，以及<b>同设备联动改密</b>（最容易让人一头雾水的那条）。</div>
        <div>· 日志按<b>日期</b>分文件（password-audit.log），可直接下载。</div>
        <div style="color:#e6a23c;">⚠️ 日志含明文密码，仅供排查用，排查完请关闭并删除。单文件上限 50MB。</div>
      </el-alert>

      <div class="switch-row" v-loading="configLoading">
        <el-switch
          v-model="logEnabled"
          size="large"
          active-text="记录中（任何改密都会写日志）"
          inactive-text="已关闭"
          :loading="configSaving"
          :before-change="handleToggle"
        />
      </div>
    </el-card>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <span>日志浏览 / 下载（按日期）</span>
          <div>
            <el-select v-model="selectedDate" placeholder="选择日期" size="small" style="width: 160px; margin-right: 8px;" @change="loadFiles">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-button :loading="listLoading" size="small" @click="refreshAll">刷新</el-button>
            <el-button v-if="selectedDate" type="danger" size="small" plain @click="handleDeleteDate">删除整天</el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="!files.length && !listLoading" description="该日期暂无密码变更记录（说明这天没有任何账号被改过密码）" />

      <el-table v-else :data="files" v-loading="listLoading" border>
        <el-table-column label="日志文件（点击下载）" min-width="360">
          <template #default="{ row }">
            <el-button size="small" type="primary" plain @click="handleDownload(row.name)">
              {{ row.name }}（{{ formatSize(row.size) }}）
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="120">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column label="最后修改" min-width="180">
          <template #default="{ row }">{{ formatTime(row.modifiedAt) }}</template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getPasswordAuditConfig, setPasswordAuditConfig,
  getPasswordAuditDates, getPasswordAuditFiles,
  downloadPasswordAuditFile, deletePasswordAudit
} from '@/api/admin'

const configLoading = ref(false)
const configSaving = ref(false)
const logEnabled = ref(false)

const dates = ref([])
const selectedDate = ref('')
const files = ref([])
const listLoading = ref(false)

const loadConfig = async () => {
  configLoading.value = true
  try {
    const res = await getPasswordAuditConfig()
    logEnabled.value = !!res.enabled
  } finally {
    configLoading.value = false
  }
}

const handleToggle = () => {
  const target = !logEnabled.value
  configSaving.value = true
  return setPasswordAuditConfig({ enabled: target })
    .then(res => {
      ElMessage.success(res.message || '已保存')
      return true
    })
    .catch(() => false)
    .finally(() => {
      configSaving.value = false
    })
}

const loadDates = async () => {
  const res = await getPasswordAuditDates()
  dates.value = res.dates || []
  if (!selectedDate.value && dates.value.length) {
    selectedDate.value = dates.value[0]
  }
}

const loadFiles = async () => {
  if (!selectedDate.value) {
    files.value = []
    return
  }
  listLoading.value = true
  try {
    const res = await getPasswordAuditFiles(selectedDate.value)
    files.value = res.files || []
  } finally {
    listLoading.value = false
  }
}

const refreshAll = async () => {
  listLoading.value = true
  try {
    await loadDates()
    await loadFiles()
  } finally {
    listLoading.value = false
  }
}

const handleDownload = async (fileName) => {
  try {
    const blob = await downloadPasswordAuditFile(selectedDate.value, fileName)
    const url = URL.createObjectURL(new Blob([blob], { type: 'text/plain' }))
    const a = document.createElement('a')
    a.href = url
    a.download = `${selectedDate.value}_${fileName}`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('下载失败')
  }
}

const handleDeleteDate = () => {
  ElMessageBox.confirm(`确定删除 ${selectedDate.value} 整天的全部密码变更记录？`, '提示', { type: 'warning' })
    .then(async () => {
      await deletePasswordAudit(selectedDate.value)
      ElMessage.success('已删除')
      selectedDate.value = ''
      refreshAll()
    })
    .catch(() => {})
}

const formatSize = (bytes) => {
  if (bytes == null) return '-'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

const formatTime = (ms) => {
  if (!ms) return '-'
  return new Date(ms).toLocaleString()
}

onMounted(() => {
  loadConfig()
  refreshAll()
})
</script>

<style scoped lang="scss">
.pwd-audit-logs {
  .card-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .tip-alert {
    margin-bottom: 16px;
  }
  .switch-row {
    padding: 8px 4px 4px;
  }
  .list-card {
    margin-top: 16px;
  }
}
</style>
