<template>
  <div class="log-files-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>📁 日志文件（客户手动上传，替代微信传文件）</span>
          <div class="header-actions">
            <el-select v-model="selectedDate" placeholder="选择日期" style="width: 150px" @change="loadFiles">
              <el-option v-for="d in dates" :key="d" :label="d" :value="d" />
            </el-select>
            <el-button @click="loadDates">刷新</el-button>
            <el-button type="primary" @click="uploadDialogVisible = true">上传文件</el-button>
            <el-button type="success" plain @click="copyUploadLink">复制客户上传链接</el-button>
          </div>
        </div>
      </template>

      <el-alert
        type="info" :closable="false" style="margin-bottom: 14px"
        title="把「客户上传链接」发给客户，客户浏览器打开即可直接上传日志（免登录），传完这里刷新就能看到并下载。" />

      <el-table :data="files" v-loading="loading" stripe>
        <el-table-column label="上传时间" width="170">
          <template #default="{ row }">{{ formatTime(row.uploadedAt) }}</template>
        </el-table-column>
        <el-table-column prop="originalName" label="文件名" min-width="200" show-overflow-tooltip />
        <el-table-column prop="note" label="备注" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.note">{{ row.note }}</span>
            <span v-else style="color:#bbb">-</span>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column prop="ip" label="来源IP" width="140" />
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click="handleDownload(row)">下载</el-button>
            <el-button type="danger" link @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="该日期暂无上传的日志文件" />
        </template>
      </el-table>
    </el-card>

    <!-- 上传弹窗（总后台侧也可上传） -->
    <el-dialog v-model="uploadDialogVisible" title="上传日志文件" width="440px">
      <input ref="fileInputRef" type="file" accept=".txt,.log,.zip,.rar,.7z,.gz,.json,.xml"
             style="display:none" @change="onFilePicked" />
      <div class="pick-area" @click="fileInputRef?.click()">
        <span v-if="pickedFile">✔ {{ pickedFile.name }} ({{ formatSize(pickedFile.size) }})</span>
        <span v-else style="color:#888">点击选择文件（txt/log/zip等，最大200MB）</span>
      </div>
      <el-input v-model="uploadNote" type="textarea" :rows="2" maxlength="500"
                placeholder="备注(选填)：客户名/问题描述" style="margin-top:12px" />
      <template #footer>
        <el-button @click="uploadDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" :disabled="!pickedFile" @click="handleUpload">上传</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getLogFileDates, listLogFiles, downloadLogFile, deleteLogFile, uploadLogFile } from '@/api/admin'

const UPLOAD_PAGE_URL = 'https://api.jinfenghuang.vip/logupload.html'

const dates = ref([])
const selectedDate = ref('')
const files = ref([])
const loading = ref(false)

const uploadDialogVisible = ref(false)
const fileInputRef = ref(null)
const pickedFile = ref(null)
const uploadNote = ref('')
const uploading = ref(false)

const loadDates = async () => {
  try {
    const res = await getLogFileDates()
    dates.value = res.dates || []
    if (!selectedDate.value || !dates.value.includes(selectedDate.value)) {
      selectedDate.value = dates.value[0] || ''
    }
    if (selectedDate.value) {
      await loadFiles()
    } else {
      files.value = []
    }
  } catch (e) {
    ElMessage.error('加载日期失败: ' + (e.message || e))
  }
}

const loadFiles = async () => {
  if (!selectedDate.value) return
  loading.value = true
  try {
    const res = await listLogFiles(selectedDate.value)
    files.value = res.files || []
  } catch (e) {
    ElMessage.error('加载文件列表失败: ' + (e.message || e))
  } finally {
    loading.value = false
  }
}

const handleDownload = async (row) => {
  try {
    const blob = await downloadLogFile(selectedDate.value, row.name)
    const url = URL.createObjectURL(new Blob([blob]))
    const a = document.createElement('a')
    a.href = url
    a.download = `${selectedDate.value}_${row.originalName}`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('下载失败: ' + (e.message || e))
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确认删除「${row.originalName}」？`, '删除文件', { type: 'warning' })
  } catch { return }
  try {
    await deleteLogFile(selectedDate.value, row.name)
    ElMessage.success('已删除')
    await loadFiles()
  } catch (e) {
    ElMessage.error('删除失败: ' + (e.message || e))
  }
}

const onFilePicked = (e) => {
  pickedFile.value = e.target.files[0] || null
}

const handleUpload = async () => {
  if (!pickedFile.value) return
  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('file', pickedFile.value)
    fd.append('note', uploadNote.value || '')
    const res = await uploadLogFile(fd)
    if (res.success) {
      ElMessage.success('上传成功')
      uploadDialogVisible.value = false
      pickedFile.value = null
      uploadNote.value = ''
      if (fileInputRef.value) fileInputRef.value.value = ''
      await loadDates()
    } else {
      ElMessage.error(res.error || '上传失败')
    }
  } catch (e) {
    ElMessage.error('上传失败: ' + (e.response?.data?.error || e.message || e))
  } finally {
    uploading.value = false
  }
}

const copyUploadLink = async () => {
  try {
    await navigator.clipboard.writeText(UPLOAD_PAGE_URL)
    ElMessage.success('已复制上传链接，直接发给客户即可')
  } catch {
    // 剪贴板权限受限时降级为弹窗展示
    ElMessageBox.alert(UPLOAD_PAGE_URL, '客户上传链接（手动复制）')
  }
}

const formatSize = (n) => {
  if (n == null) return '-'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
  return (n / 1024 / 1024).toFixed(2) + ' MB'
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
.pick-area {
  border: 1px dashed #b8c6e0;
  border-radius: 8px;
  padding: 22px 12px;
  text-align: center;
  cursor: pointer;
  word-break: break-all;
}
.pick-area:hover {
  border-color: #409eff;
  background: #f4f8ff;
}
</style>
