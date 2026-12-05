<template>
  <div class="page-container">
    <div class="page-header">
      <el-button @click="$router.back()">
        <el-icon><ArrowLeft /></el-icon>
        返回
      </el-button>
      <h2 class="page-title" style="margin: 0 0 0 20px; border: none; padding: 0;">
        客户详情
      </h2>
    </div>
    
    <el-row :gutter="20">
      <el-col :span="8">
        <el-card>
          <template #header>基本信息</template>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
            <el-descriptions-item label="账号">{{ detail.username }}</el-descriptions-item>
            <el-descriptions-item label="昵称">{{ detail.nickname || '-' }}</el-descriptions-item>
            <el-descriptions-item label="电话">{{ detail.phone || '-' }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="detail.status === 1 ? 'success' : 'danger'">
                {{ detail.status === 1 ? '正常' : '禁用' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">
              {{ formatDate(detail.createdAt) }}
            </el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>
      
      <el-col :span="16">
        <el-card>
          <template #header>普通激活码配额</template>
          <el-row :gutter="15">
            <el-col :span="6">
              <div class="stat-box sd">
                <div class="stat-value">{{ detail.quotaSd || 0 }}</div>
                <div class="stat-label">高清余额</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box hd">
                <div class="stat-value">{{ detail.quotaHd || 0 }}</div>
                <div class="stat-label">超清余额</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box fhd">
                <div class="stat-value">{{ detail.quotaFhd || 0 }}</div>
                <div class="stat-label">超高清余额</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box k4">
                <div class="stat-value">{{ detail.quota4k || 0 }}</div>
                <div class="stat-label">超高帧余额</div>
              </div>
            </el-col>
            <el-col :span="6" style="margin-top: 15px">
              <div class="stat-box k4">
                <div class="stat-value">{{ detail.quotaLv5 || 0 }}</div>
                <div class="stat-label">{{ LEVEL_NAMES[5] }}余额</div>
              </div>
            </el-col>
          </el-row>
        </el-card>
        
        <el-card style="margin-top: 15px">
          <template #header>升级码配额（4种等级）</template>
          <el-row :gutter="15">
            <el-col :span="6">
              <div class="stat-box upgrade-hd">
                <div class="stat-value">{{ detail.quotaUpgradeHd || 0 }}</div>
                <div class="stat-label">超清升级码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box upgrade-fhd">
                <div class="stat-value">{{ detail.quotaUpgradeFhd || 0 }}</div>
                <div class="stat-label">超高清升级码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box upgrade-4k">
                <div class="stat-value">{{ detail.quotaUpgrade4k || 0 }}</div>
                <div class="stat-label">超高帧升级码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box upgrade-4k">
                <div class="stat-value">{{ detail.quotaUpgradeLv5 || 0 }}</div>
                <div class="stat-label">{{ LEVEL_NAMES[5] }}升级码</div>
              </div>
            </el-col>
          </el-row>
        </el-card>
        
        <!-- OTG 专版：等级码 OTG-1~4（配额类型 13~16）+ 升级码 OTG-2~4（20~22），和主版配额分开扣、分开统计 -->
        <el-card style="margin-top: 15px">
          <template #header>OTG 配额（只用于 OTG 专版账号）</template>
          <el-row :gutter="15">
            <el-col :span="6" v-for="lv in [1, 2, 3, 4]" :key="'otg' + lv">
              <div class="stat-box hd">
                <div class="stat-value">{{ detail['quotaOtg' + lv] || 0 }}</div>
                <div class="stat-label">OTG-{{ lv }} 余额</div>
              </div>
            </el-col>
            <el-col :span="6" v-for="lv in [2, 3, 4]" :key="'otgup' + lv" style="margin-top: 15px">
              <div class="stat-box upgrade-hd">
                <div class="stat-value">{{ detail['quotaOtgUpgrade' + lv] || 0 }}</div>
                <div class="stat-label">OTG-{{ lv }} 升级码</div>
              </div>
            </el-col>
          </el-row>
        </el-card>

        <el-card style="margin-top: 15px">
          <template #header>其他特殊码配额</template>
          <el-row :gutter="15">
            <el-col :span="12">
              <div class="stat-box daily">
                <div class="stat-value">{{ detail.quotaDailyTrial || 0 }}</div>
                <div class="stat-label">日试用码余额</div>
              </div>
            </el-col>
            <el-col :span="12">
              <div class="stat-box transfer">
                <div class="stat-value">{{ detail.quotaTransfer || 0 }}</div>
                <div class="stat-label">移机码余额</div>
              </div>
            </el-col>
          </el-row>
        </el-card>
        
        <el-card style="margin-top: 15px">
          <template #header>激活码统计</template>
          <el-row :gutter="20">
            <el-col :span="6">
              <div class="stat-box success">
                <div class="stat-value">{{ detail.unusedCodes || 0 }}</div>
                <div class="stat-label">未使用码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box">
                <div class="stat-value">{{ detail.usedCodes || 0 }}</div>
                <div class="stat-label">已使用码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box danger">
                <div class="stat-value">{{ detail.expiredCodes || 0 }}</div>
                <div class="stat-label">已过期码</div>
              </div>
            </el-col>
            <el-col :span="6">
              <div class="stat-box primary">
                <div class="stat-value">{{ detail.successActivations || 0 }}</div>
                <div class="stat-label">成功激活</div>
              </div>
            </el-col>
          </el-row>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { getAgentDetail } from '@/api/admin'
import { LEVEL_NAMES } from '@/utils/levels'

const route = useRoute()
const detail = ref({})

const loadDetail = async () => {
  try {
    detail.value = await getAgentDetail(route.params.id)
  } catch (e) {
    console.error(e)
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadDetail()
})
</script>

<style lang="scss" scoped>
.page-header {
  display: flex;
  align-items: center;
  margin-bottom: 20px;
}

.stat-box {
  text-align: center;
  padding: 20px;
  border-radius: 8px;
  background: #f5f7fa;
  
  .stat-value {
    font-size: 28px;
    font-weight: bold;
    color: #303133;
  }
  
  .stat-label {
    font-size: 12px;
    color: #909399;
    margin-top: 5px;
  }
  
  &.sd {
    background: linear-gradient(135deg, #e8e8e8, #c0c0c0);
    .stat-value { color: #606266; }
  }
  
  &.hd {
    background: linear-gradient(135deg, #409eff, #66b1ff);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.fhd {
    background: linear-gradient(135deg, #67c23a, #85ce61);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.k4 {
    background: linear-gradient(135deg, #ffd700, #ff8c00);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.upgrade-hd {
    background: linear-gradient(135deg, #409eff, #79bbff);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.upgrade-fhd {
    background: linear-gradient(135deg, #67c23a, #85ce61);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.upgrade-4k {
    background: linear-gradient(135deg, #ffd700, #ff8c00);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.daily {
    background: linear-gradient(135deg, #f56c6c, #f89898);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.transfer {
    background: linear-gradient(135deg, #67c23a, #85ce61);
    .stat-value { color: #fff; }
    .stat-label { color: rgba(255,255,255,0.8); }
  }
  
  &.success {
    background: #e1f3d8;
    .stat-value { color: #67c23a; }
  }
  
  &.danger {
    background: #fde2e2;
    .stat-value { color: #f56c6c; }
  }
  
  &.primary {
    background: #ecf5ff;
    .stat-value { color: #409eff; }
  }
  
  &.info {
    background: #f4f4f5;
    .stat-value { color: #909399; }
  }
  
  &.warning {
    background: #fdf6ec;
    .stat-value { color: #e6a23c; }
  }
}
</style>

