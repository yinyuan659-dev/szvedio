<template>
  <div class="page-container">
    <h2 class="page-title">激活码管理</h2>
    
    <!-- 激活码列表 -->
    <el-card>
      <template #header>
        <div class="table-header">
          <span>激活码列表</span>
          <div class="filter-group">
            <el-select 
              v-model="filterLevel" 
              placeholder="等级筛选" 
              clearable 
              style="width: 120px; margin-right: 10px;"
              @change="handleFilterChange"
            >
              <el-option :value="1" label="高清" />
              <el-option :value="2" label="超清" />
              <el-option :value="3" label="超高清" />
              <el-option :value="4" label="超高帧" />
              <el-option :value="5" :label="LEVEL_NAMES[5] + ''" />
            </el-select>
            <el-select 
              v-model="filterStatus" 
              placeholder="状态筛选" 
              clearable 
              style="width: 120px; margin-right: 10px;"
              @change="handleFilterChange"
            >
              <el-option :value="0" label="未使用" />
              <el-option :value="1" label="已使用" />
              <el-option :value="2" label="已过期" />
            </el-select>
            <el-button type="primary" @click="loadCodes">
              <el-icon><Refresh /></el-icon>
              刷新
            </el-button>
          </div>
        </div>
      </template>
      
      <el-table :data="codes" v-loading="loading" stripe>
        <el-table-column prop="code" label="激活码" width="200">
          <template #default="{ row }">
            <span class="code-text">{{ row.code }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="level" label="等级" width="80">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.level)">
              {{ getLevelName(row.level, row.codeType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">
              {{ getStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="agentUsername" label="所属客户" width="120">
          <template #default="{ row }">
            {{ row.agentUsername || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="usedByUsername" label="使用者" width="120" />
        <el-table-column prop="usedAt" label="使用时间" width="165">
          <template #default="{ row }">
            {{ row.usedAt ? formatDate(row.usedAt) : '-' }}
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
      </el-table>
      
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="loadCodes"
        @current-change="loadCodes"
      />
    </el-card>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, onMounted } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { getAllCodes } from '@/api/admin'

const loading = ref(false)
const codes = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)
const filterStatus = ref(null)
const filterLevel = ref(null)

const loadCodes = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    if (filterStatus.value !== null && filterStatus.value !== '') {
      params.status = filterStatus.value
    }
    if (filterLevel.value !== null && filterLevel.value !== '') {
      params.level = filterLevel.value
    }
    
    const res = await getAllCodes(params)
    codes.value = res.content || []
    total.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const handleFilterChange = () => {
  currentPage.value = 1
  loadCodes()
}

const getStatusType = (status) => {
  const types = { 0: 'success', 1: 'info', 2: 'danger' }
  return types[status] || 'info'
}

const getStatusText = (status) => {
  const texts = { 0: '未使用', 1: '已使用', 2: '已过期' }
  return texts[status] || '未知'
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

onMounted(() => {
  loadCodes()
})
</script>

<style lang="scss" scoped>
.page-title {
  margin-bottom: 20px;
}

.table-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.filter-group {
  display: flex;
  align-items: center;
}

.code-text {
  font-family: monospace;
  font-weight: bold;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}
</style>
