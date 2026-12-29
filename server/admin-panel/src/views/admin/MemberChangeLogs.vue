<template>
  <div class="page-container">
    <h2 class="page-title">会员等级变更记录</h2>
    
    <el-card class="filter-card">
      <el-form :inline="true" :model="filterForm" class="filter-form">
        <el-form-item label="代理筛选">
          <el-select v-model="filterForm.agentId" placeholder="全部代理" clearable style="width: 200px">
            <el-option :value="null" label="全部代理" />
            <el-option 
              v-for="agent in agents" 
              :key="agent.id" 
              :value="agent.id" 
              :label="agent.nickname || agent.username"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="搜索">
          <el-input 
            v-model="filterForm.keyword" 
            placeholder="昵称/账号/操作人" 
            clearable 
            style="width: 200px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">搜索</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <el-card>
      <el-table :data="logs" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="用户账号" width="130" />
        <el-table-column label="变更类型" width="110">
          <template #default="{ row }">
            <el-tag :type="getChangeTypeTagType(row.changeType)" size="small">
              {{ getChangeTypeName(row.changeType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="原等级" width="90">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.oldLevel)" size="small" v-if="row.oldLevel !== null && row.oldLevel !== undefined">
              {{ getLevelName(row.oldLevel) }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="新等级" width="90">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.newLevel)" size="small" v-if="row.newLevel !== null && row.newLevel !== undefined">
              {{ getLevelName(row.newLevel) }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="activationCode" label="激活码" width="180">
          <template #default="{ row }">
            <span class="code-text">{{ row.activationCode || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="220">
          <template #default="{ row }">
            <div>
              <span>{{ row.subOperator || row.operatorName || '-' }}</span>
              <el-tag :type="row.operatorType === 'ADMIN' ? 'danger' : 'warning'" size="small" style="margin-left: 5px">
                {{ row.operatorType === 'ADMIN' ? '总代理' : (row.subOperator ? '子帐户' : '代理') }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.remark || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="ipAddress" label="IP地址" width="130">
          <template #default="{ row }">
            <span class="ip-text">{{ row.ipAddress || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="操作时间" width="170">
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
        @size-change="loadLogs"
        @current-change="loadLogs"
      />
    </el-card>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted } from 'vue'
import { getMemberChangeLogs, getAgents } from '@/api/admin'

const loading = ref(false)
const logs = ref([])
const agents = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const filterForm = reactive({
  agentId: null,
  keyword: ''
})

const loadAgents = async () => {
  try {
    const res = await getAgents()
    agents.value = res || []
  } catch (e) {
    console.error('加载代理列表失败', e)
  }
}

const loadLogs = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    if (filterForm.agentId) {
      params.agentId = filterForm.agentId
    }
    if (filterForm.keyword && filterForm.keyword.trim()) {
      params.keyword = filterForm.keyword.trim()
    }
    
    const res = await getMemberChangeLogs(params)
    logs.value = res.content || []
    total.value = res.totalElements || 0
  } catch (e) {
    console.error('加载日志失败', e)
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  currentPage.value = 1
  loadLogs()
}

const handleReset = () => {
  filterForm.agentId = null
  filterForm.keyword = ''
  currentPage.value = 1
  loadLogs()
}

const getChangeTypeName = (changeType) => {
  const names = {
    'LEVEL_CHANGE': '等级变更',
    'EXPIRE_CHANGE': '到期时间变更',
    'INFO_CHANGE': '信息变更',
    'TO_TRIAL': '改为试用',
    'TRANSFER_OUT': '移机转出',
    'TRANSFER_IN': '移机转入',
    'OWNER_OUT': '过户转出',
    'OWNER_IN': '过户转入',
    'STAFF_MOVE': '子帐户过户',
    'BACKEND_ACTIVATE': '后台激活',
    'ACTIVATE': '激活'
  }
  return names[changeType] || changeType
}

const getChangeTypeTagType = (changeType) => {
  const types = {
    'LEVEL_CHANGE': 'primary',
    'EXPIRE_CHANGE': 'warning',
    'INFO_CHANGE': 'info',
    'TO_TRIAL': 'danger',
    'TRANSFER_OUT': '',
    'TRANSFER_IN': 'success',
    'OWNER_OUT': 'warning',
    'OWNER_IN': 'success',
    'BACKEND_ACTIVATE': 'success',
    'ACTIVATE': 'success'
  }
  return types[changeType] || 'info'
}

const getLevelType = (level) => {
  const types = { 0: 'info', 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  if (level === null || level === undefined) return '-'
  const names = { 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '试用'
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadAgents()
  loadLogs()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-title {
  margin-bottom: 20px;
}

.filter-card {
  margin-bottom: 20px;
}

.filter-form {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.code-text {
  font-family: monospace;
  font-size: 12px;
  color: #606266;
}

.ip-text {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
}
</style>
