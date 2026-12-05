<template>
  <div class="page-container">
    <div class="page-header">
      <h2>我的移机码</h2>
      <el-button type="primary" @click="showGenerateDialog">
        <el-icon><Plus /></el-icon>
        生成移机码
      </el-button>
    </div>
    
    <el-card>
      <el-table :data="codes" v-loading="loading" stripe>
        <el-table-column prop="code" label="移机码" width="200">
          <template #default="{ row }">
            <el-tooltip content="点击复制" placement="top">
              <span class="code-text" @click="copyCode(row.code)">{{ row.code }}</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">
              {{ getStatusName(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="expireAt" label="过期时间" width="180">
          <template #default="{ row }">
            {{ formatDate(row.expireAt) }}
          </template>
        </el-table-column>
        <el-table-column prop="usedAt" label="使用时间" width="180">
          <template #default="{ row }">
            {{ row.usedAt ? formatDate(row.usedAt) : '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="180">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
      </el-table>
      
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="loadCodes"
        @current-change="loadCodes"
      />
    </el-card>
    
    <!-- 生成移机码对话框 -->
    <el-dialog v-model="generateVisible" title="生成移机码" width="400px">
      <el-form :model="generateForm" label-width="100px">
        <el-form-item label="生成数量">
          <el-input-number v-model="generateForm.count" :min="1" :max="100" />
        </el-form-item>
        <el-form-item label="当前配额">
          <span class="quota-info">移机配额: {{ quota.transfer }} 个</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="generateVisible = false">取消</el-button>
        <el-button type="primary" @click="handleGenerate" :loading="generating">
          确定生成
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 生成结果对话框 -->
    <el-dialog v-model="resultVisible" title="生成成功" width="500px">
      <div class="result-content">
        <p>成功生成 {{ generatedCodes.length }} 个移机码：</p>
        <div class="codes-list">
          <div v-for="code in generatedCodes" :key="code" class="code-item">
            <span>{{ code }}</span>
            <el-button size="small" @click="copyCode(code)">复制</el-button>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="copyAllCodes">复制全部</el-button>
        <el-button type="primary" @click="resultVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { getMyTransferCodes, generateTransferCodes, getMyQuota } from '@/api/agent'
import { ElMessage } from 'element-plus'

const loading = ref(false)
const codes = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const generateVisible = ref(false)
const generating = ref(false)
const generateForm = reactive({ count: 1 })
const quota = reactive({ transfer: 0 })

const resultVisible = ref(false)
const generatedCodes = ref([])

const loadCodes = async () => {
  loading.value = true
  try {
    const res = await getMyTransferCodes({
      page: currentPage.value - 1,
      size: pageSize.value
    })
    codes.value = res.content || []
    total.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const loadQuota = async () => {
  try {
    const res = await getMyQuota()
    quota.transfer = res.quotaTransfer || 0
  } catch (e) {
    console.error(e)
  }
}

const showGenerateDialog = () => {
  loadQuota()
  generateForm.count = 1
  generateVisible.value = true
}

const handleGenerate = async () => {
  if (generateForm.count > quota.transfer) {
    ElMessage.error('移机配额不足')
    return
  }
  
  generating.value = true
  try {
    const res = await generateTransferCodes({ count: generateForm.count })
    generatedCodes.value = res.codes || []
    generateVisible.value = false
    resultVisible.value = true
    loadCodes()
    loadQuota()
    ElMessage.success(`成功生成 ${res.count} 个移机码`)
  } catch (e) {
    console.error(e)
  } finally {
    generating.value = false
  }
}

const copyCode = (code) => {
  navigator.clipboard.writeText(code)
  ElMessage.success('已复制')
}

const copyAllCodes = () => {
  navigator.clipboard.writeText(generatedCodes.value.join('\n'))
  ElMessage.success('已复制全部')
}

const getStatusType = (status) => {
  const types = { 0: 'success', 1: 'info', 2: 'danger' }
  return types[status] || 'info'
}

const getStatusName = (status) => {
  const names = { 0: '未使用', 1: '已使用', 2: '已过期' }
  return names[status] || '未知'
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadCodes()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  
  h2 {
    margin: 0;
  }
}

.code-text {
  font-family: monospace;
  cursor: pointer;
  color: #409eff;
  
  &:hover {
    text-decoration: underline;
  }
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.quota-info {
  color: #e6a23c;
  font-weight: bold;
}

.result-content {
  .codes-list {
    max-height: 300px;
    overflow-y: auto;
    
    .code-item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 8px 12px;
      background: #f5f7fa;
      border-radius: 4px;
      margin-bottom: 8px;
      font-family: monospace;
    }
  }
}
</style>

