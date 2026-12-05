<template>
  <div class="page-container">
    <div class="page-header">
      <h2>我的配额</h2>
      <el-button type="primary" @click="refreshData" :loading="loading">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
    </div>
    
    <!-- 普通激活码配额（4个等级） -->
    <h3 class="section-title">普通激活码配额</h3>
    <el-row :gutter="20">
      <el-col :span="6">
        <el-card class="quota-card sd">
          <template #header>
            <div class="card-header">
              <span>高清配额</span>
              <el-tag size="small">等级1</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.sd }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalSd || 0 }}</span>
            <span>已用: {{ (quota.totalSd || 0) - quota.sd }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="6">
        <el-card class="quota-card hd">
          <template #header>
            <div class="card-header">
              <span>超清配额</span>
              <el-tag size="small" type="info">等级2</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.hd }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalHd || 0 }}</span>
            <span>已用: {{ (quota.totalHd || 0) - quota.hd }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="6">
        <el-card class="quota-card fhd">
          <template #header>
            <div class="card-header">
              <span>超高清配额</span>
              <el-tag size="small" type="success">等级3</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.fhd }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalFhd || 0 }}</span>
            <span>已用: {{ (quota.totalFhd || 0) - quota.fhd }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="6">
        <el-card class="quota-card k4">
          <template #header>
            <div class="card-header">
              <span>超高帧配额</span>
              <el-tag size="small" type="warning">等级4</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.k4 }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.total4k || 0 }}</span>
            <span>已用: {{ (quota.total4k || 0) - quota.k4 }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <!-- 升级码配额（3种等级） -->
    <h3 class="section-title" style="margin-top: 20px">升级码配额</h3>
    <el-row :gutter="20">
      <el-col :span="8">
        <el-card class="quota-card upgrade-hd">
          <template #header>
            <div class="card-header">
              <span>超清升级码</span>
              <el-tag size="small" type="info">升到2级</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.upgradeHd }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalUpgradeHd || 0 }}</span>
            <span>已用: {{ (quota.totalUpgradeHd || 0) - quota.upgradeHd }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="8">
        <el-card class="quota-card upgrade-fhd">
          <template #header>
            <div class="card-header">
              <span>超高清升级码</span>
              <el-tag size="small" type="success">升到3级</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.upgradeFhd }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalUpgradeFhd || 0 }}</span>
            <span>已用: {{ (quota.totalUpgradeFhd || 0) - quota.upgradeFhd }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="8">
        <el-card class="quota-card upgrade-4k">
          <template #header>
            <div class="card-header">
              <span>超高帧升级码</span>
              <el-tag size="small" type="warning">升到4级</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.upgrade4k }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalUpgrade4k || 0 }}</span>
            <span>已用: {{ (quota.totalUpgrade4k || 0) - quota.upgrade4k }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <!-- 第 5 级（超超高帧，名字总后台可改）激活码 / 升级码配额 -->
    <h3 class="section-title" style="margin-top: 20px">{{ LEVEL_NAMES[5] }}配额</h3>
    <el-row :gutter="20">
      <el-col :span="12">
        <el-card class="quota-card k4">
          <template #header>
            <div class="card-header">
              <span>{{ LEVEL_NAMES[5] }}配额</span>
              <el-tag size="small" type="danger">等级5</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.lv5 }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card class="quota-card upgrade-4k">
          <template #header>
            <div class="card-header">
              <span>{{ LEVEL_NAMES[5] }}升级码</span>
              <el-tag size="small" type="danger">升到5级</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.upgradeLv5 }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- PC端配额 -->
    <h3 class="section-title" style="margin-top: 20px">PC端配额</h3>
    <el-row :gutter="20">
      <el-col :span="24">
        <el-card class="quota-card pc-supreme">
          <template #header>
            <div class="card-header">
              <span>PC至尊版配额</span>
              <el-tag size="small" type="danger">升级PC</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.pcSupreme }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalPcSupreme || 0 }}</span>
            <span>已用: {{ (quota.totalPcSupreme || 0) - quota.pcSupreme }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <!-- 其他特殊码配额 -->
    <h3 class="section-title" style="margin-top: 20px">其他特殊码配额</h3>
    <el-row :gutter="20">
      <el-col :span="8">
        <el-card class="quota-card daily">
          <template #header>
            <div class="card-header">
              <span>日试用码配额</span>
              <el-tag size="small" type="danger">1天</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.dailyTrial }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalDailyTrial || 0 }}</span>
            <span>已用: {{ (quota.totalDailyTrial || 0) - quota.dailyTrial }}</span>
          </div>
        </el-card>
      </el-col>
      
      <el-col :span="8">
        <el-card class="quota-card transfer">
          <template #header>
            <div class="card-header">
              <span>移机码配额</span>
              <el-tag size="small" type="success">迁移</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.transfer }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
          <div class="quota-footer" v-if="false">
            <span>累计: {{ quota.totalTransfer || 0 }}</span>
            <span>已用: {{ (quota.totalTransfer || 0) - quota.transfer }}</span>
          </div>
        </el-card>
      </el-col>
      
      <!-- OTG 等级码配额 OTG-1~OTG-4（只能在 OTG 专版用，与主版码分开统计） -->
      <el-col :span="8">
        <el-card class="quota-card otg">
          <template #header>
            <div class="card-header">
              <span>OTG码配额</span>
              <el-tag size="small" type="warning">OTG-1~4</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number" style="font-size: 20px;">{{ quota.otg1 }} / {{ quota.otg2 }} / {{ quota.otg3 }} / {{ quota.otg4 }}</div>
            <div class="quota-label">高清 / 超清 / 超高清 / 超高帧</div>
          </div>
        </el-card>
      </el-col>
      <!-- OTG 升级码配额 OTG-2~OTG-4（OTG 专版账号升级用，与主版升级码分开统计；可越级） -->
      <el-col :span="8">
        <el-card class="quota-card otg">
          <template #header>
            <div class="card-header">
              <span>OTG升级码配额</span>
              <el-tag size="small" type="warning">升到 OTG-2~4</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number" style="font-size: 20px;">{{ quota.otgUpgrade2 }} / {{ quota.otgUpgrade3 }} / {{ quota.otgUpgrade4 }}</div>
            <div class="quota-label">升到超清 / 超高清 / 超高帧</div>
          </div>
        </el-card>
      </el-col>
      <!-- SRT全码配额（生成 SRT码 / 开通 SRT全码 消耗） -->
      <el-col :span="8">
        <el-card class="quota-card otg">
          <template #header>
            <div class="card-header">
              <span>SRT全码配额</span>
              <el-tag size="small" type="success">SRT</el-tag>
            </div>
          </template>
          <div class="quota-content">
            <div class="quota-number">{{ quota.srtFull }}</div>
            <div class="quota-label">剩余数量</div>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <el-card class="info-card" style="margin-top: 20px">
      <template #header>
        <span>账号信息</span>
      </template>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户名">{{ userStore.username }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ userStore.nickname || '-' }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag type="success">正常</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="注册时间">{{ formatDate(quota.createdAt) }}</el-descriptions-item>
      </el-descriptions>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useUserStore } from '@/stores/user'
import { getMyQuota } from '@/api/agent'
import { ElMessage } from 'element-plus'
import { LEVEL_NAMES } from '@/utils/levels'

const userStore = useUserStore()
const loading = ref(false)
const quota = reactive({
  // 4个等级（普通激活码）
  sd: 0,
  hd: 0,
  fhd: 0,
  k4: 0,
  totalSd: 0,
  totalHd: 0,
  totalFhd: 0,
  total4k: 0,
  // 3种升级码配额
  upgradeHd: 0,      // 超清升级码
  upgradeFhd: 0,     // 超高清升级码
  upgrade4k: 0,      // 超高帧升级码
  totalUpgradeHd: 0,
  totalUpgradeFhd: 0,
  totalUpgrade4k: 0,
  // 第 5 级
  lv5: 0,
  upgradeLv5: 0,
  // 其他特殊码
  dailyTrial: 0,
  totalDailyTrial: 0,
  transfer: 0,
  totalTransfer: 0,
  otg: 0,          // §57.4 OTG码
  srtFull: 0,      // SRT全码配额
  otg1: 0, otg2: 0, otg3: 0, otg4: 0,   // OTG-1~OTG-4
  otgUpgrade2: 0, otgUpgrade3: 0, otgUpgrade4: 0,   // OTG-2~OTG-4 升级码
  totalOtg: 0,
  // PC端配额
  pcSupreme: 0,
  totalPcSupreme: 0,
  // 账号信息
  createdAt: ''
})

const refreshData = async () => {
  loading.value = true
  try {
    const res = await getMyQuota()
    // 普通激活码配额
    quota.sd = res.quotaSd || 0
    quota.hd = res.quotaHd || 0
    quota.fhd = res.quotaFhd || 0
    quota.k4 = res.quota4k || 0
    quota.totalSd = res.totalSd || 0
    quota.totalHd = res.totalHd || 0
    quota.totalFhd = res.totalFhd || 0
    quota.total4k = res.total4k || 0
    // 3种升级码配额
    quota.upgradeHd = res.quotaUpgradeHd || 0
    quota.upgradeFhd = res.quotaUpgradeFhd || 0
    quota.upgrade4k = res.quotaUpgrade4k || 0
    quota.totalUpgradeHd = res.totalUpgradeHd || 0
    quota.totalUpgradeFhd = res.totalUpgradeFhd || 0
    quota.totalUpgrade4k = res.totalUpgrade4k || 0
    quota.lv5 = res.quotaLv5 || 0
    quota.upgradeLv5 = res.quotaUpgradeLv5 || 0
    // 其他特殊码
    quota.dailyTrial = res.quotaDailyTrial || 0
    quota.totalDailyTrial = res.totalDailyTrial || 0
    quota.transfer = res.quotaTransfer || 0
    quota.totalTransfer = res.totalTransfer || 0
    // §57.4 OTG码
    quota.otg = res.quotaOtg || 0
    quota.srtFull = res.quotaSrtFull || 0
    for (let lv = 1; lv <= 4; lv++) quota['otg' + lv] = res['quotaOtg' + lv] || 0
    for (let lv = 2; lv <= 4; lv++) quota['otgUpgrade' + lv] = res['quotaOtgUpgrade' + lv] || 0
    quota.totalOtg = res.totalOtg || 0
    // PC端配额
    quota.pcSupreme = res.quotaPcSupreme || 0
    quota.totalPcSupreme = res.totalPcSupreme || 0
    quota.createdAt = res.createdAt || ''
  } catch (error) {
    ElMessage.error('获取配额信息失败')
  } finally {
    loading.value = false
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  refreshData()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  
  h2 {
    margin: 0;
  }
}

.section-title {
  font-size: 16px;
  color: #606266;
  margin-bottom: 15px;
}

.quota-card {
  &.sd {
    .quota-number { color: #909399; }
  }
  
  &.hd {
    .quota-number { color: #409eff; }
  }
  
  &.fhd {
    .quota-number { color: #67c23a; }
  }
  
  &.k4 {
    .quota-number { color: #e6a23c; }
  }
  
  &.upgrade-hd {
    .quota-number { color: #409eff; }
  }
  
  &.upgrade-fhd {
    .quota-number { color: #67c23a; }
  }
  
  &.upgrade-4k {
    .quota-number { color: #e6a23c; }
  }
  
  &.daily {
    .quota-number { color: #f56c6c; }
  }
  
  &.transfer {
    .quota-number { color: #67c23a; }
  }
  
  &.pc-supreme {
    .quota-number { color: #e63946; }
  }
  
  /* §57.4 OTG码 */
  &.otg {
    .quota-number { color: #7c3aed; }
  }
  
  .card-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  
  .quota-content {
    text-align: center;
    padding: 15px 0;
    
    .quota-number {
      font-size: 36px;
      font-weight: bold;
    }
    
    .quota-label {
      color: #909399;
      margin-top: 8px;
      font-size: 13px;
    }
  }
  
  .quota-footer {
    display: flex;
    justify-content: space-between;
    color: #909399;
    font-size: 12px;
    border-top: 1px solid #ebeef5;
    padding-top: 12px;
  }
}
</style>
