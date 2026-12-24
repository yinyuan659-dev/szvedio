<template>
  <div class="page-container">
    <h2 class="page-title">配额变动记录</h2>
    
    <el-table :data="logs" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="agentId" label="客户ID" width="80" v-if="userStore.isAdmin" />
      <el-table-column prop="agentUsername" label="客户账号" width="120" v-if="userStore.isAdmin">
        <template #default="{ row }">
          {{ row.agentUsername || '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="agentPhone" label="手机号" width="130" v-if="userStore.isAdmin">
        <template #default="{ row }">
          {{ row.agentPhone || '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="level" label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="getLevelType(row.level)">
            {{ getLevelName(row.level) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="80">
        <template #default="{ row }">
          <el-tag :type="row.amount > 0 ? 'success' : 'danger'" size="small">
            {{ row.amount > 0 ? '增加' : '扣减' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="amount" label="变动数量" width="120">
        <template #default="{ row }">
          <span :class="row.amount > 0 ? 'amount-positive' : 'amount-negative'">
            {{ row.amount > 0 ? '+' : '' }}{{ row.amount }}
          </span>
        </template>
      </el-table-column>
      <el-table-column prop="reason" label="原因" min-width="200">
        <template #default="{ row }">
          {{ row.reason || '-' }}
        </template>
      </el-table-column>
      <el-table-column prop="adminUsername" label="操作人" width="210" v-if="userStore.isAdmin">
        <template #default="{ row }">
          {{ row.subOperator || row.adminUsername || '-' }}
        </template>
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
import { ref, onMounted } from 'vue'
import { useUserStore } from '@/stores/user'
import { getQuotaLogs } from '@/api/admin'
import { getMyQuotaLogs } from '@/api/agent'
import { quotaTypeName } from '@/utils/levels'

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
      res = await getQuotaLogs(params)
    } else {
      res = await getMyQuotaLogs(params)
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

// 配额类型: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码, 10=PC至尊版, 11=OTG码(§57.4)
const getLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning', 5: 'primary', 6: 'success', 7: 'warning', 8: 'danger', 9: '', 10: 'danger', 11: 'primary' }
  return types[level] || 'info'
}

const getLevelName = (level) => quotaTypeName(level) ?? '未知'

onMounted(() => {
  loadLogs()
})
</script>

<style lang="scss" scoped>
.amount-positive {
  color: #67c23a;
  font-weight: bold;
}

.amount-negative {
  color: #f56c6c;
  font-weight: bold;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}
</style>

