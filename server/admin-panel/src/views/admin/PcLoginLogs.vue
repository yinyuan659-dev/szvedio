<template>
  <div class="pc-login-logs">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>PC登录日志开关</span>
          <el-button :loading="configLoading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon title="说明" class="tip-alert">
        <div>打开后，<b>每次 PC（控制端）登录</b>都会由服务器记录完整验证流程，用于排查「登录密码不正确」等问题。</div>
        <div>· 记录内容：前端传来的<b>账号 / 密码 / PC设备号</b> + 服务器逐步验证过程（账号是否存在 → 密码是否匹配 → 账号类型 → 选择设备）+ 最终结果。</div>
        <div>· 密码不匹配时，日志会同时打印<b>数据库明文密码</b>与<b>前端传来密码</b>，一眼看出到底哪不一样。</div>
        <div>· 日志按<b>日期</b>分文件（pc-login.log），可直接下载。</div>
        <div style="color:#e6a23c;">⚠️ 日志含明文密码，仅供排查用，排查完请关闭并删除。单文件上限 50MB。</div>
      </el-alert>

      <div class="switch-row" v-loading="configLoading">
        <el-switch
          v-model="logEnabled"
          size="large"
          active-text="记录中（每次PC登录都会写日志）"
          inactive-text="已关闭"
          :loading="configSaving"
          :before-change="handleToggle"
        />
      </div>
    </el-card>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <span>PC主进程登录强制版本号</span>
          <el-button :loading="verLoading" size="small" @click="loadVersionConfig">刷新</el-button>
        </div>
      </template>

      <el-alert type="warning" :closable="false" show-icon title="说明" class="tip-alert">
        <div><b>默认关闭</b>：PC 端不带版本号也能登录（兼容旧版本）。</div>
        <div><b>开启后</b>：PC <b>主进程</b>登录必须携带版本号，旧版本（不带版本号）会被拒绝并提示「请更新到最新版本」。</div>
        <div>· <b>子进程 zjc_worker 始终豁免</b>，不受此开关影响。</div>
        <div style="color:#e6a23c;">⚠️ 开启前请确认已发布带版本号的新客户端，否则所有旧版本 PC 都将无法登录。</div>
      </el-alert>

      <div class="switch-row" v-loading="verLoading">
        <el-switch
          v-model="versionRequired"
          size="large"
          active-text="已开启（旧版本必须更新才能登录）"
          inactive-text="已关闭（不带版本号也可登录）"
          :loading="verSaving"
          :before-change="handleVersionToggle"
        />
      </div>

      <div class="url-row" v-loading="verLoading">
        <div class="url-label">exe 下载地址（拦截时弹给客户端，点击用浏览器下载）：</div>
        <div class="url-input">
          <el-input
            v-model="updateUrl"
            placeholder="http://dl.jinfenghuang.vip/updatesoft/Phoenix_Setup_8.2.2.exe"
            clearable
          />
          <el-button type="primary" :loading="urlSaving" @click="handleSaveUrl">保存地址</el-button>
        </div>
        <div class="url-hint">发布新版本后，把这里改成新版安装包地址（如 Phoenix_Setup_8.2.3.exe）。</div>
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

      <el-empty v-if="!files.length && !listLoading" description="该日期暂无PC登录日志（先打开开关并让PC端登录一次）" />

      <el-table v-else :data="files" v-loading="listLoading" border>
        <el-table-column label="日志文件（点击下载）" min-width="360">
          <template #default="{ row }">
            <el-button
              size="small"
              type="primary"
              plain
              @click="handleDownload(row.name)"
            >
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
  getPcLoginLogConfig, setPcLoginLogConfig,
  getPcLoginLogDates, getPcLoginLogFiles,
  downloadPcLoginLogFile, deletePcLoginLog,
  getPcLoginVersionConfig, setPcLoginVersionConfig, setPcLoginUpdateUrl
} from '@/api/admin'

const configLoading = ref(false)
const configSaving = ref(false)
const logEnabled = ref(false)

const verLoading = ref(false)
const verSaving = ref(false)
const versionRequired = ref(false)
const updateUrl = ref('')
const urlSaving = ref(false)

const dates = ref([])
const selectedDate = ref('')
const files = ref([])
const listLoading = ref(false)

const loadConfig = async () => {
  configLoading.value = true
  try {
    const res = await getPcLoginLogConfig()
    logEnabled.value = !!res.enabled
  } finally {
    configLoading.value = false
  }
}

// el-switch before-change：返回 Promise，成功才切换
const handleToggle = () => {
  const target = !logEnabled.value
  configSaving.value = true
  return setPcLoginLogConfig({ enabled: target })
    .then(res => {
      ElMessage.success(res.message || '已保存')
      return true
    })
    .finally(() => {
      configSaving.value = false
    })
}

const loadVersionConfig = async () => {
  verLoading.value = true
  try {
    const res = await getPcLoginVersionConfig()
    versionRequired.value = !!res.enabled
    updateUrl.value = res.updateUrl || ''
  } finally {
    verLoading.value = false
  }
}

const handleSaveUrl = async () => {
  const url = (updateUrl.value || '').trim()
  if (!url) {
    ElMessage.warning('下载地址不能为空')
    return
  }
  urlSaving.value = true
  try {
    const res = await setPcLoginUpdateUrl({ url })
    updateUrl.value = res.updateUrl || url
    ElMessage.success(res.message || '下载地址已保存')
  } catch (e) {
    ElMessage.error('保存失败')
  } finally {
    urlSaving.value = false
  }
}

// el-switch before-change：返回 Promise，成功才切换
const handleVersionToggle = () => {
  const target = !versionRequired.value
  verSaving.value = true
  return setPcLoginVersionConfig({ enabled: target })
    .then(res => {
      ElMessage.success(res.message || '已保存')
      return true
    })
    .catch(() => false)
    .finally(() => {
      verSaving.value = false
    })
}

const loadDates = async () => {
  const res = await getPcLoginLogDates()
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
    const res = await getPcLoginLogFiles(selectedDate.value)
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
    const blob = await downloadPcLoginLogFile(selectedDate.value, fileName)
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
  ElMessageBox.confirm(`确定删除 ${selectedDate.value} 整天的全部PC登录日志？`, '提示', { type: 'warning' })
    .then(async () => {
      await deletePcLoginLog(selectedDate.value)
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
  loadVersionConfig()
  refreshAll()
})
</script>

<style scoped lang="scss">
.pc-login-logs {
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
  .url-row {
    padding: 12px 4px 4px;
    border-top: 1px solid #f0f0f0;
    margin-top: 12px;
    .url-label {
      font-size: 13px;
      color: #606266;
      margin-bottom: 8px;
    }
    .url-input {
      display: flex;
      gap: 8px;
      align-items: center;
    }
    .url-hint {
      font-size: 12px;
      color: #909399;
      margin-top: 6px;
    }
  }
  .list-card {
    margin-top: 16px;
  }
}
</style>
