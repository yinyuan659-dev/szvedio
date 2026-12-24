<template>
  <div class="page-container">
    <h2 class="page-title">激活记录</h2>
    
    <el-table :data="logs" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="username" label="用户名" width="120" />
      <el-table-column prop="activationCode" label="激活码" width="200">
        <template #default="{ row }">
          <span class="code-text">{{ row.activationCode }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="level" label="等级" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.level" :type="getLevelType(row.level)">
            {{ getLevelName(row.level) }}
          </el-tag>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column prop="success" label="结果" width="100">
        <template #default="{ row }">
          <el-tag :type="row.success === 1 ? 'success' : 'danger'">
            {{ row.success === 1 ? '成功' : '失败' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="failReason" label="失败原因" width="200">
        <template #default="{ row }">
          {{ row.failReason || '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="ipAddress" label="IP地址" width="140" />
      <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
        <template #default="{ row }">{{ row.subOperator || '-' }}</template>
      </el-table-column>
      <el-table-column prop="createdAt" label="时间" width="180">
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
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, onMounted } from 'vue'
import { useUserStore } from '@/stores/user'
import { getActivationLogs } from '@/api/admin'
import { getMyActivationLogs } from '@/api/agent'

const userStore = useUserStore()

const loading = ref(false)
const logs = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const loadLogs = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    
    let res
    if (userStore.isAdmin) {
      res = await getActivationLogs(params)
    } else {
      res = await getMyActivationLogs(params)
    }
    
    logs.value = res.content || []
    total.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const getLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '未知'
}

onMounted(() => {
  loadLogs()
})
</script>

<style lang="scss" scoped>
.code-text {
  font-family: monospace;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}
</style>

