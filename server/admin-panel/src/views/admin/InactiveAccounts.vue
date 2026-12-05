<template>
  <div class="page-container">
    <h2 class="page-title">{{ platformLabel }} 未激活账号</h2>

    <!-- 统计卡片 -->
    <el-row :gutter="16" class="stats-row">
      <el-col :span="8">
        <el-card class="stat-card cur" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ platform === 'android' ? androidTotal : iosTotal }}</div>
            <div class="stat-label">{{ platformLabel }} 未激活（满 {{ minDays }} 天）</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card class="stat-card android" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ androidTotal }}</div>
            <div class="stat-label">Android 未激活</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card class="stat-card ios" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ iosTotal }}</div>
            <div class="stat-label">iOS 未激活</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 操作区 -->
    <el-card class="action-card">
      <el-form :inline="true">
        <el-form-item label="未激活天数 ≥">
          <el-input-number v-model="minDays" :min="0" :max="365" :step="1" style="width: 150px" />
          <span class="tip">0 = 全部未激活；例如 30 = 注册满 30 天仍未激活</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleQuery" :loading="loading">
            <el-icon><Search /></el-icon>查询
          </el-button>
          <el-button type="danger" @click="handleClear" :loading="clearing" :disabled="filteredTotal === 0">
            <el-icon><Delete /></el-icon>一键清空（{{ filteredTotal }} 个）
          </el-button>
        </el-form-item>
      </el-form>
      <el-alert type="warning" :closable="false" show-icon>
        <template #title>
          清空会删除「{{ platformLabel }} + 未激活 ≥ {{ minDays }} 天」的全部账号（不止当前页），
          解绑其 PC 端并清理激活/设备配置，操作不可恢复。已激活账号不受影响。
        </template>
      </el-alert>
    </el-card>

    <!-- 列表 -->
    <el-card>
      <el-table :data="users" v-loading="loading" stripe style="width: 100%">
        <el-table-column prop="username" label="账号" min-width="150" />
        <el-table-column prop="nickname" label="昵称" min-width="120">
          <template #default="{ row }">
            <span v-if="row.nickname">{{ row.nickname }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="deviceId" label="设备ID" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="device-id">{{ row.deviceId || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="注册时间" min-width="180">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="inactiveDays" label="未激活天数" min-width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="row.inactiveDays >= 30 ? 'danger' : (row.inactiveDays >= 7 ? 'warning' : 'info')" size="small">
              {{ row.inactiveDays }} 天
            </el-tag>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="filteredTotal"
        :page-sizes="[20, 50, 100, 200]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="handlePageSizeChange"
        @current-change="loadData"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getInactiveAccounts, clearInactiveAccounts } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

const route = useRoute()
const platform = computed(() => (route.meta.platform === 'ios' ? 'ios' : 'android'))
const platformLabel = computed(() => (platform.value === 'ios' ? 'iOS' : 'Android'))

const loading = ref(false)
const clearing = ref(false)
const users = ref([])
const minDays = ref(0)
const androidTotal = ref(0)
const iosTotal = ref(0)
const filteredTotal = ref(0)
const currentPage = ref(1)
const pageSize = ref(20)

const formatTime = (t) => {
  if (!t) return '-'
  try { return new Date(t).toLocaleString('zh-CN', { hour12: false }) } catch { return t }
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getInactiveAccounts({
      platform: platform.value,
      minDays: minDays.value,
      page: currentPage.value - 1,
      size: pageSize.value
    })
    users.value = res.users || []
    androidTotal.value = res.androidTotal || 0
    iosTotal.value = res.iosTotal || 0
    filteredTotal.value = res.filteredTotal || 0
  } catch (e) {
    console.error('加载未激活账号失败:', e)
    users.value = []; filteredTotal.value = 0
  } finally {
    loading.value = false
  }
}

const handleQuery = () => { currentPage.value = 1; loadData() }
const handlePageSizeChange = () => { currentPage.value = 1; loadData() }

const handleClear = async () => {
  try {
    await ElMessageBox.confirm(
      `确定清空「${platformLabel.value} + 未激活 ≥ ${minDays.value} 天」的全部 ${filteredTotal.value} 个账号吗？\n此操作不可恢复！`,
      '一键清空未激活账号',
      { type: 'warning', confirmButtonText: '确定清空', cancelButtonText: '取消' }
    )
  } catch { return }

  clearing.value = true
  try {
    const res = await clearInactiveAccounts({ platform: platform.value, minDays: minDays.value })
    ElMessage.success(res.message || `已清空 ${res.deletedCount} 个账号`)
    currentPage.value = 1
    loadData()
  } catch (e) {
    console.error('清空失败:', e)
    ElMessage.error(e.message || '清空失败')
  } finally {
    clearing.value = false
  }
}

// 两个菜单（Android/iOS）复用本组件，切换时 platform 变化需重新拉数据
watch(platform, () => { minDays.value = 0; currentPage.value = 1; loadData() })

onMounted(loadData)
</script>

<style lang="scss" scoped>
.stats-row { margin-bottom: 20px; }
.stat-card {
  .stat-content { text-align: center; padding: 10px 0; }
  .stat-number { font-size: 32px; font-weight: bold; margin-bottom: 5px; }
  .stat-label { font-size: 14px; color: #909399; }
  &.cur .stat-number { color: #f56c6c; }
  &.android .stat-number { color: #67c23a; }
  &.ios .stat-number { color: #409eff; }
}
.action-card {
  margin-bottom: 20px;
  :deep(.el-form-item) { margin-bottom: 12px; }
}
.tip { margin-left: 10px; font-size: 12px; color: #909399; }
.device-id { font-family: monospace; font-size: 12px; color: #606266; }
.pagination { margin-top: 20px; justify-content: flex-end; }
</style>
