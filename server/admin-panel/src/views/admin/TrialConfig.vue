<template>
  <div class="trial-config">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>试用配置</span>
          <el-button :loading="loading" size="small" @click="loadConfig">刷新</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="说明"
        class="tip-alert"
      >
        <div>未激活的设备端（iOS）用户每天有若干次试用机会，仅在推流时按秒消耗时间。</div>
        <div>· <b>试用次数</b>：每天允许的试用次数（阶段数）。</div>
        <div>· <b>第1次时长</b>：首次试用的分钟数。</div>
        <div>· <b>其余每次时长</b>：第2次起每次的分钟数。</div>
        <div style="color:#e6a23c;">⚠️ 保存后会立即重置所有未激活账号的当天试用进度（回到第1次、0秒）。</div>
      </el-alert>

      <el-form :model="form" label-width="140px" class="config-form" v-loading="loading">
        <el-form-item label="试用次数">
          <el-input-number v-model="form.stageCount" :min="1" :max="100" :step="1" />
          <span class="form-tip">每天允许试用的次数（1-100）</span>
        </el-form-item>

        <el-form-item label="第1次时长（分钟）">
          <el-input-number v-model="form.stage1Minutes" :min="1" :max="1440" :step="1" />
          <span class="form-tip">首次试用时长</span>
        </el-form-item>

        <el-form-item label="其余每次时长（分钟）">
          <el-input-number v-model="form.otherStageMinutes" :min="1" :max="1440" :step="1" />
          <span class="form-tip">第2次起每次的试用时长</span>
        </el-form-item>

        <el-form-item label="每日总时长">
          <el-tag type="success" size="large">{{ totalDailyMinutes }} 分钟</el-tag>
          <span class="form-tip">= 第1次时长 + 其余每次时长 ×（次数 - 1）</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="saving" @click="handleSave">保存配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="daily-card">
      <template #header>
        <div class="card-header">
          <span>OTG试用配置</span>
          <el-button :loading="otgLoading" size="small" @click="loadOtgConfig">刷新</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="说明"
        class="tip-alert"
      >
        <div>OTG 专版（金凤凰OTG）每日免费额度，机制与上面的试用配置相同，但<b>配置和计数完全独立</b>。</div>
        <div>· 适用对象：<b>未开通 OTG</b> 且不在日试用期内的账号（含只买了画质年码的账号）。</div>
        <div>· 豁免（不限量）：OTG 码/后台直开 OTG 有效期内，或日试用码有效期内。</div>
        <div>· 仅在 OTG 专版推流时按秒消耗，用完当天踢流，每天 0 点重置；不影响主版的试用额度。</div>
        <div style="color:#e6a23c;">⚠️ 保存后会立即重置所有未豁免账号的当天 OTG 试用进度（回到第1次、0秒）。</div>
      </el-alert>

      <el-form :model="otgForm" label-width="140px" class="config-form" v-loading="otgLoading">
        <el-form-item label="试用次数">
          <el-input-number v-model="otgForm.stageCount" :min="1" :max="100" :step="1" />
          <span class="form-tip">每天允许免费使用 OTG 的次数（1-100）</span>
        </el-form-item>

        <el-form-item label="第1次时长（分钟）">
          <el-input-number v-model="otgForm.stage1Minutes" :min="1" :max="1440" :step="1" />
          <span class="form-tip">首次免费使用时长</span>
        </el-form-item>

        <el-form-item label="其余每次时长（分钟）">
          <el-input-number v-model="otgForm.otherStageMinutes" :min="1" :max="1440" :step="1" />
          <span class="form-tip">第2次起每次的免费使用时长</span>
        </el-form-item>

        <el-form-item label="每日总时长">
          <el-tag type="success" size="large">{{ otgTotalDailyMinutes }} 分钟</el-tag>
          <span class="form-tip">= 第1次时长 + 其余每次时长 ×（次数 - 1）</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="otgSaving" @click="handleSaveOtg">保存OTG试用配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="daily-card">
      <template #header>
        <div class="card-header">
          <span>日试用配置</span>
          <el-button :loading="dailyLoading" size="small" @click="loadDailyConfig">刷新</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="说明"
        class="tip-alert"
      >
        <div>代理用「日试用码」激活账号后的有效时长（按激活等级给画质）。</div>
        <div>· 单位为<b>小时</b>，默认 24 小时（=原来的 1 天）。</div>
        <div>· 仅对修改之后<b>新激活</b>的日试用码生效，已激活用户的到期时间不变。</div>
        <div>· 到期后行为不变：自动回到每日免费试用（不会立刻断流）。</div>
      </el-alert>

      <el-form :model="dailyForm" label-width="140px" class="config-form" v-loading="dailyLoading">
        <el-form-item label="日试用时长（小时）">
          <el-input-number v-model="dailyForm.hours" :min="1" :max="8760" :step="1" />
          <span class="form-tip">日试用码激活后的有效时长（1-8760 小时）</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="dailySaving" @click="handleSaveDaily">保存日试用配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="daily-card">
      <template #header>
        <div class="card-header">
          <span>PC 端等级默认时长</span>
          <el-button :loading="pcLoading" size="small" @click="loadPcDurationConfig">刷新</el-button>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="说明"
        class="tip-alert"
      >
        <div>· <b>新账号体验时长</b>：新 PC 账号第一次选「AI全能版」登录时自动送的体验期，单位为<b>天</b>，每个账号只送一次。改了只影响之后领体验的账号，已经领过的不变。</div>
        <div>· <b>AI全能版 / 豪华版（月）</b>：生成码、总后台/代理改 PC 等级、后台升级时<b>没填时长</b>就用这里的默认值，各弹框会自动预填；单位为<b>月</b>，12 个月 = 1 年（365 天）。<b>它不管新账号的体验期。</b></div>
        <div>· 「AI全能版」后台内部名「至尊版」。下面两个月数与「系统配置 → PC 端等级默认时长」是同一份配置，任一处修改另一处同步；改完立即生效。</div>
      </el-alert>

      <el-form :model="pcForm" label-width="160px" class="config-form" v-loading="pcLoading">
        <el-form-item label="新账号体验时长（天）">
          <el-input-number v-model="pcForm.trialDays" :min="1" :max="3650" :step="1" />
          <span class="form-tip">默认 365 天；需后端更新后才生效（老后端固定送 1 个月）</span>
        </el-form-item>

        <el-form-item label="AI全能版（月）">
          <el-input-number v-model="pcForm.supremeMonths" :min="1" :max="120" :step="1" />
          <span class="form-tip">≈ {{ monthsToDays(pcForm.supremeMonths) }} 天</span>
        </el-form-item>

        <el-form-item label="豪华版（月）">
          <el-input-number v-model="pcForm.luxuryMonths" :min="1" :max="120" :step="1" />
          <span class="form-tip">≈ {{ monthsToDays(pcForm.luxuryMonths) }} 天</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="pcSaving" @click="handleSavePcDuration">保存 PC 默认时长</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getTrialConfig, setTrialConfig, getDailyTrialConfig, setDailyTrialConfig, getOtgTrialConfig, setOtgTrialConfig, getSystemConfigs, setSystemConfig } from '@/api/admin'

const loading = ref(false)
const saving = ref(false)
const dailyLoading = ref(false)
const dailySaving = ref(false)
const otgLoading = ref(false)
const otgSaving = ref(false)

const dailyForm = reactive({
  hours: 24
})

const form = reactive({
  stageCount: 6,
  stage1Minutes: 30,
  otherStageMinutes: 5
})

// §57.9 OTG 试用配置（与主版同格式，独立存储）
const otgForm = reactive({
  stageCount: 6,
  stage1Minutes: 30,
  otherStageMinutes: 5
})

const totalDailyMinutes = computed(() => {
  const count = Number(form.stageCount) || 0
  const s1 = Number(form.stage1Minutes) || 0
  const other = Number(form.otherStageMinutes) || 0
  return s1 + other * Math.max(0, count - 1)
})

const otgTotalDailyMinutes = computed(() => {
  const count = Number(otgForm.stageCount) || 0
  const s1 = Number(otgForm.stage1Minutes) || 0
  const other = Number(otgForm.otherStageMinutes) || 0
  return s1 + other * Math.max(0, count - 1)
})

const loadConfig = async () => {
  loading.value = true
  try {
    const res = await getTrialConfig()
    form.stageCount = res.stageCount ?? res.totalStages ?? 6
    form.stage1Minutes = res.stage1Minutes ?? 30
    form.otherStageMinutes = res.otherStageMinutes ?? res.stage2to6Minutes ?? 5
  } catch (e) {
    ElMessage.error('加载试用配置失败: ' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

const handleSave = async () => {
  try {
    await ElMessageBox.confirm(
      `保存后将立即重置所有未激活账号的当天试用进度（回到第1次、0秒），确定继续吗？`,
      '保存试用配置',
      { type: 'warning', confirmButtonText: '确定保存', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  saving.value = true
  try {
    const res = await setTrialConfig({
      stage1Minutes: Number(form.stage1Minutes),
      otherStageMinutes: Number(form.otherStageMinutes),
      stageCount: Number(form.stageCount)
    })
    ElMessage.success(res.message || '试用配置保存成功')
    await loadConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    saving.value = false
  }
}

const loadOtgConfig = async () => {
  otgLoading.value = true
  try {
    const res = await getOtgTrialConfig()
    otgForm.stageCount = res.stageCount ?? res.totalStages ?? 6
    otgForm.stage1Minutes = res.stage1Minutes ?? 30
    otgForm.otherStageMinutes = res.otherStageMinutes ?? res.stage2to6Minutes ?? 5
  } catch (e) {
    ElMessage.error('加载OTG试用配置失败: ' + (e.message || '未知错误'))
  } finally {
    otgLoading.value = false
  }
}

const handleSaveOtg = async () => {
  try {
    await ElMessageBox.confirm(
      `保存后将立即重置所有未豁免账号的当天 OTG 试用进度（回到第1次、0秒），确定继续吗？`,
      '保存OTG试用配置',
      { type: 'warning', confirmButtonText: '确定保存', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  otgSaving.value = true
  try {
    const res = await setOtgTrialConfig({
      stage1Minutes: Number(otgForm.stage1Minutes),
      otherStageMinutes: Number(otgForm.otherStageMinutes),
      stageCount: Number(otgForm.stageCount)
    })
    ElMessage.success(res.message || 'OTG试用配置保存成功')
    await loadOtgConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    otgSaving.value = false
  }
}

const loadDailyConfig = async () => {
  dailyLoading.value = true
  try {
    const res = await getDailyTrialConfig()
    dailyForm.hours = res.hours ?? 24
  } catch (e) {
    ElMessage.error('加载日试用配置失败: ' + (e.message || '未知错误'))
  } finally {
    dailyLoading.value = false
  }
}

const handleSaveDaily = async () => {
  dailySaving.value = true
  try {
    const res = await setDailyTrialConfig({ hours: Number(dailyForm.hours) })
    ElMessage.success(res.message || '日试用配置保存成功')
    await loadDailyConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    dailySaving.value = false
  }
}

// PC 端等级默认时长（system_config: pc.activation.supreme.months / pc.activation.luxury.months，与系统配置页同一对 key）
const pcLoading = ref(false)
const pcSaving = ref(false)
const pcForm = reactive({
  supremeMonths: 12,
  luxuryMonths: 12,
  trialDays: 365   // 新 PC 账号首次全能版登录送的体验天数（system_config: pc.trial.days，没配 = 365）
})

const monthsToDays = (m) => {
  const n = Number(m) || 0
  return n % 12 === 0 ? (n / 12) * 365 : Math.round(n * 365 / 12)
}

const loadPcDurationConfig = async () => {
  pcLoading.value = true
  try {
    const res = await getSystemConfigs()
    const list = Array.isArray(res) ? res : (res.data || res.configs || [])
    const findVal = (key) => {
      const item = list.find(c => (c.configKey || c.key) === key)
      return item ? (item.configValue ?? item.value) : null
    }
    pcForm.supremeMonths = parseInt(findVal('pc.activation.supreme.months')) || 12
    pcForm.luxuryMonths = parseInt(findVal('pc.activation.luxury.months')) || 12
    const td = parseInt(findVal('pc.trial.days'))
    pcForm.trialDays = (td >= 1 && td <= 3650) ? td : 365
  } catch (e) {
    ElMessage.error('加载 PC 默认时长失败: ' + (e.message || '未知错误'))
  } finally {
    pcLoading.value = false
  }
}

const handleSavePcDuration = async () => {
  pcSaving.value = true
  try {
    const sup = Math.max(1, parseInt(pcForm.supremeMonths) || 12)
    const lux = Math.max(1, parseInt(pcForm.luxuryMonths) || 12)
    const td = Math.min(3650, Math.max(1, parseInt(pcForm.trialDays) || 365))
    await Promise.all([
      setSystemConfig({ key: 'pc.activation.supreme.months', value: String(sup), description: 'PC 至尊版默认时长（月）' }),
      setSystemConfig({ key: 'pc.activation.luxury.months', value: String(lux), description: 'PC 豪华版默认时长（月）' }),
      setSystemConfig({ key: 'pc.trial.days', value: String(td), description: 'PC 新账号首次全能版登录的体验时长（天）' })
    ])
    ElMessage.success('PC 默认时长保存成功')
    await loadPcDurationConfig()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    pcSaving.value = false
  }
}

onMounted(() => {
  loadConfig()
  loadOtgConfig()
  loadDailyConfig()
  loadPcDurationConfig()
})
</script>

<style lang="scss" scoped>
.trial-config {
  .daily-card {
    margin-top: 20px;
  }

  .card-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .tip-alert {
    margin-bottom: 20px;

    :deep(.el-alert__description) {
      line-height: 1.8;
    }
  }

  .config-form {
    max-width: 560px;

    .form-tip {
      margin-left: 12px;
      color: #909399;
      font-size: 12px;
    }
  }
}
</style>
