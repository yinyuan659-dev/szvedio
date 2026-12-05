<template>
  <div class="page-container">
    <div class="page-header">
      <h2>生成激活码</h2>
    </div>
    
    <el-row :gutter="20">
      <el-col :span="12">
        <el-card>
          <template #header>
            <span>生成激活码</span>
          </template>
          
          <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
            <el-form-item label="码类型" prop="codeType">
              <el-radio-group v-model="form.codeType" @change="onCodeTypeChange">
                <el-radio :value="1">普通激活码 <el-tag size="small">1年</el-tag></el-radio>
                <el-radio :value="2">升级码 <el-tag size="small" type="primary">升级</el-tag></el-radio>
                <el-radio :value="3">日试用码 <el-tag size="small" type="danger">1天</el-tag></el-radio>
                <!-- OTG 等级码 OTG-1~OTG-4：只能在 OTG 专版用，消耗对应等级的 OTG 配额（与主版码分开统计） -->
                <el-radio :value="4">OTG码 <el-tag size="small" type="warning">1年</el-tag></el-radio>
                <!-- OTG 升级码 OTG-2~OTG-4：只能给已开通的 OTG 专版账号升级，消耗 OTG 升级码配额（与主版升级码分开统计） -->
                <el-radio :value="6">OTG升级码 <el-tag size="small" type="warning">升级</el-tag></el-radio>
                <!-- srtapp：SRT码开通 SRT全码（没开通不能推流），消耗 SRT全码配额 -->
                <el-radio :value="5">SRT码 <el-tag size="small" type="success">SRT全码</el-tag></el-radio>
              </el-radio-group>
            </el-form-item>

            <el-form-item v-if="form.codeType === 5">
              <el-alert type="info" :closable="false" show-icon
                title="SRT码：用户在健康养生 App 点「开始运动」后输入，开通 SRT全码（时长按总后台默认）；已开通的可续期叠加。没开通 SRT全码 不能推流。" />
            </el-form-item>
            
            <!-- 普通激活码/日试用码/OTG码：可选level 1-4（OTG码 = OTG-1~OTG-4） -->
            <el-form-item v-else-if="form.codeType !== 2 && form.codeType !== 6" label="等级" prop="level">
              <el-radio-group v-model="form.level">
                <el-radio :value="1">{{ form.codeType === 4 ? 'OTG-1 ' : '' }}高清 <el-tag size="small">等级1</el-tag></el-radio>
                <el-radio :value="2">{{ form.codeType === 4 ? 'OTG-2 ' : '' }}超清 <el-tag size="small" type="info">等级2</el-tag></el-radio>
                <el-radio :value="3">{{ form.codeType === 4 ? 'OTG-3 ' : '' }}超高清 <el-tag size="small" type="success">等级3</el-tag></el-radio>
                <el-radio :value="4">{{ form.codeType === 4 ? 'OTG-4 ' : '' }}超高帧 <el-tag size="small" type="warning">等级4</el-tag></el-radio>
                <el-radio v-if="form.codeType !== 4" :value="5">{{ form.codeType === 3 ? '原画质测试' : LEVEL_NAMES[5] }} <el-tag size="small" type="danger">等级5</el-tag></el-radio>
              </el-radio-group>
              <div v-if="form.codeType === 3" class="tip" style="margin-left: 0;">
                日卡都解锁 1920×1440 / 2K / 4K（到期跟日卡）：原画质测试 = 同 SRT码，不扣流量、不送；高清~超高帧日卡送流量（总后台可调，默认 50GB），推流照常扣。
              </div>
              <div v-if="form.codeType === 4" class="tip" style="margin-left: 0;">OTG码只能在 OTG 专版 App 上开通，普通激活码不能开 OTG。</div>
            </el-form-item>
            
            <!-- OTG 升级码：OTG-2~OTG-4 -->
            <el-form-item v-else-if="form.codeType === 6" label="升级到" prop="level">
              <el-radio-group v-model="form.level">
                <el-radio :value="2">OTG-2 超清 <el-tag size="small" type="info">升到2级</el-tag></el-radio>
                <el-radio :value="3">OTG-3 超高清 <el-tag size="small" type="success">升到3级</el-tag></el-radio>
                <el-radio :value="4">OTG-4 超高帧 <el-tag size="small" type="warning">升到4级</el-tag></el-radio>
              </el-radio-group>
              <div class="tip" style="margin-left: 0;">OTG升级码只能给已开通的 OTG 专版账号用，不改到期时间；可以越级（OTG-1 直接升 OTG-4 用一张 OTG-4 升级码）。主版升级码不能升 OTG。</div>
            </el-form-item>

            <!-- 升级码：只能选择level 2-4 -->
            <el-form-item v-else label="升级到" prop="level">
              <el-radio-group v-model="form.level">
                <el-radio :value="2">超清 <el-tag size="small" type="info">升到2级</el-tag></el-radio>
                <el-radio :value="3">超高清 <el-tag size="small" type="success">升到3级</el-tag></el-radio>
                <el-radio :value="4">超高帧 <el-tag size="small" type="warning">升到4级</el-tag></el-radio>
                <el-radio :value="5">{{ LEVEL_NAMES[5] }} <el-tag size="small" type="danger">升到5级</el-tag></el-radio>
              </el-radio-group>
            </el-form-item>
            
            <el-form-item label="生成数量" prop="count">
              <el-input-number 
                v-model="form.count" 
                :min="1" 
                :max="100"
                controls-position="right"
              />
              <span class="tip">
                当前剩余: {{ currentQuota }}
              </span>
            </el-form-item>
            
            <el-form-item>
              <el-button type="primary" @click="handleGenerate" :loading="loading">
                生成激活码
              </el-button>
            </el-form-item>
          </el-form>
        </el-card>
        
        <!-- 配额说明卡片 -->
        <el-card style="margin-top: 15px">
          <template #header>
            <span>配额说明</span>
          </template>
          <el-descriptions :column="2" size="small" border>
            <el-descriptions-item label="高清配额">{{ quota.sd }}</el-descriptions-item>
            <el-descriptions-item label="超清配额">{{ quota.hd }}</el-descriptions-item>
            <el-descriptions-item label="超高清配额">{{ quota.fhd }}</el-descriptions-item>
            <el-descriptions-item label="超高帧配额">{{ quota.k4 }}</el-descriptions-item>
            <el-descriptions-item :label="LEVEL_NAMES[5] + '配额'">{{ quota.lv5 }}</el-descriptions-item>
            <el-descriptions-item label="超清升级码">{{ quota.upgradeHd }}</el-descriptions-item>
            <el-descriptions-item label="超高清升级码">{{ quota.upgradeFhd }}</el-descriptions-item>
            <el-descriptions-item label="超高帧升级码">{{ quota.upgrade4k }}</el-descriptions-item>
            <el-descriptions-item :label="LEVEL_NAMES[5] + '升级码'">{{ quota.upgradeLv5 }}</el-descriptions-item>
            <el-descriptions-item label="日试用码配额">{{ quota.dailyTrial }}</el-descriptions-item>
            <el-descriptions-item label="OTG-1 高清">{{ quota.otg1 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-2 超清">{{ quota.otg2 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-3 超高清">{{ quota.otg3 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-4 超高帧">{{ quota.otg4 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-2 升级码">{{ quota.otgUpgrade2 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-3 升级码">{{ quota.otgUpgrade3 }}</el-descriptions-item>
            <el-descriptions-item label="OTG-4 升级码">{{ quota.otgUpgrade4 }}</el-descriptions-item>
            <el-descriptions-item label="SRT全码配额">{{ quota.srtFull }}</el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>
      
      <el-col :span="12">
        <el-card v-if="generatedCodes.length > 0">
          <template #header>
            <div style="display: flex; justify-content: space-between; align-items: center">
              <span>生成结果 ({{ generatedCodes.length }} 个{{ lastCodeTypeName }})</span>
              <el-button type="primary" size="small" @click="copyAllCodes">
                <el-icon><DocumentCopy /></el-icon>
                复制全部
              </el-button>
            </div>
          </template>
          
          <div class="codes-list">
            <div 
              v-for="(code, index) in generatedCodes" 
              :key="index"
              class="code-item"
              @click="copyCode(code)"
            >
              <span class="code">{{ code }}</span>
              <el-icon class="copy-icon"><DocumentCopy /></el-icon>
            </div>
          </div>
        </el-card>
        
        <el-card v-else>
          <el-empty description="生成的激活码将显示在这里" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { getMyQuota, generateCodes } from '@/api/agent'
import { LEVEL_NAMES } from '@/utils/levels'
import { ElMessage } from 'element-plus'

const formRef = ref()
const loading = ref(false)
const generatedCodes = ref([])
const lastCodeTypeName = ref('')

const quota = reactive({
  sd: 0,
  hd: 0,
  fhd: 0,
  k4: 0,
  // 3种升级码
  upgradeHd: 0,
  upgradeFhd: 0,
  upgrade4k: 0,
  lv5: 0,
  upgradeLv5: 0,
  dailyTrial: 0,
  otg: 0,
  otg1: 0, otg2: 0, otg3: 0, otg4: 0,
  otgUpgrade2: 0, otgUpgrade3: 0, otgUpgrade4: 0,
  srtFull: 0
})

const form = reactive({
  codeType: 1,  // 1=普通激活码, 2=升级码, 3=日试用码, 4=OTG码(OTG-1~4), 5=SRT码, 6=OTG升级码(OTG-2~4)
  level: 1,     // 1=高清, 2=超清, 3=超高清, 4=超高帧
  count: 1
})

const rules = {
  codeType: [{ required: true, message: '请选择码类型', trigger: 'change' }],
  level: [{ required: true, message: '请选择等级', trigger: 'change' }],
  count: [{ required: true, message: '请输入生成数量', trigger: 'blur' }]
}

// 计算当前选择对应的配额
const currentQuota = computed(() => {
  if (form.codeType === 2) {
    // 升级码按目标等级
    switch (form.level) {
      case 2: return quota.upgradeHd
      case 3: return quota.upgradeFhd
      case 4: return quota.upgrade4k
      case 5: return quota.upgradeLv5
      default: return 0
    }
  }
  if (form.codeType === 3) return quota.dailyTrial   // 日试用码
  if (form.codeType === 4) return quota['otg' + form.level] || 0   // OTG-1~OTG-4
  if (form.codeType === 6) return quota['otgUpgrade' + form.level] || 0   // OTG-2~OTG-4 升级码
  if (form.codeType === 5) return quota.srtFull      // SRT码
  // 普通激活码按等级
  switch (form.level) {
    case 1: return quota.sd
    case 2: return quota.hd
    case 3: return quota.fhd
    case 4: return quota.k4
    case 5: return quota.lv5
    default: return 0
  }
})

const onCodeTypeChange = () => {
  // 升级码默认选择level 2
  if (form.codeType === 2 && form.level < 2) {
    form.level = 2
  }
  // OTG码只有 OTG-1~4
  if (form.codeType === 4 && form.level > 4) {
    form.level = 4
  }
  // OTG升级码只有 OTG-2~4
  if (form.codeType === 6) {
    if (form.level < 2) form.level = 2
    if (form.level > 4) form.level = 4
  }
}

const loadQuota = async () => {
  try {
    const res = await getMyQuota()
    quota.sd = res.quotaSd || 0
    quota.hd = res.quotaHd || 0
    quota.fhd = res.quotaFhd || 0
    quota.k4 = res.quota4k || 0
    // 3种升级码
    quota.upgradeHd = res.quotaUpgradeHd || 0
    quota.upgradeFhd = res.quotaUpgradeFhd || 0
    quota.upgrade4k = res.quotaUpgrade4k || 0
    quota.lv5 = res.quotaLv5 || 0
    quota.upgradeLv5 = res.quotaUpgradeLv5 || 0
    quota.dailyTrial = res.quotaDailyTrial || 0
    quota.otg = res.quotaOtg || 0   // §57.4
    for (let lv = 1; lv <= 4; lv++) quota['otg' + lv] = res['quotaOtg' + lv] || 0
    for (let lv = 2; lv <= 4; lv++) quota['otgUpgrade' + lv] = res['quotaOtgUpgrade' + lv] || 0
    quota.srtFull = res.quotaSrtFull || 0
  } catch (error) {
    console.error('获取配额失败:', error)
  }
}

const getCodeTypeName = (codeType, level) => {
  if (codeType === 2) {
    // 升级码按等级区分
    switch (level) {
      case 2: return '超清升级码'
      case 3: return '超高清升级码'
      case 4: return '超高帧升级码'
      case 5: return LEVEL_NAMES[5] + '升级码'
      default: return '升级码'
    }
  }
  switch (codeType) {
    case 1: return '普通激活码'
    case 3: return level >= 5 ? '原画质测试码' : '日试用码'
    case 4: return 'OTG-' + level + '码'
    case 5: return 'SRT码'
    case 6: return 'OTG-' + level + '升级码'
    default: return '激活码'
  }
}

const handleGenerate = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  
  if (form.count > currentQuota.value) {
    ElMessage.error('配额不足')
    return
  }
  
  loading.value = true
  try {
    const res = await generateCodes({
      level: form.level,
      codeType: form.codeType,
      count: form.count
    })
    generatedCodes.value = res.codes || []
    lastCodeTypeName.value = getCodeTypeName(form.codeType, form.level)
    ElMessage.success(`成功生成 ${generatedCodes.value.length} 个${lastCodeTypeName.value}`)
    loadQuota() // 刷新配额
  } catch (error) {
    console.error('生成失败:', error)
  } finally {
    loading.value = false
  }
}

const copyCode = (code) => {
  navigator.clipboard.writeText(code)
  ElMessage.success('已复制: ' + code)
}

const copyAllCodes = () => {
  const text = generatedCodes.value.join('\n')
  navigator.clipboard.writeText(text)
  ElMessage.success('已复制全部激活码')
}

onMounted(() => {
  loadQuota()
})
</script>

<style scoped lang="scss">
.tip {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}

.codes-list {
  max-height: 400px;
  overflow-y: auto;
  
  .code-item {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: 10px;
    border-bottom: 1px solid #ebeef5;
    cursor: pointer;
    transition: background-color 0.3s;
    
    &:hover {
      background-color: #f5f7fa;
    }
    
    &:last-child {
      border-bottom: none;
    }
    
    .code {
      font-family: monospace;
      font-size: 14px;
      letter-spacing: 1px;
    }
    
    .copy-icon {
      color: #909399;
    }
  }
}
</style>

