<template>
  <div class="page-container">
    <div class="page-header">
      <h2>激活记录</h2>
    </div>
    
    <el-card class="filter-card">
      <SearchBar
        :fields="['keyword', 'keywordField', 'platform', 'level', 'type', 'success', 'banned', 'sub', 'time']"
        :types="CODE_TYPES"
        type-label="码类型"
        @search="handleSearch"
      />
    </el-card>
    
    <el-card class="table-card">
      <el-table :data="tableData" v-loading="loading" stripe class="clickable-table" @row-click="row => detail = activationItems(row)">
        <el-table-column prop="nickname" label="昵称" width="150" />
        <el-table-column label="类型" width="110">
          <template #default="{ row }"><PlatformTag :name="row.platform" /></template>
        </el-table-column>
        <el-table-column prop="activationCode" label="激活码" width="200">
          <template #default="{ row }">
            <span style="font-family: monospace">{{ row.activationCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="level" label="等级" width="100">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.level)">
              {{ getLevelName(row.level) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="success" label="结果" width="100">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" label="失败原因" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.failReason || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
        </el-table-column>
        <el-table-column label="备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.memberRemark || '-' }}</template>
        </el-table-column>
        <el-table-column label="开通时间" width="150">
          <template #default="{ row }">{{ formatTime(row.openedAt) }}</template>
        </el-table-column>
        <el-table-column label="到期时间" width="150">
          <template #default="{ row }">{{ formatTime(row.expireAt) }}</template>
        </el-table-column>
        <el-table-column label="谁开通的" width="190" show-overflow-tooltip>
          <template #default="{ row }">{{ row.openedBy || '-' }}</template>
        </el-table-column>
        <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
          <template #default="{ row }">{{ row.subOperator || '-' }}</template>
        </el-table-column>
        <el-table-column prop="ipAddress" label="IP地址" width="140" />
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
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
    
    <DetailDialog title="激活记录详情" :items="detail" @close="detail = null" />
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted } from 'vue'
import { getMyActivationLogs } from '@/api/agent'
import SearchBar from '@/components/SearchBar.vue'
import PlatformTag from '@/components/PlatformTag.vue'
import DetailDialog from '@/components/DetailDialog.vue'
import { CODE_TYPES, formatTime } from '@/utils/search'
import { activationItems } from '@/utils/logDetail'

const loading = ref(false)
const tableData = ref([])
const detail = ref(null)       // 点开的那一行
let searchParams = {}          // 当前生效的搜索条件

const getLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '未知'
}

const pagination = reactive({
  page: 1,
  size: 20,
  total: 0
})

const loadData = async () => {
  loading.value = true
  try {
    const res = await getMyActivationLogs({
      ...searchParams,
      page: pagination.page - 1,
      size: pagination.size
    })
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

onMounted(() => {
  loadData()
})
</script>

