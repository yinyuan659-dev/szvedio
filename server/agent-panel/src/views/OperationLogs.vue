<template>
  <div class="page-container">
    <h2>操作日志</h2>
    <p class="subtitle">查看您的所有操作记录</p>
    
    <el-card>
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane label="激活日志" name="activation">
          <SearchBar
            :fields="['keyword', 'keywordField', 'platform', 'level', 'type', 'success', 'banned', 'sub', 'time']"
            :types="CODE_TYPES"
            type-label="码类型"
            @search="p => handleSearch('activation', p)"
          />
          <el-table :data="activationLogs" v-loading="loading" stripe class="clickable-table" @row-click="row => detail = activationItems(row)">
            <el-table-column prop="nickname" label="昵称" width="120" />
            <el-table-column label="类型" width="110">
              <template #default="{ row }"><PlatformTag :name="row.platform" /></template>
            </el-table-column>
            <el-table-column prop="activationCode" label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="level" label="等级" width="230">
              <template #default="{ row }">
                <!-- 首次开通的留在首次开通的等级，后面标升到了哪；升级的标从几级到几级 -->
                <LevelPath :level="row.level" :path="row.levelPath" :moved-to="row.movedTo">
                  <el-tag :type="getActivationLevelType(row.level)" size="small">
                    {{ getActivationLevelName(row.level) }}
                  </el-tag>
                </LevelPath>
              </template>
            </el-table-column>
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
            <el-table-column prop="ipAddress" label="IP地址" width="130" />
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        
        <el-tab-pane label="配额日志" name="quota">
          <SearchBar
            :fields="['keyword', 'type', 'status', 'sub', 'time']"
            keyword-placeholder="原因 / 操作人"
            :types="QUOTA_TYPES"
            type-label="配额类型"
            :statuses="QUOTA_DIRECTIONS"
            @search="p => handleSearch('quota', p)"
          />
          <el-table :data="quotaLogs" v-loading="loading" stripe class="clickable-table" @row-click="row => detail = quotaItems(row)">
            <el-table-column prop="level" label="类型" width="80">
              <template #default="{ row }">
                <!-- 配额类型编号（5/6/7=升级码，8=日试用，9=移机，13~16=OTG，20~22=OTG升级），不是会员等级 -->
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
          <SearchBar
            :fields="['keyword', 'keywordField', 'platform', 'level', 'type', 'banned', 'sub', 'time']"
            zero-level="试用"
            :types="CHANGE_TYPES"
            type-label="变更类型"
            @search="p => handleSearch('member', p)"
          />
          <el-table :data="memberLogs" v-loading="loading" stripe class="clickable-table" @row-click="row => detail = memberChangeItems(row)">
            <el-table-column prop="nickname" label="会员昵称" width="120" />
            <el-table-column label="类型" width="110">
              <template #default="{ row }"><PlatformTag :name="row.platform" /></template>
            </el-table-column>
            <el-table-column prop="changeType" label="变更类型" width="100">
              <template #default="{ row }">
                <el-tag :type="getChangeType(row.changeType)" size="small">
                  {{ changeTypeName(row.changeType) }}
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
            <el-table-column prop="activationCode" label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.operatorName || '-' }}</template>
            </el-table-column>
            <el-table-column prop="remark" label="说明" min-width="160" show-overflow-tooltip />
            <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
            </el-table-column>
            <el-table-column label="会员备注" width="150" show-overflow-tooltip>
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
            <el-table-column prop="createdAt" label="时间" width="165">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
        
        <el-tab-pane label="移机日志" name="transfer">
          <SearchBar
            :fields="['keyword', 'platform', 'level', 'banned', 'sub', 'time']"
            keyword-placeholder="昵称 / 设备号 / 移机码 / 备注"
            @search="p => handleSearch('transfer', p)"
          />
          <el-table :data="transferLogs" v-loading="loading" stripe class="clickable-table" @row-click="row => detail = transferItems(row)">
            <el-table-column prop="nicknameA" label="昵称A(从)" width="120" />
            <el-table-column label="类型A" width="110">
              <template #default="{ row }"><PlatformTag :name="row.platformA" /></template>
            </el-table-column>
            <el-table-column prop="nicknameB" label="昵称B(到)" width="120" />
            <el-table-column label="类型B" width="110">
              <template #default="{ row }"><PlatformTag :name="row.platformB" /></template>
            </el-table-column>
            <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
            </el-table-column>
            <el-table-column label="会员备注" width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ row.memberRemark || row.remarkA || '-' }}</template>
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
            <!-- §58 移机追踪：账号A 移机时的归属代理（老记录显示 -） -->
            <el-table-column prop="fromAgentName" label="原归属代理" width="110">
              <template #default="{ row }">
                {{ row.fromAgentName || '-' }}
              </template>
            </el-table-column>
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
                <span class="code-text">{{ row.transferCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || '-' }}</template>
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
    
    <DetailDialog title="日志详情" :items="detail" @close="detail = null" />
  </div>
</template>

<script setup>
import { LEVEL_NAMES, quotaTypeName, levelName } from '@/utils/levels'
import { ref, onMounted } from 'vue'
import { getMyActivationLogs, getMyQuotaLogs, getMemberChangeLogs, getTransferLogs } from '@/api/agent'
import SearchBar from '@/components/SearchBar.vue'
import PlatformTag from '@/components/PlatformTag.vue'
import DetailDialog from '@/components/DetailDialog.vue'
import { CHANGE_TYPES, CODE_TYPES, changeTypeName, formatTime } from '@/utils/search'
import { activationItems, memberChangeItems, quotaItems, transferItems } from '@/utils/logDetail'
import LevelPath from '@/components/LevelPath.vue'

const loading = ref(false)
const activeTab = ref('activation')
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const detail = ref(null)       // 点开的那一行
const searchParams = {}        // 每个标签页各自生效的搜索条件

// 配额类型按大类搜，编号见 quotaTypeName
const QUOTA_TYPES = [
  { value: '1,2,3,4,17', label: '开通配额' },
  { value: '5,6,7,18,20,21,22', label: '升级码' },
  { value: '8', label: '日试用' },
  { value: '9', label: '移机' },
  { value: '11,13,14,15,16', label: 'OTG码' },
  { value: '12', label: 'SRT全码' },
  { value: '10,19', label: 'PC 端' }
]
const QUOTA_DIRECTIONS = [{ value: 'out', label: '扣减' }, { value: 'in', label: '增加' }]

const activationLogs = ref([])
const quotaLogs = ref([])
const memberLogs = ref([])
const transferLogs = ref([])

const loadData = async () => {
  loading.value = true
  try {
    const params = {
      ...searchParams[activeTab.value],
      page: currentPage.value - 1,
      size: pageSize.value
    }
    
    let res
    switch (activeTab.value) {
      case 'activation':
        res = await getMyActivationLogs(params)
        activationLogs.value = res.content || []
        break
      case 'quota':
        res = await getMyQuotaLogs(params)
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
    console.error(e)   // 提示由 request.js 统一弹
  } finally {
    loading.value = false
  }
}

const handleSearch = (tab, params) => {
  searchParams[tab] = params
  currentPage.value = 1
  loadData()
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
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: '升级码', 6: '日试用', 7: '移机',
                  8: '日试用', 9: '移机', 10: 'PC至尊版', 11: 'OTG码(旧)', 12: 'SRT全码',
                  13: 'OTG-1', 14: 'OTG-2', 15: 'OTG-3', 16: 'OTG-4',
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
  
  h2 {
    margin-bottom: 5px;
  }
  
  .subtitle {
    color: #909399;
    margin-bottom: 20px;
  }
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

