<template>
  <div class="page-container">
    <h2 class="page-title">操作日志</h2>
    
    <el-card>
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane label="激活日志" name="activation">
          <el-table :data="activationLogs" v-loading="loading" stripe>
            <el-table-column prop="username" label="用户名" width="120" />
            <el-table-column prop="activationCode" label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="level" label="等级" width="80">
              <template #default="{ row }">
                <el-tag :type="getActivationLevelType(row.level)" size="small">
                  {{ getActivationLevelName(row.level) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="agentUsername" label="客户" width="100" />
            <el-table-column prop="success" label="结果" width="80">
              <template #default="{ row }">
                <el-tag :type="row.success ? 'success' : 'danger'" size="small">
                  {{ row.success ? '成功' : '失败' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="failReason" label="失败原因" show-overflow-tooltip>
              <template #default="{ row }">
                {{ row.failReason || '-' }}
              </template>
            </el-table-column>
            <el-table-column prop="ipAddress" label="IP地址" width="130" />
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        
        <el-tab-pane label="配额日志" name="quota">
          <el-table :data="quotaLogs" v-loading="loading" stripe>
            <el-table-column prop="agentUsername" label="客户账号" width="120" />
            <el-table-column prop="agentPhone" label="客户手机" width="130" />
            <el-table-column prop="level" label="类型" width="80">
              <template #default="{ row }">
                <!-- 配额类型编号和「配额日志」页同一套（5/6/7=升级码，8=日试用，9=移机，13~16=OTG，20~22=OTG升级），不是会员等级 -->
                <el-tag :type="getLevelType(row.level)" size="small">
                  {{ quotaTypeName(row.level) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="amount" label="变动数量" width="100">
              <template #default="{ row }">
                <span :class="row.amount > 0 ? 'text-success' : 'text-danger'">
                  {{ row.amount > 0 ? '+' : '' }}{{ row.amount }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="reason" label="原因" show-overflow-tooltip />
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.adminUsername || '-' }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        
        <el-tab-pane label="会员变更" name="member">
          <el-table :data="memberLogs" v-loading="loading" stripe>
            <el-table-column prop="username" label="会员账号" width="120" />
            <el-table-column prop="changeType" label="变更类型" width="100">
              <template #default="{ row }">
                <el-tag :type="getChangeType(row.changeType)" size="small">
                  {{ getChangeTypeName(row.changeType) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="变更前" width="100">
              <template #default="{ row }">
                {{ row.oldLevel !== null ? levelName(row.oldLevel) : '-' }}
              </template>
            </el-table-column>
            <el-table-column label="变更后" width="100">
              <template #default="{ row }">
                {{ row.newLevel !== null ? levelName(row.newLevel) : '-' }}
              </template>
            </el-table-column>
            <el-table-column prop="activationCode" label="激活码" width="160">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.operatorName || '-' }}</template>
            </el-table-column>
            <el-table-column prop="operatorType" label="操作类型" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.operatorType === 'ADMIN' ? 'danger' : 'warning'">
                  {{ row.operatorType === 'ADMIN' ? '管理员' : (row.subOperator ? '子帐户' : '客户') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" show-overflow-tooltip />
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        
        <el-tab-pane label="移机日志" name="transfer">
          <el-table :data="transferLogs" v-loading="loading" stripe>
            <el-table-column prop="usernameA" label="账号A" width="120" />
            <el-table-column prop="usernameB" label="账号B" width="120" />
            <el-table-column prop="oldDeviceA" label="原设备A" width="130">
              <template #default="{ row }">
                <el-tooltip :content="row.oldDeviceA" placement="top">
                  <span class="device-id">{{ truncateId(row.oldDeviceA) }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column prop="oldDeviceB" label="原设备B" width="130">
              <template #default="{ row }">
                <el-tooltip :content="row.oldDeviceB" placement="top">
                  <span class="device-id">{{ truncateId(row.oldDeviceB) }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column prop="transferCode" label="移机码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.transferCode || '直接移机' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="operatorType" label="操作类型" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.operatorType === 'ADMIN' ? 'danger' : 'warning'">
                  {{ row.operatorType === 'ADMIN' ? '管理员' : (row.subOperator ? '子帐户' : '客户') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="ipAddress" label="IP地址" width="130" />
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
      
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="loadData"
        @current-change="loadData"
      />
    </el-card>
  </div>
</template>

<script setup>
import { LEVEL_NAMES, quotaTypeName, levelName } from '@/utils/levels'
import { ref, onMounted } from 'vue'
import { getActivationLogs, getQuotaLogs, getMemberChangeLogs, getTransferLogs } from '@/api/admin'
import { ElMessage } from 'element-plus'

const loading = ref(false)
const activeTab = ref('activation')
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const activationLogs = ref([])
const quotaLogs = ref([])
const memberLogs = ref([])
const transferLogs = ref([])

const loadData = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    
    let res
    switch (activeTab.value) {
      case 'activation':
        res = await getActivationLogs(params)
        activationLogs.value = res.content || []
        break
      case 'quota':
        res = await getQuotaLogs(params)
        quotaLogs.value = res.content || []
        break
      case 'member':
        res = await getMemberChangeLogs(params)
        memberLogs.value = res.content || []
        break
      case 'transfer':
        res = await getTransferLogs(params)
        transferLogs.value = res.content || []
        break
    }
    total.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
    ElMessage.error('获取日志失败')
  } finally {
    loading.value = false
  }
}

const handleTabChange = () => {
  currentPage.value = 1
  loadData()
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

// 配额类型: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=升级码, 6=日试用码, 7=移机码
const getLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning', 5: 'primary', 6: 'danger', 7: 'success' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  const names = { 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: '升级码', 6: '日试用', 7: '移机',
                  17: LEVEL_NAMES[5], 18: LEVEL_NAMES[5] + '升级', 19: 'PC原画质' }
  return names[level] || '未知'
}

// 激活码等级: 1=高清, 2=超清, 3=超高清, 4=超高帧
const getActivationLevelType = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getActivationLevelName = (level) => {
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '未知'
}

const getChangeType = (type) => {
  const types = {
    'LEVEL_CHANGE': 'primary',
    'EXPIRE_CHANGE': 'warning',
    'BAN': 'danger',
    'UNBAN': 'success',
    'BACKEND_ACTIVATE': 'success',
    'ACTIVATE': 'success'
  }
  return types[type] || 'info'
}

const getChangeTypeName = (type) => {
  const names = {
    'LEVEL_CHANGE': '等级变更',
    'EXPIRE_CHANGE': '到期变更',
    'BAN': '封禁',
    'UNBAN': '解封',
    'BACKEND_ACTIVATE': '后台激活',
    'ACTIVATE': '激活'
  }
  return names[type] || type
}

const truncateId = (id) => {
  if (!id) return '-'
  if (id.length <= 12) return id
  return id.substring(0, 6) + '...' + id.substring(id.length - 4)
}

onMounted(() => {
  loadData()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-title {
  margin-bottom: 20px;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.code-text {
  font-family: monospace;
  font-size: 12px;
}

.device-id {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
  cursor: pointer;
}

.text-success {
  color: #67c23a;
  font-weight: bold;
}

.text-danger {
  color: #f56c6c;
  font-weight: bold;
}
</style>

