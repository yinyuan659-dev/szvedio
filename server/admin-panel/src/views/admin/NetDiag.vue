<template>
  <div class="net-diag-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>🩺 网络诊断报告（客户电脑运行 netdiag.exe 自动上传）</span>
          <div class="header-actions">
            <el-select v-model="selectedDate" placeholder="选择日期" style="width: 150px" @change="loadReports">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-input v-model="keyword" placeholder="筛选账号 / 电脑名 / IP" clearable style="width: 200px" />
            <el-button @click="loadDates">刷新</el-button>
            <el-button type="success" plain @click="copyToolLink">复制工具下载链接</el-button>
          </div>
        </div>
      </template>

      <el-alert
        type="info" :closable="false" style="margin-bottom: 14px"
        title="客户电脑「除了 ToDesk 其它软件都没网」时，把工具下载链接发给客户，下载后双击运行（右键以管理员身份运行可一键修复），报告会自动传到这里。" />

      <el-table :data="filtered" v-loading="loading" stripe>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ formatTime(row.uploadedAt) }}</template>
        </el-table-column>
        <el-table-column label="账号" width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.account">{{ row.account }}</span>
            <span v-else style="color:#bbb">未填</span>
          </template>
        </el-table-column>
        <el-table-column prop="pcName" label="电脑名" width="150" show-overflow-tooltip />
        <el-table-column label="发现的问题" min-width="320">
          <template #default="{ row }">
            <span v-if="row.summary" class="summary">{{ row.summary }}</span>
            <span v-else style="color:#67c23a">未发现异常</span>
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="来源IP" width="140" />
        <el-table-column prop="toolVersion" label="工具版本" width="90" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="handleDownload(row)">下载报告</el-button>
            <el-button type="danger" link @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="该日期暂无诊断报告" />
        </template>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getNetDiagDates, listNetDiag, downloadNetDiag, deleteNetDiag } from '@/api/admin'

const TOOL_URL = 'https://dl.jinfenghuang.vip/updatesoft/netdiag.exe'

const dates = ref([])
const selectedDate = ref('')
const reports = ref([])
const loading = ref(false)
const keyword = ref('')

const filtered = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return reports.value
  return reports.value.filter(r =>
    [r.account, r.pcName, r.ip].some(v => String(v || '').toLowerCase().includes(k)))
})

const loadDates = async () => {
  try {
    const res = await getNetDiagDates()
    dates.value = res.dates || []
    if (!selectedDate.value || !dates.value.includes(selectedDate.value)) {
      selectedDate.value = dates.value[0] || ''
    }
    if (selectedDate.value) {
      await loadReports()
    } else {
      reports.value = []
    }
  } catch (e) {
    ElMessage.error('加载日期失败: ' + (e.message || e))
  }
}

const loadReports = async () => {
  if (!selectedDate.value) return
  loading.value = true
  try {
    const res = await listNetDiag(selectedDate.value)
    reports.value = res.reports || []
  } catch (e) {
    ElMessage.error('加载报告列表失败: ' + (e.message || e))
  } finally {
    loading.value = false
  }
}

const handleDownload = async (row) => {
  try {
    const blob = await downloadNetDiag(selectedDate.value, row.name)
    const url = URL.createObjectURL(new Blob([blob], { type: 'text/plain;charset=utf-8' }))
    const a = document.createElement('a')
    a.href = url
    a.download = `网络诊断_${row.account || row.pcName || 'unknown'}_${selectedDate.value}_${row.name}`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('下载失败: ' + (e.message || e))
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确认删除 ${row.account || row.pcName || row.name} 的诊断报告？`, '删除报告', { type: 'warning' })
  } catch { return }
  try {
    await deleteNetDiag(selectedDate.value, row.name)
    ElMessage.success('已删除')
    await loadReports()
  } catch (e) {
    ElMessage.error('删除失败: ' + (e.message || e))
  }
}

const copyToolLink = async () => {
  try {
    await navigator.clipboard.writeText(TOOL_URL)
    ElMessage.success('已复制工具下载链接')
  } catch {
    ElMessageBox.alert(TOOL_URL, '工具下载链接（手动复制）')
  }
}

const formatTime = (ms) => {
  if (!ms) return '-'
  const d = new Date(Number(ms))
  const p = (x) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

onMounted(loadDates)
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.header-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.summary {
  white-space: pre-line;
  color: #e6a23c;
}
</style>
