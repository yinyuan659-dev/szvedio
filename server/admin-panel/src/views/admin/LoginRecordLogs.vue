<template>
  <div class="login-record-logs">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>Android 登录记录（排查「设备id 在变化」）</span>
          <el-button :loading="listLoading" size="small" @click="refreshAll">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>Android 端<b>每次登录</b>都会在本地累积记录一行：<b>登录时间 / 机型 / 账号 / 设备id / rawAndroidId / installId / restricted</b>。</div>
        <div>用户在<b>登录页点「设备id 下方空白处」</b>即把整份本地记录上传到这里（无需开关，随时可传）。</div>
        <div>· 日志前缀：<el-tag size="small">Android-login</el-tag>，按 <b>账号_设备id</b> 分目录，每次上传一个带时间戳的新文件。</div>
        <div>· 排查要点：<b>restricted=true</b> 或 <b>rawAndroidId 全零/变化</b> → 该机 ANDROID_ID 被系统限制，设备id 落到会变的回退随机号。</div>
        <div style="color:#e6a23c;">⚠️ 排查完请删除，避免占服务器磁盘。</div>
      </el-alert>
    </el-card>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <span>日志浏览 / 下载（按 账号_设备id 分流）</span>
          <div>
            <el-select v-model="selectedDate" placeholder="选择日期" size="small" style="width: 160px; margin-right: 8px;" @change="loadStreams">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-button :loading="listLoading" size="small" @click="refreshAll">刷新</el-button>
            <el-button v-if="selectedDate" type="danger" size="small" plain @click="handleDeleteDate">删除整天</el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="!streams.length && !listLoading" description="该日期暂无登录记录（让用户在登录页点设备id下方空白处上传一次）" />

      <el-table v-else :data="streams" v-loading="listLoading" row-key="streamId" border>
        <el-table-column label="账号_设备id" prop="streamId" min-width="260" show-overflow-tooltip />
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
  getLoginLogDates, getLoginLogStreams,
  downloadLoginLogFile, deleteLoginLog
} from '@/api/admin'

const dates = ref([])
const selectedDate = ref('')
const streams = ref([])
const listLoading = ref(false)

const loadDates = async () => {
  const res = await getLoginLogDates()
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
    const res = await getLoginLogStreams(selectedDate.value)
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
    const blob = await downloadLoginLogFile(selectedDate.value, streamId, fileName)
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
  ElMessageBox.confirm(`确定删除 ${streamId} 在 ${selectedDate.value} 的全部登录记录？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteLoginLog(selectedDate.value, streamId)
      ElMessage.success('已删除')
      refreshAll()
    })
    .catch(() => {})
}

const handleDeleteDate = () => {
  ElMessageBox.confirm(`确定删除 ${selectedDate.value} 整天的全部登录记录？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteLoginLog(selectedDate.value)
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
  refreshAll()
})
</script>

<style scoped lang="scss">
.login-record-logs {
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
  .list-card {
    margin-top: 16px;
  }
  .file-btn {
    margin: 2px 6px 2px 0;
  }
}
</style>
