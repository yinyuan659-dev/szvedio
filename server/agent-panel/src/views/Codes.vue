<template>
  <div class="page-container">
    <div class="page-header">
      <h2>我的激活码</h2>
    </div>
    
    <el-card class="filter-card">
      <SearchBar
        :fields="['keyword', 'status', 'level', 'type', 'sub', 'time']"
        keyword-placeholder="激活码 / 使用者昵称 / 设备号 / 备注"
        :statuses="STATUSES"
        :types="CODE_TYPES"
        type-label="码类型"
        :time-fields="TIME_FIELDS"
        @search="handleSearch"
      />
    </el-card>
    
    <el-card class="table-card">
      <el-table :data="tableData" v-loading="loading" stripe>
        <el-table-column prop="code" label="激活码" width="200">
          <template #default="{ row }">
            <span style="font-family: monospace">{{ row.code }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="level" label="等级" width="100">
          <template #default="{ row }">
            <!-- OTG 等级码 OTG-1~OTG-4（只能在 OTG 专版用），单独显示和主版码区分 -->
            <el-tag v-if="row.codeType === 4" color="#7c3aed" style="color: #fff; border: none;">
              OTG-{{ row.level || 1 }} {{ getLevelName(row.level) }}
            </el-tag>
            <el-tag v-else-if="row.codeType === 6" color="#7c3aed" style="color: #fff; border: none;">
              OTG-{{ row.level || 2 }} 升级码
            </el-tag>
            <el-tag v-else-if="row.codeType === 5" color="#0891b2" style="color: #fff; border: none;">
              SRT码
            </el-tag>
            <el-tag v-else :type="getLevelType(row.level)">
              {{ getLevelName(row.level, row.codeType) }}
            </el-tag>
            <!-- 使用者后来升级了：这张码归到升级后的等级，搜那个等级能搜到 -->
            <div v-if="row.belongLevel && row.belongLevel !== row.level" class="belong">现在{{ getLevelName(row.belongLevel) }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">
              {{ getStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="usedByUsername" label="使用者" width="130">
          <template #default="{ row }">
            {{ row.usedByNickname || row.usedByUsername || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.usedByOwnerRemark || '-' }}</template>
        </el-table-column>
        <el-table-column label="备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.usedByRemark || '-' }}</template>
        </el-table-column>
        <el-table-column prop="usedAt" label="使用时间" width="165">
          <template #default="{ row }">
            {{ formatDate(row.usedAt) }}
          </template>
        </el-table-column>
        <el-table-column prop="expireAt" label="过期时间" width="165">
          <template #default="{ row }">
            {{ formatDate(row.expireAt) }}
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="165">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" @click="showQRCode(row)" :disabled="row.status !== 0">
              二维码
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      
      <div class="pagination-container">
        <el-pagination
          v-model:current-page="pagination.page"
          v-model:page-size="pagination.size"
          :page-sizes="[10, 20, 50, 100]"
          :total="pagination.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="loadData"
          @current-change="loadData"
        />
      </div>
    </el-card>
    
    <!-- 二维码对话框 -->
    <el-dialog v-model="qrVisible" title="激活码二维码" width="350px" class="qr-dialog">
      <div class="qr-container">
        <div class="qr-info">
          <p><strong>激活码：</strong>{{ currentCode?.code }}</p>
          <p><strong>等级：</strong>{{ currentCode?.codeType === 4 ? ('OTG-' + (currentCode?.level || 1) + ' ' + getLevelName(currentCode?.level)) : currentCode?.codeType === 6 ? ('OTG-' + (currentCode?.level || 2) + ' 升级码') : currentCode?.codeType === 5 ? 'SRT码' : getLevelName(currentCode?.level, currentCode?.codeType) }}</p>
          <p><strong>过期时间：</strong>{{ formatDate(currentCode?.expireAt) }}</p>
        </div>
        <div class="qr-code-wrapper">
          <canvas ref="qrCanvas"></canvas>
        </div>
        <div class="qr-tip">
          <el-icon><InfoFilled /></el-icon>
          扫描二维码或复制激活码进行激活
        </div>
        <div class="qr-actions">
          <el-button type="primary" @click="copyCode">
            <el-icon><CopyDocument /></el-icon>
            复制激活码
          </el-button>
          <el-button @click="downloadQR">
            <el-icon><Download /></el-icon>
            下载二维码
          </el-button>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted, nextTick } from 'vue'
import { getMyCodes } from '@/api/agent'
import { ElMessage } from 'element-plus'
import { InfoFilled, CopyDocument, Download } from '@element-plus/icons-vue'
import QRCode from 'qrcode'
import SearchBar from '@/components/SearchBar.vue'
import { CODE_TYPES } from '@/utils/search'

const STATUSES = [{ value: 0, label: '未使用' }, { value: 1, label: '已使用' }, { value: 2, label: '已过期' }]
const TIME_FIELDS = [{ value: 'activated', label: '使用时间' }, { value: 'created', label: '创建时间' }, { value: 'expire', label: '过期时间' }]

const loading = ref(false)
const tableData = ref([])

// 当前生效的搜索条件（SearchBar 点了搜索才更新）
let searchParams = {}

const pagination = reactive({
  page: 1,
  size: 20,
  total: 0
})

// 二维码相关
const qrVisible = ref(false)
const qrCanvas = ref(null)
const currentCode = ref(null)

const getStatusType = (status) => {
  switch (status) {
    case 0: return 'success'
    case 1: return 'info'
    case 2: return 'danger'
    default: return 'info'
  }
}

const getStatusText = (status) => {
  switch (status) {
    case 0: return '未使用'
    case 1: return '已使用'
    case 2: return '已过期'
    default: return '未知'
  }
}

const getLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level, codeType) => {
  if (codeType === 3 && level >= 5) return '原画质日试用'
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '未知'
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getMyCodes({ ...searchParams, page: pagination.page - 1, size: pagination.size })
    tableData.value = res.content || []
    pagination.total = res.totalElements || 0
  } catch (error) {
    console.error(error)   // 提示由 request.js 统一弹
  } finally {
    loading.value = false
  }
}

const handleSearch = (params) => {
  searchParams = params
  pagination.page = 1
  loadData()
}

// 显示二维码
const showQRCode = async (row) => {
  currentCode.value = row
  qrVisible.value = true
  
  await nextTick()
  
  // 生成二维码
  if (qrCanvas.value) {
    try {
      await QRCode.toCanvas(qrCanvas.value, row.code, {
        width: 200,
        margin: 2,
        color: {
          dark: '#000000',
          light: '#ffffff'
        }
      })
    } catch (err) {
      console.error('生成二维码失败:', err)
      ElMessage.error('生成二维码失败')
    }
  }
}

// 复制激活码
const copyCode = async () => {
  try {
    await navigator.clipboard.writeText(currentCode.value.code)
    ElMessage.success('激活码已复制到剪贴板')
  } catch (err) {
    // 降级方案
    const input = document.createElement('input')
    input.value = currentCode.value.code
    document.body.appendChild(input)
    input.select()
    document.execCommand('copy')
    document.body.removeChild(input)
    ElMessage.success('激活码已复制到剪贴板')
  }
}

// 下载二维码
const downloadQR = () => {
  if (!qrCanvas.value) return
  
  const link = document.createElement('a')
  link.download = `激活码_${currentCode.value.code}.png`
  link.href = qrCanvas.value.toDataURL('image/png')
  link.click()
  ElMessage.success('二维码已下载')
}

onMounted(() => {
  loadData()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-header {
  margin-bottom: 20px;
  
  h2 {
    margin: 0;
  }
}

.filter-card {
  margin-bottom: 20px;
  
  :deep(.el-card__body) {
    padding-bottom: 8px;
  }
}

.belong {
  font-size: 12px;
  color: #909399;
}

.pagination-container {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
}

.qr-container {
  text-align: center;
  padding: 10px;
}

.qr-info {
  text-align: left;
  background: #f5f7fa;
  padding: 15px;
  border-radius: 8px;
  margin-bottom: 20px;
  
  p {
    margin: 8px 0;
    font-size: 14px;
  }
}

.qr-code-wrapper {
  display: flex;
  justify-content: center;
  margin: 20px 0;
  
  canvas {
    border: 1px solid #eee;
    border-radius: 8px;
    padding: 10px;
    background: #fff;
  }
}

.qr-tip {
  color: #909399;
  font-size: 13px;
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
}

.qr-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}
</style>
