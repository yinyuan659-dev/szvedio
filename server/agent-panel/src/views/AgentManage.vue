<template>
  <div class="page-container">
    <div class="page-header">
      <h2>代理管理</h2>
      <el-button type="primary" @click="refreshAll" :loading="loading">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
    </div>

    <el-tabs v-model="activeTab" type="border-card">
      <!-- Tab 1: 查看管理的代理配额 -->
      <el-tab-pane label="查看代理" name="view">
        <div style="margin-bottom: 15px;">
          <span style="font-size: 14px; color: #606266;">
            当前管理 <strong>{{ managedAgents.length }}</strong> 个代理
          </span>
          <span style="font-size: 12px; color: #909399; margin-left: 10px;">
            （管理列表由总后台指定）
          </span>
        </div>
        
        <el-table :data="managedAgents" v-loading="loading" stripe>
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="username" label="账号" width="100" />
          <el-table-column prop="nickname" label="昵称" width="100" />
          <el-table-column prop="phone" label="电话" width="120" />
          <el-table-column label="高清" width="60">
            <template #default="{ row }">
              <span class="quota-sd">{{ row.quotaSd || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超清" width="60">
            <template #default="{ row }">
              <span class="quota-hd">{{ row.quotaHd || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超高清" width="70">
            <template #default="{ row }">
              <span class="quota-fhd">{{ row.quotaFhd || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超高帧" width="70">
            <template #default="{ row }">
              <span class="quota-4k">{{ row.quota4k || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超清升级" width="80">
            <template #default="{ row }">
              <span class="quota-upgrade-hd">{{ row.quotaUpgradeHd || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超高清升级" width="90">
            <template #default="{ row }">
              <span class="quota-upgrade-fhd">{{ row.quotaUpgradeFhd || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="超高帧升级" width="90">
            <template #default="{ row }">
              <span class="quota-upgrade-4k">{{ row.quotaUpgrade4k || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="LEVEL_NAMES[5]" width="80">
            <template #default="{ row }">
              <span class="quota-4k">{{ row.quotaLv5 || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="LEVEL_NAMES[5] + '升级'" width="100">
            <template #default="{ row }">
              <span class="quota-upgrade-4k">{{ row.quotaUpgradeLv5 || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="日试用" width="70">
            <template #default="{ row }">
              <span class="quota-daily">{{ row.quotaDailyTrial || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="移机" width="60">
            <template #default="{ row }">
              <span class="quota-transfer">{{ row.quotaTransfer || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="PC至尊" width="80">
            <template #default="{ row }">
              <span class="quota-pc-supreme">{{ row.quotaPcSupreme || 0 }}</span>
            </template>
          </el-table-column>
          <!-- OTG 专版配额：等级码 OTG-1~4、升级码 OTG-2~4（和主版配额分开） -->
          <el-table-column label="OTG 1/2/3/4" width="110">
            <template #default="{ row }">
              <span>{{ row.quotaOtg1 || 0 }}/{{ row.quotaOtg2 || 0 }}/{{ row.quotaOtg3 || 0 }}/{{ row.quotaOtg4 || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="OTG升级 2/3/4" width="115">
            <template #default="{ row }">
              <span>{{ row.quotaOtgUpgrade2 || 0 }}/{{ row.quotaOtgUpgrade3 || 0 }}/{{ row.quotaOtgUpgrade4 || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" size="small" @click="showTransferDialog(row)">
                转码
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        
        <el-empty v-if="!loading && managedAgents.length === 0" description="暂无管理的代理，请联系总后台添加" />
      </el-tab-pane>
      
      <!-- Tab 2: 转移配额 -->
      <el-tab-pane label="转移配额" name="transfer">
        <el-card>
          <template #header>
            <span>向管理的代理转移配额</span>
          </template>
          
          <el-form ref="transferFormRef" :model="transferForm" :rules="transferRules" label-width="120px" style="max-width: 600px;">
            <el-form-item label="目标代理" prop="toAgentId">
              <el-select v-model="transferForm.toAgentId" placeholder="请选择代理" style="width: 100%">
                <el-option
                  v-for="agent in managedAgents"
                  :key="agent.id"
                  :label="(agent.nickname || agent.username) + ' (' + agent.username + ')'"
                  :value="agent.id"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="配额类型" prop="quotaType">
              <el-select v-model="transferForm.quotaType" placeholder="请选择配额类型" style="width: 100%">
                <el-option-group label="普通激活码">
                  <el-option :value="1" label="高清配额 (等级1)" />
                  <el-option :value="2" label="超清配额 (等级2)" />
                  <el-option :value="3" label="超高清配额 (等级3)" />
                  <el-option :value="4" label="超高帧配额 (等级4)" />
                  <el-option :value="17" :label="LEVEL_NAMES[5] + '配额 (等级5)'" />
                </el-option-group>
                <el-option-group label="升级码">
                  <el-option :value="5" label="超清升级码 (升到2级)" />
                  <el-option :value="6" label="超高清升级码 (升到3级)" />
                  <el-option :value="7" label="超高帧升级码 (升到4级)" />
                  <el-option :value="18" :label="LEVEL_NAMES[5] + '升级码 (升到5级)'" />
                </el-option-group>
                <el-option-group label="OTG 等级码">
                  <el-option :value="13" label="OTG-1 高清" />
                  <el-option :value="14" label="OTG-2 超清" />
                  <el-option :value="15" label="OTG-3 超高清" />
                  <el-option :value="16" label="OTG-4 超高帧" />
                </el-option-group>
                <el-option-group label="OTG 升级码">
                  <el-option :value="20" label="OTG-2 升级码 (升到 OTG-2)" />
                  <el-option :value="21" label="OTG-3 升级码 (升到 OTG-3)" />
                  <el-option :value="22" label="OTG-4 升级码 (升到 OTG-4)" />
                </el-option-group>
                <el-option-group label="其他">
                  <el-option :value="8" label="日试用码配额" />
                  <el-option :value="9" label="移机码配额" />
                  <el-option :value="12" label="SRT全码配额" />
                </el-option-group>
                <el-option-group label="PC端">
                  <el-option :value="10" label="PC至尊版配额" />
                  <el-option :value="19" label="PC原画质配额" />
                </el-option-group>
              </el-select>
            </el-form-item>
            <el-form-item label="转移数量" prop="amount">
              <el-input-number v-model="transferForm.amount" :min="1" :max="10000" />
              <span class="tip">
                我的剩余: {{ myCurrentQuota }}
              </span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleTransferQuota" :loading="transferring">
                确认转移
              </el-button>
            </el-form-item>
          </el-form>
          
          <el-alert type="info" :closable="false" style="margin-top: 20px">
            <template #title>
              <strong>转码说明</strong>
            </template>
            <p>• 转移后，您的对应配额将减少，目标代理的配额将增加</p>
            <p>• 转移操作不可撤销，请仔细核实后操作</p>
            <p>• 只能向您管理列表中的代理转移配额</p>
          </el-alert>
        </el-card>
      </el-tab-pane>
    </el-tabs>
    
    <!-- 快捷转码对话框 -->
    <el-dialog v-model="quickTransferVisible" title="转移配额" width="500px">
      <el-form ref="quickTransferFormRef" :model="quickTransferForm" :rules="transferRules" label-width="120px">
        <el-form-item label="目标代理">
          <el-input :value="currentAgent?.nickname || currentAgent?.username" disabled />
        </el-form-item>
        <el-form-item label="配额类型" prop="quotaType">
          <el-select v-model="quickTransferForm.quotaType" placeholder="请选择配额类型" style="width: 100%">
            <el-option-group label="普通激活码">
              <el-option :value="1" label="高清配额 (等级1)" />
              <el-option :value="2" label="超清配额 (等级2)" />
              <el-option :value="3" label="超高清配额 (等级3)" />
              <el-option :value="4" label="超高帧配额 (等级4)" />
              <el-option :value="17" :label="LEVEL_NAMES[5] + '配额 (等级5)'" />
            </el-option-group>
            <el-option-group label="升级码">
              <el-option :value="5" label="超清升级码 (升到2级)" />
              <el-option :value="6" label="超高清升级码 (升到3级)" />
              <el-option :value="7" label="超高帧升级码 (升到4级)" />
              <el-option :value="18" :label="LEVEL_NAMES[5] + '升级码 (升到5级)'" />
            </el-option-group>
            <el-option-group label="OTG 等级码">
              <el-option :value="13" label="OTG-1 高清" />
              <el-option :value="14" label="OTG-2 超清" />
              <el-option :value="15" label="OTG-3 超高清" />
              <el-option :value="16" label="OTG-4 超高帧" />
            </el-option-group>
            <el-option-group label="OTG 升级码">
              <el-option :value="20" label="OTG-2 升级码 (升到 OTG-2)" />
              <el-option :value="21" label="OTG-3 升级码 (升到 OTG-3)" />
              <el-option :value="22" label="OTG-4 升级码 (升到 OTG-4)" />
            </el-option-group>
            <el-option-group label="其他">
              <el-option :value="8" label="日试用码配额" />
              <el-option :value="9" label="移机码配额" />
              <el-option :value="12" label="SRT全码配额" />
            </el-option-group>
            <el-option-group label="PC端">
              <el-option :value="10" label="PC至尊版配额" />
              <el-option :value="19" label="PC原画质配额" />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="转移数量" prop="amount">
          <el-input-number v-model="quickTransferForm.amount" :min="1" :max="10000" />
          <span class="tip">
            我的剩余: {{ myQuickCurrentQuota }}
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="quickTransferVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferring" @click="handleQuickTransfer">确认转移</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, computed, onMounted } from 'vue'
import { getManagedAgents, transferQuotaToAgent, getMyQuota } from '@/api/agent'
import { ElMessage, ElMessageBox } from 'element-plus'

const loading = ref(false)
const transferring = ref(false)
const activeTab = ref('view')
const managedAgents = ref([])

// 我的配额
const myQuota = reactive({
  sd: 0, hd: 0, fhd: 0, k4: 0,
  upgradeHd: 0, upgradeFhd: 0, upgrade4k: 0,
  dailyTrial: 0, transfer: 0, pcSupreme: 0,
  srtFull: 0, pcOriginal: 0
})

// 转移表单
const transferFormRef = ref()
const transferForm = reactive({
  toAgentId: null,
  quotaType: 1,
  amount: 1
})
const transferRules = {
  toAgentId: [{ required: true, message: '请选择目标代理', trigger: 'change' }],
  quotaType: [{ required: true, message: '请选择配额类型', trigger: 'change' }],
  amount: [{ required: true, message: '请输入转移数量', trigger: 'blur' }]
}

// 快捷转码
const quickTransferVisible = ref(false)
const quickTransferFormRef = ref()
const currentAgent = ref(null)
const quickTransferForm = reactive({
  quotaType: 1,
  amount: 1
})

// 计算我的当前选择类型的配额
const getQuotaByType = (quotaType) => {
  switch (quotaType) {
    case 1: return myQuota.sd
    case 2: return myQuota.hd
    case 3: return myQuota.fhd
    case 4: return myQuota.k4
    case 5: return myQuota.upgradeHd
    case 6: return myQuota.upgradeFhd
    case 7: return myQuota.upgrade4k
    case 8: return myQuota.dailyTrial
    case 9: return myQuota.transfer
    case 10: return myQuota.pcSupreme
    case 13: case 14: case 15: case 16: return myQuota['otg' + (quotaType - 12)] || 0
    case 20: case 21: case 22: return myQuota['otgUpgrade' + (quotaType - 18)] || 0
    case 17: return myQuota.lv5 || 0
    case 18: return myQuota.upgradeLv5 || 0
    case 12: return myQuota.srtFull || 0
    case 19: return myQuota.pcOriginal || 0
    default: return 0
  }
}

const myCurrentQuota = computed(() => getQuotaByType(transferForm.quotaType))
const myQuickCurrentQuota = computed(() => getQuotaByType(quickTransferForm.quotaType))

const loadMyQuota = async () => {
  try {
    const res = await getMyQuota()
    myQuota.sd = res.quotaSd || 0
    myQuota.hd = res.quotaHd || 0
    myQuota.fhd = res.quotaFhd || 0
    myQuota.k4 = res.quota4k || 0
    myQuota.upgradeHd = res.quotaUpgradeHd || 0
    myQuota.upgradeFhd = res.quotaUpgradeFhd || 0
    myQuota.upgrade4k = res.quotaUpgrade4k || 0
    myQuota.dailyTrial = res.quotaDailyTrial || 0
    myQuota.transfer = res.quotaTransfer || 0
    myQuota.pcSupreme = res.quotaPcSupreme || 0
    for (let lv = 1; lv <= 4; lv++) myQuota['otg' + lv] = res['quotaOtg' + lv] || 0
    for (let lv = 2; lv <= 4; lv++) myQuota['otgUpgrade' + lv] = res['quotaOtgUpgrade' + lv] || 0
    myQuota.lv5 = res.quotaLv5 || 0
    myQuota.upgradeLv5 = res.quotaUpgradeLv5 || 0
    myQuota.srtFull = res.quotaSrtFull || 0
    myQuota.pcOriginal = res.quotaPcOriginal || 0
  } catch (e) {
    console.error(e)
  }
}

const loadManagedAgents = async () => {
  loading.value = true
  try {
    managedAgents.value = await getManagedAgents()
  } catch (e) {
    console.error(e)
    managedAgents.value = []
  } finally {
    loading.value = false
  }
}

const refreshAll = () => {
  loadManagedAgents()
  loadMyQuota()
}

// 转码
const showTransferDialog = (agent) => {
  currentAgent.value = agent
  quickTransferForm.quotaType = 1
  quickTransferForm.amount = 1
  quickTransferVisible.value = true
}

const handleTransferQuota = async () => {
  const valid = await transferFormRef.value.validate().catch(() => false)
  if (!valid) return
  
  if (transferForm.amount > myCurrentQuota.value) {
    ElMessage.error('配额不足')
    return
  }
  
  try {
    await ElMessageBox.confirm(
      `确定要转移 ${transferForm.amount} 个配额给目标代理吗？此操作不可撤销。`,
      '确认转移',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  
  transferring.value = true
  try {
    await transferQuotaToAgent({
      toAgentId: transferForm.toAgentId,
      quotaType: transferForm.quotaType,
      amount: transferForm.amount
    })
    ElMessage.success('配额转移成功')
    loadMyQuota()
    loadManagedAgents()
  } catch (e) {
    console.error(e)
  } finally {
    transferring.value = false
  }
}

const handleQuickTransfer = async () => {
  const valid = await quickTransferFormRef.value.validate().catch(() => false)
  if (!valid) return
  
  if (quickTransferForm.amount > myQuickCurrentQuota.value) {
    ElMessage.error('配额不足')
    return
  }
  
  const targetName = currentAgent.value?.nickname || currentAgent.value?.username
  try {
    await ElMessageBox.confirm(
      `确定要转移 ${quickTransferForm.amount} 个配额给 ${targetName} 吗？此操作不可撤销。`,
      '确认转移',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  
  transferring.value = true
  try {
    await transferQuotaToAgent({
      toAgentId: currentAgent.value.id,
      quotaType: quickTransferForm.quotaType,
      amount: quickTransferForm.amount
    })
    ElMessage.success('配额转移成功')
    quickTransferVisible.value = false
    loadMyQuota()
    loadManagedAgents()
  } catch (e) {
    console.error(e)
  } finally {
    transferring.value = false
  }
}

onMounted(() => {
  loadManagedAgents()
  loadMyQuota()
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

.tip {
  margin-left: 10px;
  color: #e6a23c;
  font-size: 12px;
  font-weight: bold;
}

.quota-sd { color: #909399; font-weight: bold; }
.quota-hd { color: #409eff; font-weight: bold; }
.quota-fhd { color: #67c23a; font-weight: bold; }
.quota-4k { color: #e6a23c; font-weight: bold; }
.quota-upgrade-hd { color: #409eff; font-weight: bold; }
.quota-upgrade-fhd { color: #67c23a; font-weight: bold; }
.quota-upgrade-4k { color: #e6a23c; font-weight: bold; }
.quota-daily { color: #f56c6c; font-weight: bold; }
.quota-transfer { color: #67c23a; font-weight: bold; }
.quota-pc-supreme { color: #e63946; font-weight: bold; }
</style>
