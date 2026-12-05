<template>
  <div class="srt-logs">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>SRT日志上报开关（SRT直推：手机推流端 + PC 拉流端）</span>
          <el-button :loading="configLoading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>打开后：Android 推流时上报 SRT直推引擎日志（每秒统计：采集 / 编码 / SRT 发送 / RTT / 丢包 / 峰值控制、曝光、重连），
          PC 用 SRT直拉播放时上报拉流日志（每秒统计 + 端到端延迟分段 [e2e]、重连、首帧）。关闭后两端 1 分钟内停止上报。</div>
        <div>· 前缀：<el-tag size="small">Android-srt</el-tag><el-tag size="small" type="success">pc-srt</el-tag>，
          同一路流的手机和 PC 日志在<b>同一行（同一个推流ID）</b>，对着时间轴看。</div>
        <div style="color:#e6a23c;">⚠️ 排查用，长期打开会占服务器磁盘（单文件上限 50MB），排查完请关闭并清理。</div>
      </el-alert>

      <div class="switch-row" v-loading="configLoading">
        <el-switch
          v-model="logEnabled"
          size="large"
          active-text="上报中"
          inactive-text="已关闭（不上报）"
          :loading="configSaving"
          :before-change="handleToggle"
        />
      </div>
    </el-card>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <span>日志浏览（按推流分目录，最新在上）</span>
          <div>
            <el-select v-model="selectedDate" placeholder="选择日期" size="small" style="width: 160px; margin-right: 8px;" @change="loadStreams">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-button :loading="listLoading" size="small" @click="refreshAll">刷新</el-button>
            <el-button v-if="selectedDate" type="danger" size="small" plain @click="handleDeleteDate">删除整天</el-button>
          </div>
        </div>
      </template>

      <el-empty v-if="!streams.length && !listLoading" description="该日期暂无SRT日志（先打开上报开关，再推流/拉流复现问题）" />

      <el-table v-else :data="streams" v-loading="listLoading" row-key="streamId" border>
        <el-table-column label="推流账号" prop="account" width="140" show-overflow-tooltip />
        <el-table-column label="推流ID" prop="streamId" min-width="220" show-overflow-tooltip />
        <el-table-column label="最近写入" width="170">
          <template #default="{ row }">{{ formatTime(row.modifiedAt) }}</template>
        </el-table-column>
        <el-table-column label="日志文件" min-width="460">
          <template #default="{ row }">
            <div v-for="f in row.files" :key="f.name" class="file-row">
              <el-tag size="small" :type="f.name.startsWith('pc') ? 'success' : ''">{{ f.name }}</el-tag>
              <span class="file-size">{{ formatSize(f.size) }}</span>
              <el-button size="small" type="primary" plain @click="handleView(row.streamId, f.name)">查看</el-button>
              <el-button size="small" plain @click="handleDownload(row.streamId, f.name)">下载</el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button size="small" type="danger" plain @click="handleDeleteStream(row.streamId)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="viewer.visible" :title="viewer.title" width="80%" top="4vh" destroy-on-close>
      <div class="viewer-bar">
        <span>显示文件末尾</span>
        <el-select v-model="viewer.kb" size="small" style="width: 110px;" @change="reloadView">
          <el-option :value="64" label="64 KB" />
          <el-option :value="256" label="256 KB" />
          <el-option :value="1024" label="1 MB" />
          <el-option :value="2048" label="2 MB" />
        </el-select>
        <el-input v-model="viewer.filter" size="small" clearable placeholder="只看包含该文字的行（如 e2e、重连、峰值、曝光）" style="width: 320px;" />
        <el-checkbox v-model="viewer.auto" @change="toggleAuto">每 5 秒自动刷新</el-checkbox>
        <el-button size="small" :loading="viewer.loading" @click="reloadView">刷新</el-button>
      </div>
      <pre class="viewer-pre" v-loading="viewer.loading">{{ filteredContent }}</pre>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getSrtLogConfig, setSrtLogConfig,
  getSrtLogDates, getSrtLogStreams,
  downloadSrtLogFile, tailSrtLogFile, deleteSrtLog
} from '@/api/admin'

const configLoading = ref(false)
const configSaving = ref(false)
const logEnabled = ref(false)

const dates = ref([])
const selectedDate = ref('')
const streams = ref([])
const listLoading = ref(false)

const viewer = reactive({
  visible: false, title: '', streamId: '', file: '',
  kb: 256, content: '', filter: '', loading: false, auto: false, timer: null
})

const filteredContent = computed(() => {
  const f = (viewer.filter || '').trim()
  if (!f) return viewer.content
  return viewer.content.split('\n').filter(l => l.includes(f) || l.startsWith('===== [server-recv')).join('\n')
})

const loadConfig = async () => {
  configLoading.value = true
  try {
    const res = await getSrtLogConfig()
    logEnabled.value = !!res.enabled
  } finally {
    configLoading.value = false
  }
}

const handleToggle = () => {
  const target = !logEnabled.value
  configSaving.value = true
  return setSrtLogConfig({ enabled: target })
    .then(res => {
      ElMessage.success(res.message || '已保存')
      return true
    })
    .finally(() => {
      configSaving.value = false
    })
}

const loadDates = async () => {
  const res = await getSrtLogDates()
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
    const res = await getSrtLogStreams(selectedDate.value)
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

const reloadView = async () => {
  if (!viewer.visible) return
  viewer.loading = true
  try {
    const res = await tailSrtLogFile(selectedDate.value, viewer.streamId, viewer.file, viewer.kb)
    viewer.content = res.content || ''
  } catch (e) {
    ElMessage.error('读取失败')
  } finally {
    viewer.loading = false
  }
}

const stopAuto = () => {
  if (viewer.timer) {
    clearInterval(viewer.timer)
    viewer.timer = null
  }
}

const toggleAuto = (on) => {
  stopAuto()
  if (on) viewer.timer = setInterval(reloadView, 5000)
}

const handleView = (streamId, fileName) => {
  viewer.streamId = streamId
  viewer.file = fileName
  viewer.title = `${selectedDate.value} / ${streamId} / ${fileName}`
  viewer.content = ''
  viewer.visible = true
  reloadView()
}

const handleDownload = async (streamId, fileName) => {
  try {
    const blob = await downloadSrtLogFile(selectedDate.value, streamId, fileName)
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
  ElMessageBox.confirm(`确定删除 ${streamId} 在 ${selectedDate.value} 的全部SRT日志？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteSrtLog(selectedDate.value, streamId)
      ElMessage.success('已删除')
      refreshAll()
    })
    .catch(() => {})
}

const handleDeleteDate = () => {
  ElMessageBox.confirm(`确定删除 ${selectedDate.value} 整天的全部SRT日志？`, '提示', { type: 'warning' })
    .then(async () => {
      await deleteSrtLog(selectedDate.value)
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
  const d = new Date(ms)
  const p = (n) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

onMounted(() => {
  loadConfig()
  refreshAll()
})

onBeforeUnmount(stopAuto)
</script>

<style scoped lang="scss">
.srt-logs {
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
  .file-row {
    display: flex;
    align-items: center;
    gap: 8px;
    margin: 3px 0;
  }
  .file-size {
    color: #909399;
    min-width: 70px;
  }
  .viewer-bar {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 8px;
    flex-wrap: wrap;
  }
  .viewer-pre {
    height: 72vh;
    overflow: auto;
    background: #1e1e1e;
    color: #d4d4d4;
    font-family: Consolas, 'Courier New', monospace;
    font-size: 12px;
    line-height: 1.45;
    padding: 10px;
    margin: 0;
    white-space: pre-wrap;
    word-break: break-all;
  }
}
</style>
