<template>
  <div class="page-container">
    <h2 class="page-title">会员管理</h2>
    
    <!-- 搜索区域 -->
    <el-card class="filter-card">
      <el-form :inline="true" :model="filterForm">
        <el-form-item label="关键词">
          <el-input 
            v-model="filterForm.keyword" 
            placeholder="搜索账号/昵称" 
            clearable 
            @keyup.enter="handleSearch"
            style="width: 200px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon>
            搜索
          </el-button>
          <el-button @click="resetFilter">
            <el-icon><Refresh /></el-icon>
            重置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <el-card>
      <el-table :data="members" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" width="130" />
        <el-table-column prop="nickname" label="昵称" width="100">
          <template #default="{ row }">
            {{ row.nickname || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="banned" label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.banned ? 'danger' : 'success'" size="small">
              {{ row.banned ? '封禁' : '正常' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="activationLevel" label="等级" width="80">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.activationLevel)" size="small">
              {{ getLevelName(row.activationLevel) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="points" label="充值流量" width="90">
          <template #default="{ row }">
            <span>{{ +((row.points ?? 0) / 1024).toFixed(2) }}GB</span>
          </template>
        </el-table-column>
        <el-table-column prop="activationExpireAt" label="到期时间" width="170">
          <template #default="{ row }">
            <span :class="{ 'expired': isExpired(row.activationExpireAt) }">
              {{ row.activationExpireAt ? formatDate(row.activationExpireAt) : '-' }}
            </span>
            <!-- 会员叠加的日试用：原等级和到期不变，到点自动没 -->
            <div v-if="row.trialCardExpireAt" style="color: #E6A23C; font-size: 12px">日试用到 {{ formatDate(row.trialCardExpireAt) }}</div>
            <div v-if="row.trialFreeUntil" style="color: #E6A23C; font-size: 12px">不扣流量到 {{ formatDate(row.trialFreeUntil) }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="deviceId" label="设备ID" width="150">
          <template #default="{ row }">
            <span class="device-id">{{ row.deviceId || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="登录密码" width="100">
          <template #default="{ row }">
            <span class="password-text">{{ row.passwordPlain || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="管理密码" width="100">
          <template #default="{ row }">
            <template v-if="row.userType === 'VIP_VIEW'">
              <span class="password-text">{{ row.secondaryPasswordPlain || '-' }}</span>
            </template>
            <span v-else class="na-text">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="注册时间" width="170">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="showDetailDialog(row)">详情</el-button>
            <el-button size="small" type="primary" @click="showChangeLevelDialog(row)">改等级</el-button>
            <el-button size="small" type="warning" @click="showChangeExpireDialog(row)">改到期</el-button>
            <el-button 
              size="small" 
              :type="row.banned ? 'success' : 'danger'"
              @click="handleToggleBan(row)"
            >
              {{ row.banned ? '解封' : '封禁' }}
            </el-button>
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
        @size-change="loadMembers"
        @current-change="loadMembers"
      />
    </el-card>
    
    <!-- 详情对话框 -->
    <el-dialog v-model="detailVisible" title="会员详情" width="600px">
      <el-descriptions :column="2" border v-if="currentMember">
        <el-descriptions-item label="ID">{{ currentMember.id }}</el-descriptions-item>
        <el-descriptions-item label="用户名">{{ currentMember.username }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ currentMember.nickname || '-' }}</el-descriptions-item>
        <el-descriptions-item label="设备ID">
          <span class="device-id">{{ currentMember.deviceId || '-' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="账号状态">
          <el-tag :type="currentMember.banned ? 'danger' : 'success'">
            {{ currentMember.banned ? '已封禁' : '正常' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="封禁原因" v-if="currentMember.banned">
          {{ currentMember.banReason || '-' }}
        </el-descriptions-item>
        <el-descriptions-item label="当前等级">
          <el-tag :type="getLevelType(currentMember.activationLevel)">
            {{ getLevelName(currentMember.activationLevel) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="是否有效">
          <el-tag :type="currentMember.isValid ? 'success' : 'danger'">
            {{ currentMember.isValid ? '有效' : '无效/过期' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="激活时间">{{ formatDate(currentMember.activationTime) }}</el-descriptions-item>
        <el-descriptions-item label="到期时间">{{ formatDate(currentMember.activationExpireAt) }}</el-descriptions-item>
        <el-descriptions-item v-if="currentMember.trialCardExpireAt" label="日试用到期">{{ formatDate(currentMember.trialCardExpireAt) }}（到期后回到原等级）</el-descriptions-item>
        <el-descriptions-item label="激活码">{{ currentMember.activationCode || '-' }}</el-descriptions-item>
        <el-descriptions-item label="激活方式">
          <el-tag :type="getActivationMethodType(currentMember.activatorType)" size="small">
            {{ currentMember.activationMethod || '-' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="激活代理">{{ currentMember.activationAgentName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作人" v-if="currentMember.activatorType && currentMember.activatorType !== 'USER'">
          {{ currentMember.activatorName || '-' }}
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
    
    <!-- 修改等级对话框 -->
    <el-dialog v-model="changeLevelVisible" title="修改会员等级" width="400px">
      <el-form :model="changeLevelForm" label-width="80px">
        <el-form-item label="当前用户">
          <span>{{ currentMember?.username }}</span>
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="getLevelType(currentMember?.activationLevel)">
            {{ getLevelName(currentMember?.activationLevel) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="新等级">
          <el-select v-model="changeLevelForm.level" style="width: 100%">
            <el-option :value="0" label="试用会员" />
            <el-option :value="1" label="高清会员" />
            <el-option :value="2" label="超清会员" />
            <el-option :value="3" label="超高清会员" />
            <el-option :value="4" label="超高帧会员" />
            <el-option :value="5" :label="LEVEL_NAMES[5] + '会员'" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changeLevelForm.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="success" :closable="false">
          管理员修改等级<strong>不需要</strong>激活码
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="changeLevelVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangeLevel" :loading="changing">确认修改</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改到期时间对话框 -->
    <el-dialog v-model="changeExpireVisible" title="修改到期时间" width="400px">
      <el-form :model="changeExpireForm" label-width="100px">
        <el-form-item label="当前用户">
          <span>{{ currentMember?.username }}</span>
        </el-form-item>
        <el-form-item label="当前到期时间">
          <span>{{ formatDate(currentMember?.activationExpireAt) }}</span>
        </el-form-item>
        <el-form-item label="新到期时间">
          <el-date-picker
            v-model="changeExpireForm.expireAt"
            type="datetime"
            placeholder="选择日期时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changeExpireForm.remark" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="changeExpireVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangeExpire" :loading="changing">确认修改</el-button>
      </template>
    </el-dialog>
    
    <!-- 封禁对话框 -->
    <el-dialog v-model="banDialogVisible" title="封禁用户" width="400px">
      <el-form :model="banForm" label-width="80px">
        <el-form-item label="用户名">
          <span>{{ currentMember?.username }}</span>
        </el-form-item>
        <el-form-item label="封禁原因">
          <el-input 
            v-model="banForm.reason" 
            type="textarea" 
            :rows="3"
            placeholder="请输入封禁原因（可选）" 
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="banDialogVisible = false">取消</el-button>
        <el-button type="danger" @click="confirmBan" :loading="banning">确认封禁</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted } from 'vue'
import { getMembers, getMemberDetail, changeMemberLevel, changeMemberExpire, toggleBan } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'

const loading = ref(false)
const members = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

const detailVisible = ref(false)
const changeLevelVisible = ref(false)
const changeExpireVisible = ref(false)
const banDialogVisible = ref(false)
const changing = ref(false)
const banning = ref(false)
const currentMember = ref(null)

const changeLevelForm = reactive({ level: 0, remark: '' })
const changeExpireForm = reactive({ expireAt: null, remark: '' })
const banForm = reactive({ reason: '' })

// 搜索条件
const filterForm = reactive({
  keyword: ''
})

const loadMembers = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    
    // 添加关键词搜索参数
    if (filterForm.keyword) {
      params.keyword = filterForm.keyword
    }
    
    const res = await getMembers(params)
    members.value = res.content || []
    total.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 搜索
const handleSearch = () => {
  currentPage.value = 1
  loadMembers()
}

// 重置搜索
const resetFilter = () => {
  filterForm.keyword = ''
  currentPage.value = 1
  loadMembers()
}

const showDetailDialog = async (member) => {
  try {
    const res = await getMemberDetail(member.id)
    currentMember.value = res
    detailVisible.value = true
  } catch (e) {
    console.error(e)
  }
}

const showChangeLevelDialog = (member) => {
  currentMember.value = member
  changeLevelForm.level = member.activationLevel || 0
  changeLevelForm.remark = ''
  changeLevelVisible.value = true
}

const showChangeExpireDialog = (member) => {
  if (!member.activated || member.activated !== 1) {
    ElMessage.warning('用户未激活，无法修改到期时间')
    return
  }
  currentMember.value = member
  changeExpireForm.expireAt = member.activationExpireAt ? new Date(member.activationExpireAt) : null
  changeExpireForm.remark = ''
  changeExpireVisible.value = true
}

const handleChangeLevel = async () => {
  try {
    await ElMessageBox.confirm(
      `确定要将用户 ${currentMember.value.username} 的等级修改为 ${getLevelName(changeLevelForm.level)} 吗？`,
      '确认修改',
      { type: 'warning' }
    )
  } catch { return }
  
  changing.value = true
  try {
    const res = await changeMemberLevel(currentMember.value.id, {
      level: changeLevelForm.level,
      remark: changeLevelForm.remark || undefined
    })
    ElMessage.success(res.message || '修改成功')
    changeLevelVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    changing.value = false
  }
}

const handleChangeExpire = async () => {
  if (!changeExpireForm.expireAt) {
    ElMessage.error('请选择到期时间')
    return
  }
  
  changing.value = true
  try {
    const expireAt = new Date(changeExpireForm.expireAt).toISOString().slice(0, 19)
    const res = await changeMemberExpire(currentMember.value.id, {
      expireAt,
      remark: changeExpireForm.remark || undefined
    })
    ElMessage.success(res.message || '修改成功')
    changeExpireVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    changing.value = false
  }
}

const handleToggleBan = async (member) => {
  currentMember.value = member
  
  if (member.banned) {
    // 解封
    try {
      await ElMessageBox.confirm(
        `确定要解封用户 ${member.username} 吗？`,
        '确认解封',
        { type: 'warning' }
      )
      
      banning.value = true
      const res = await toggleBan(member.id, { ban: false })
      ElMessage.success(res.message || '解封成功')
      loadMembers()
    } catch (e) {
      if (e !== 'cancel') console.error(e)
    } finally {
      banning.value = false
    }
  } else {
    // 封禁 - 显示对话框
    banForm.reason = ''
    banDialogVisible.value = true
  }
}

const confirmBan = async () => {
  banning.value = true
  try {
    const res = await toggleBan(currentMember.value.id, {
      ban: true,
      reason: banForm.reason || undefined
    })
    ElMessage.success(res.message || '封禁成功')
    banDialogVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    banning.value = false
  }
}

const getLevelType = (level) => {
  const types = { 0: 'info', 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  if (level === null || level === undefined) return '试用'
  const names = { 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '试用'
}

const getActivationMethodType = (activatorType) => {
  const types = { 'ADMIN': 'danger', 'AGENT': 'warning', 'USER': 'success' }
  return types[activatorType] || 'info'
}

const isExpired = (dateStr) => {
  if (!dateStr) return false
  return new Date(dateStr) < new Date()
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadMembers()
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
  
  :deep(.el-form-item) {
    margin-bottom: 0;
  }
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.device-id {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
}

.expired {
  color: #f56c6c;
}

.password-text {
  font-family: monospace;
  font-size: 13px;
  color: #e6a23c;
  font-weight: 500;
}

.na-text {
  color: #c0c4cc;
}
</style>
