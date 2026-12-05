<template>
  <div class="page-container">
    <h2 class="page-title">进程名称管理</h2>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 20px;"
    >
      <template #title>
        说明
      </template>
      此处配置的进程名称列表将在 PC 端登录时随登录响应一并返回（字段 <code>processNames</code>）。
    </el-alert>

    <!-- 操作区 -->
    <el-row :gutter="20" style="margin-bottom: 16px;">
      <el-col :span="12">
        <el-button type="primary" @click="showAddDialog">
          <el-icon><Plus /></el-icon>新增进程
        </el-button>
        <el-button @click="showBatchDialog">
          <el-icon><DocumentAdd /></el-icon>批量新增
        </el-button>
      </el-col>
      <el-col :span="12" style="text-align: right;">
        <el-button @click="loadList" :loading="loading">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
      </el-col>
    </el-row>

    <!-- 列表 -->
    <el-table :data="list" v-loading="loading" stripe border style="width: 100%;">
      <el-table-column label="ID" prop="id" width="80" />
      <el-table-column label="进程名称" prop="name" min-width="200">
        <template #default="{ row }">
          <span style="font-family: monospace; font-weight: 600;">{{ row.name }}</span>
        </template>
      </el-table-column>
      <el-table-column label="备注" prop="remark" min-width="200">
        <template #default="{ row }">
          <span v-if="row.remark">{{ row.remark }}</span>
          <span v-else style="color: #c0c4cc;">-</span>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" prop="createdAt" width="180" />
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button size="small" @click="showEditDialog(row)">编辑</el-button>
          <el-popconfirm
            title="确定删除该进程名称？"
            confirm-button-text="删除"
            cancel-button-text="取消"
            @confirm="handleDelete(row)"
          >
            <template #reference>
              <el-button size="small" type="danger">删除</el-button>
            </template>
          </el-popconfirm>
        </template>
      </el-table-column>
    </el-table>

    <div style="margin-top: 12px; color: #909399; font-size: 13px;">
      共 <strong>{{ list.length }}</strong> 条进程名称
    </div>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog
      v-model="formVisible"
      :title="isEdit ? '编辑进程名称' : '新增进程名称'"
      width="450px"
      destroy-on-close
    >
      <el-form :model="form" label-width="90px">
        <el-form-item label="进程名称" required>
          <el-input v-model="form.name" placeholder="如 chrome.exe" clearable />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="可选备注说明" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量新增弹窗 -->
    <el-dialog v-model="batchVisible" title="批量新增进程名称" width="500px" destroy-on-close>
      <el-form label-width="0">
        <el-form-item>
          <el-input
            v-model="batchText"
            type="textarea"
            :rows="8"
            placeholder="每行一个进程名称，例如：&#10;chrome.exe&#10;notepad.exe&#10;explorer.exe"
          />
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" style="margin-top: -8px;">
        每行一个进程名称，已存在的名称将自动跳过。
      </el-alert>
      <template #footer>
        <el-button @click="batchVisible = false">取消</el-button>
        <el-button type="primary" @click="handleBatchSave" :loading="saving">批量新增</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getProcessNames,
  createProcessName,
  updateProcessName,
  deleteProcessName,
  batchCreateProcessNames
} from '@/api/processName'

const loading = ref(false)
const saving = ref(false)
const list = ref([])

// 新增 / 编辑
const formVisible = ref(false)
const isEdit = ref(false)
const editId = ref(null)
const form = ref({ name: '', remark: '' })

// 批量新增
const batchVisible = ref(false)
const batchText = ref('')

const loadList = async () => {
  loading.value = true
  try {
    const res = await getProcessNames()
    list.value = res || []
  } catch (e) {
    ElMessage.error('加载失败: ' + (e.response?.data?.error || e.message))
  } finally {
    loading.value = false
  }
}

const showAddDialog = () => {
  isEdit.value = false
  editId.value = null
  form.value = { name: '', remark: '' }
  formVisible.value = true
}

const showEditDialog = (row) => {
  isEdit.value = true
  editId.value = row.id
  form.value = { name: row.name, remark: row.remark || '' }
  formVisible.value = true
}

const showBatchDialog = () => {
  batchText.value = ''
  batchVisible.value = true
}

const handleSave = async () => {
  if (!form.value.name.trim()) {
    return ElMessage.warning('进程名称不能为空')
  }
  saving.value = true
  try {
    if (isEdit.value) {
      await updateProcessName(editId.value, form.value)
      ElMessage.success('修改成功')
    } else {
      await createProcessName(form.value)
      ElMessage.success('新增成功')
    }
    formVisible.value = false
    await loadList()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || e.message)
  } finally {
    saving.value = false
  }
}

const handleBatchSave = async () => {
  const names = batchText.value
    .split('\n')
    .map(s => s.trim())
    .filter(s => s.length > 0)

  if (names.length === 0) {
    return ElMessage.warning('请输入至少一个进程名称')
  }

  saving.value = true
  try {
    const res = await batchCreateProcessNames({ names })
    ElMessage.success(`批量新增完成：新增 ${res.addedCount} 条，跳过 ${res.skippedCount} 条`)
    batchVisible.value = false
    await loadList()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || e.message)
  } finally {
    saving.value = false
  }
}

const handleDelete = async (row) => {
  try {
    await deleteProcessName(row.id)
    ElMessage.success('删除成功')
    await loadList()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || e.message)
  }
}

onMounted(() => {
  loadList()
})
</script>

<style scoped>
.page-container {
  padding: 20px;
  background: #fff;
  border-radius: 8px;
}

.page-title {
  margin: 0 0 20px 0;
  font-size: 20px;
  font-weight: 600;
}
</style>
