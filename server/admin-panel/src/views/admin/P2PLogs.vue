<template>
  <div class="p2p-logs">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>P2P日志上报开关</span>
          <el-button :loading="configLoading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>打开后，各端在推流/拉流期间把 P2P 诊断日志批量上报到服务器，按<b>推流ID</b>分目录存放。</div>
        <div>· 日志前缀：<el-tag size="small">Android-p2p</el-tag> <el-tag size="small">ios-p2p</el-tag> <el-tag size="small">pc-gstream-p2p</el-tag> <el-tag size="small">pc-web-p2p</el-tag> <el-tag size="small">zj-p2p</el-tag>（中继服务器）</div>
        <div>· H265 会话日志自动带 <el-tag size="small" type="warning">-h265</el-tag> 后缀（如 ios-p2p-h265），与 H264 分文件，可分别下载对比卡顿。</div>
        <div>· 关闭后各端在 1 分钟内自动停止上报（客户端每 60s 复查一次开关）。</div>
        <div style="color:#e6a23c;">⚠️ 日志排查用，长期打开会占用服务器磁盘（单文件上限 50MB），排查完请关闭并清理。</div>
      </el-alert>

      <div class="switch-row" v-loading="configLoading">
        <el-switch
          v-model="logEnabled"
          size="large"
          active-text="上报中（各端正在上报P2P日志）"
          inactive-text="已关闭"
          :loading="configSaving"
          :before-change="handleToggle"
        />
      </div>
    </el-card>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <span>日志浏览 / 下载（按推流ID分流）</span>
          <div>
            <el-select v-model="selectedDate" placeholder="选择日期" size="small" style="width: 160px; margin-right: 8px;" @change="loadStreams">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-button :loading="listLoading" size="small" @click="refreshAll">刷新</el-button>
            <el-button v-if="selectedDate" type="danger" size="small" plain @click="handleDeleteDate">删除整天</el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="!streams.length && !listLoading" description="该日期暂无P2P日志（先打开上报开关并复现问题）" />

      <el-table v-else :data="streams" v-loading="listLoading" row-key="streamId" border>
        <el-table-column label="推流ID" prop="streamId" min-width="220" show-overflow-tooltip />
        <el-table-column label="日志文件（点击下载）" min-width="420">
          <template #default="{ row }">
            <el-button
              v-for="f in row.files"
              :key="f.name"
              size="small"
              type="primary"
              plain
              class="file-btn"
              @click="handleDownload(row.streamId, f.name)"
            >
              {{ f.name }}（{{ formatSize(f.size) }}）
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="总大小" width="110">
          <template #default="{ row }">{{ formatSize(row.totalSize) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button size="small" type="danger" plain @click="handleDeleteStream(row.streamId)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getP2PLogConfig, setP2PLogConfig,
  getP2PLogDates, getP2PLogStreams,
  downloadP2PLogFile, deleteP2PLog
} from '@/api/admin'

const configLoading = ref(false)
const configSaving = ref(false)
const logEnabled = ref(false)

const dates = ref([])
const selectedDate = ref('')
const streams = ref([])
const listLoading = ref(false)

const loadConfig = async () => {
  configLoading.value = true
  try {
    const res = await getP2PLogConfig()
    logEnabled.value = !!res.enabled
  } finally {
    configLoading.value = false
  }
}

// el-switch before-change：返回 Promise，成功才切换
const handleToggle = () => {
  const target = !logEnabled.value
  configSaving.value = true
  return setP2PLogConfig({ enabled: target })
    .then(res => {
      ElMessage.success(res.message || '已保存')
      return true
    })
    .finally(() => {
      configSaving.value = false
    })
}

const loadDates = async () => {
  const res = await getP2PLogDates()
  dates.value = res.dates || []
  if (!selectedDate.value && dates.value.length) {
    selectedDate.value = dates.value[0]
  }
}

const loadStreams = async () => {
  if (!selectedDate.value) {
    streams.value = []
    return
  }
  listLoading.value = true
  try {
    const res = await getP2PLogStreams(selectedDate.value)
    streams.value = res.streams || []
  } finally {
    listLoading.value = false
  }
}

const refreshAll = async () => {
  listLoading.value = true
  try {
    await loadDates()
    await loadStreams()
  } finally {
    listLoading.value = false
  }
}

const handleDownload = async (streamId, fileName) => {
  try {
    const blob = await downloadP2PLogFile(selectedDate.value, streamId, fileName)
    const url = URL.createObjectURL(new Blob([blob], { type: 'text/plain' }))
    const a = document.createElement('a')
    a.href = url
    a.download = `${selectedDate.value}_${streamId}_${fileName}`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('下载失败')
  }
}

const handleDeleteStream = (streamId) => {
  ElMessageBox.confirm(`确定删除推流 ${streamId} 在 ${selectedDate.value} 的全部日志？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteP2PLog(selectedDate.value, streamId)
      ElMessage.success('已删除')
      refreshAll()
    })
    .catch(() => {})
}

const handleDeleteDate = () => {
  ElMessageBox.confirm(`确定删除 ${selectedDate.value} 整天的全部P2P日志？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteP2PLog(selectedDate.value)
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

onMounted(() => {
  loadConfig()
  refreshAll()
})
</script>

<style scoped lang="scss">
.p2p-logs {
  .card-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .tip-alert {
    margin-bottom: 16px;
    :deep(.el-tag) {
      margin-right: 4px;
    }
  }
  .switch-row {
    padding: 8px 4px 4px;
  }
  .list-card {
    margin-top: 16px;
  }
  .file-btn {
    margin: 2px 6px 2px 0;
  }
}
</style>
