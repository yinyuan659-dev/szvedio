<template>
  <div class="page-container">
    <h2 class="page-title">邀请活动</h2>

    <!-- §60 主版 / OTG 两套配置完全独立（同 zjc_worker 变体思路） -->
    <el-tabs v-model="variant" @tab-change="loadAll">
      <el-tab-pane label="主版（iOS + Android）" name="" />
      <el-tab-pane label="OTG 版（android-otg）" name="otg" />
    </el-tabs>

    <!-- 活动设置 -->
    <el-card class="config-card" v-loading="settingsLoading">
      <template #header><div class="card-header"><span>🎁 活动设置{{ variantLabel }}</span></div></template>
      <el-form label-width="200px">
        <el-form-item label="活动总开关">
          <el-switch v-model="form.enabled" />
          <span class="form-tip">关闭后三端不弹邀请/活动弹层，绑定/领取接口拒绝。默认<b>关闭</b></span>
        </el-form-item>
        <!-- §64.2（2026-08-15）：奖励单位从"月"改"天"（后端 plusDays，key/字段名不变） -->
        <el-form-item label="奖励阶梯（组内新增天数）">
          <el-input v-model="form.tiers" style="width: 220px;" placeholder="1,1,4,1,5" />
          <span class="form-tip">CSV，单位<b>天</b>。如 <code>1,1,4,1,5</code>：1人+1天/2人+1/3人+4/4人+1/5人+5，每满5人共12天，第二组重复</span>
        </el-form-item>
        <el-form-item label="阶梯循环组数">
          <el-radio-group v-model="form.capMode">
            <el-radio value="cap">最多循环</el-radio>
            <el-radio value="extend">无限循环</el-radio>
          </el-radio-group>
          <el-input-number v-model="form.maxGroups" :min="1" :max="100" style="margin-left: 16px; width: 140px;" :disabled="form.capMode !== 'cap'" />
          <span class="form-tip">组</span>
          <span class="form-tip">如阶梯 <code>1,1,4,1,5</code>（5人一组12天）：填 2 = 走完第2组（10人24天）后封顶，之后的人显示"已封顶"；无限循环=一直按规律加</span>
        </el-form-item>
        <el-form-item label="体验时长（小时）">
          <el-input-number v-model="form.trialHours" :min="1" :max="720" style="width: 140px;" />
          <span class="form-tip">被邀请人绑定成功后解锁体验的时长，默认 24</span>
        </el-form-item>
        <el-form-item label="体验档位">
          <el-select v-model="form.trialLevel" style="width: 160px;">
            <el-option :value="1" label="1 - 高清" />
            <el-option :value="2" label="2 - 超清" />
            <el-option :value="3" label="3 - 超高清" />
            <el-option :value="4" label="4 - 超高帧" />
            <el-option :value="5" :label="'5 - ' + LEVEL_NAMES[5] + '（全分辨率）'" />
          </el-select>
        </el-form-item>
        <el-form-item label="体验附带 OTG 权限">
          <el-switch v-model="form.trialOtg" />
          <span class="form-tip">开启后体验期同时授予 otg_activated（OTG 版默认开，主版默认关）</span>
        </el-form-item>
        <el-form-item label="邀请人单日绑定上限">
          <el-input-number v-model="form.dailyBindLimit" :min="0" :max="1000" style="width: 140px;" />
          <span class="form-tip">防批量注册机刷邀请。0=不限制，默认 10</span>
        </el-form-item>
        <el-form-item label="同设备拦截">
          <el-switch v-model="form.antifraudDevice" />
          <span class="form-tip">邀请人与被邀请人同一设备号时拒绝绑定，默认开启</span>
        </el-form-item>
        <el-form-item label="活动说明文案">
          <el-input v-model="form.popupContent" type="textarea" :rows="4" placeholder="登录弹层里展示的活动规则说明（支持 HTML）" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="settingsSaving" @click="saveSettings">保存活动设置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- PC 下载入口 -->
    <el-card class="config-card" style="margin-top: 20px;" v-loading="settingsLoading">
      <template #header><div class="card-header"><span>💻 PC 端下载入口{{ variantLabel }}</span></div></template>
      <el-form label-width="200px">
        <el-form-item label="下载入口开关">
          <el-switch v-model="form.pcdlEnabled" />
          <span class="form-tip">开启后三端「我的」页显示「电脑版下载」入口（无论是否会员都显示）</span>
        </el-form-item>
        <el-form-item label="exe 下载直链">
          <el-input v-model="form.pcdlUrl" placeholder="https://dl.xxx.com/updatesoft/xxx.exe" />
          <span class="form-tip">必须是浏览器粘贴即直接下载的 exe 直链（主版=Phoenix 主程序 / OTG 版=PC-OTG 专版）</span>
        </el-form-item>
        <el-form-item label="下载页说明文案">
          <el-input v-model="form.pcdlContent" type="textarea" :rows="3" placeholder="如：复制下载地址后，粘贴到电脑浏览器地址栏即可下载安装" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="settingsSaving" @click="saveSettings">保存下载入口设置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 邀请关系 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>🔗 邀请关系</span>
          <div>
            <el-input v-model="relSearch" placeholder="按邀请人账号搜索" clearable style="width: 220px; margin-right: 8px;" @keyup.enter="loadRelations" />
            <el-button @click="loadRelations">搜索</el-button>
          </div>
        </div>
      </template>
      <el-table :data="relations" v-loading="relLoading" size="small">
        <el-table-column label="ID" prop="id" width="70" />
        <el-table-column label="邀请人" min-width="150">
          <template #default="{ row }">{{ row.referrer?.username }}<span v-if="row.referrer?.nickname" class="nick">（{{ row.referrer.nickname }}）</span></template>
        </el-table-column>
        <el-table-column label="被邀请人" min-width="150">
          <template #default="{ row }">{{ row.referee?.username }}<span v-if="row.referee?.nickname" class="nick">（{{ row.referee.nickname }}）</span></template>
        </el-table-column>
        <el-table-column label="变体" width="80">
          <template #default="{ row }"><el-tag size="small" :type="row.variant === 'otg' ? 'warning' : 'info'">{{ row.variant === 'otg' ? 'OTG' : '主版' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'SUCCESS' ? 'success' : row.status === 'REVOKED' ? 'danger' : ''">
              {{ row.status === 'SUCCESS' ? '已成功' : row.status === 'REVOKED' ? '已撤销' : '已绑定' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="绑定时间" prop="createdAt" width="160" :formatter="fmtTime" />
        <el-table-column label="付费成功时间" prop="successAt" width="160" :formatter="fmtTime" />
        <el-table-column label="体验到期" prop="refereeUnlockExpireAt" width="160" :formatter="fmtTime" />
        <el-table-column label="设备号" prop="refereeDeviceId" min-width="120" show-overflow-tooltip />
        <el-table-column label="IP" prop="refereeIp" width="130" show-overflow-tooltip />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status !== 'REVOKED'" size="small" type="danger" plain @click="revokeRelation(row)">撤销</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top: 12px;" layout="total, prev, pager, next" :total="relTotal"
        :page-size="relSize" :current-page="relPage + 1" @current-change="p => { relPage = p - 1; loadRelations() }" />
    </el-card>

    <!-- 领取流水 -->
    <el-card class="config-card" style="margin-top: 20px;">
      <template #header>
        <div class="card-header">
          <span>💰 奖励领取流水</span>
          <div>
            <el-input v-model="rwdSearch" placeholder="按邀请人账号搜索" clearable style="width: 220px; margin-right: 8px;" @keyup.enter="loadRewards" />
            <el-button @click="loadRewards">搜索</el-button>
          </div>
        </div>
      </template>
      <el-table :data="rewards" v-loading="rwdLoading" size="small">
        <el-table-column label="ID" prop="id" width="70" />
        <el-table-column label="邀请人" min-width="150">
          <template #default="{ row }">{{ row.referrer?.username }}<span v-if="row.referrer?.nickname" class="nick">（{{ row.referrer.nickname }}）</span></template>
        </el-table-column>
        <el-table-column label="档位" width="90">
          <template #default="{ row }">第 {{ row.milestoneCount }} 人</template>
        </el-table-column>
        <el-table-column label="天数" width="80">
          <template #default="{ row }">+{{ row.months }}</template>
        </el-table-column>
        <el-table-column label="变体" width="80">
          <template #default="{ row }"><el-tag size="small" :type="row.variant === 'otg' ? 'warning' : 'info'">{{ row.variant === 'otg' ? 'OTG' : '主版' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="领取时等级" prop="referrerLevelAtClaim" width="100" />
        <el-table-column label="领取时间" prop="claimedAt" width="160" :formatter="fmtTime" />
        <el-table-column label="到期变化" min-width="260">
          <template #default="{ row }">{{ fmt(row.expireBefore) }} → <b>{{ fmt(row.expireAfter) }}</b></template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top: 12px;" layout="total, prev, pager, next" :total="rwdTotal"
        :page-size="rwdSize" :current-page="rwdPage + 1" @current-change="p => { rwdPage = p - 1; loadRewards() }" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getReferralSettings, saveReferralSettings, getReferralRelations, getReferralRewards, revokeReferralRelation } from '@/api/admin'
import { LEVEL_NAMES } from '@/utils/levels'

const variant = ref('')
const variantLabel = computed(() => variant.value === 'otg' ? '（OTG 版）' : '（主版）')

// ==================== 设置 ====================

const settingsLoading = ref(false)
const settingsSaving = ref(false)
const form = reactive({
  enabled: false,
  tiers: '1,1,4,1,5',
  capMode: 'cap',
  maxGroups: 2,
  trialHours: 24,
  trialLevel: 4,
  trialOtg: false,
  dailyBindLimit: 10,
  antifraudDevice: true,
  popupContent: '',
  pcdlEnabled: false,
  pcdlUrl: '',
  pcdlContent: ''
})

const loadSettings = async () => {
  settingsLoading.value = true
  try {
    const res = await getReferralSettings(variant.value)
    const s = res.settings || {}
    form.enabled = s['referral.enabled'] === 'true'
    form.tiers = s['referral.reward.tiers'] || '1,1,4,1,5'
    form.capMode = s['referral.reward.cap.mode'] || 'cap'
    form.maxGroups = parseInt(s['referral.reward.max.groups']) || 2
    form.trialHours = parseInt(s['referral.trial.hours']) || 24
    form.trialLevel = parseInt(s['referral.trial.level']) || 4
    form.trialOtg = s['referral.trial.otg'] === 'true'
    form.dailyBindLimit = s['referral.daily.bind.limit'] !== undefined ? (parseInt(s['referral.daily.bind.limit']) || 0) : 10
    form.antifraudDevice = s['referral.antifraud.device'] !== 'false'
    form.popupContent = s['referral.popup.content'] || ''
    form.pcdlEnabled = s['pcdl.enabled'] === 'true'
    form.pcdlUrl = s['pcdl.exe.url'] || ''
    form.pcdlContent = s['pcdl.content'] || ''
  } catch (e) {
    console.error(e)
    ElMessage.error('加载设置失败')
  } finally {
    settingsLoading.value = false
  }
}

const saveSettings = async () => {
  settingsSaving.value = true
  try {
    await saveReferralSettings({
      variant: variant.value,
      settings: {
        'referral.enabled': form.enabled ? 'true' : 'false',
        'referral.reward.tiers': form.tiers,
        'referral.reward.cap.mode': form.capMode,
        'referral.reward.max.groups': String(form.maxGroups),
        'referral.trial.hours': String(form.trialHours),
        'referral.trial.level': String(form.trialLevel),
        'referral.trial.otg': form.trialOtg ? 'true' : 'false',
        'referral.daily.bind.limit': String(form.dailyBindLimit),
        'referral.antifraud.device': form.antifraudDevice ? 'true' : 'false',
        'referral.popup.content': form.popupContent,
        'pcdl.enabled': form.pcdlEnabled ? 'true' : 'false',
        'pcdl.exe.url': form.pcdlUrl,
        'pcdl.content': form.pcdlContent
      }
    })
    ElMessage.success('保存成功' + variantLabel.value)
  } catch (e) {
    console.error(e)
    ElMessage.error('保存失败')
  } finally {
    settingsSaving.value = false
  }
}

// ==================== 邀请关系 ====================

const relations = ref([])
const relLoading = ref(false)
const relTotal = ref(0)
const relPage = ref(0)
const relSize = 20
const relSearch = ref('')

const loadRelations = async () => {
  relLoading.value = true
  try {
    const res = await getReferralRelations({ page: relPage.value, size: relSize, username: relSearch.value || undefined })
    relations.value = res.list || []
    relTotal.value = res.total || 0
  } catch (e) {
    console.error(e)
    ElMessage.error('加载邀请关系失败')
  } finally {
    relLoading.value = false
  }
}

const revokeRelation = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定撤销该邀请关系？\n邀请人：${row.referrer?.username}\n被邀请人：${row.referee?.username}\n${row.status === 'SUCCESS' ? '⚠️ 该关系已计成功，撤销会回扣邀请人的成功计数' : ''}`,
      '撤销确认', { type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消' })
  } catch (_) { return }
  try {
    await revokeReferralRelation(row.id)
    ElMessage.success('已撤销')
    loadRelations()
  } catch (e) {
    ElMessage.error(e.message || '撤销失败')
  }
}

// ==================== 领取流水 ====================

const rewards = ref([])
const rwdLoading = ref(false)
const rwdTotal = ref(0)
const rwdPage = ref(0)
const rwdSize = 20
const rwdSearch = ref('')

const loadRewards = async () => {
  rwdLoading.value = true
  try {
    const res = await getReferralRewards({ page: rwdPage.value, size: rwdSize, username: rwdSearch.value || undefined })
    rewards.value = res.list || []
    rwdTotal.value = res.total || 0
  } catch (e) {
    console.error(e)
    ElMessage.error('加载领取流水失败')
  } finally {
    rwdLoading.value = false
  }
}

// ==================== 通用 ====================

const fmt = (v) => v ? String(v).replace('T', ' ').substring(0, 19) : '-'
const fmtTime = (row, col, v) => fmt(v)

const loadAll = () => {
  loadSettings()
  loadRelations()
  loadRewards()
}

onMounted(loadAll)
</script>

<style scoped>
.page-container { padding: 20px; }
.page-title { margin-bottom: 16px; }
.config-card .card-header { display: flex; justify-content: space-between; align-items: center; }
.form-tip { margin-left: 10px; font-size: 12px; color: #909399; }
.nick { color: #909399; font-size: 12px; }
</style>
