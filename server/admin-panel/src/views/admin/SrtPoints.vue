<template>
  <div class="srt-points">
    <!-- 档位流量消耗 + 每日赠送 -->
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="log-header">
          <span>SRT码档 流量计费（1 积分 = 1GB）/ 每日赠送</span>
          <div>
            <el-button size="small" @click="resetRates">恢复默认</el-button>
            <el-button size="small" type="primary" :loading="savingTraffic" @click="saveTraffic">保存</el-button>
          </div>
        </div>
      </template>
      <el-table :data="PROFILES" size="small" border style="max-width: 860px">
        <el-table-column label="档位" width="200">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column label="1 小时最大消耗（GB，清晰度 100%）" width="230">
          <template #default="{ row }">
            <el-input-number v-model="rates[row.key]" :min="0" :max="1000" :precision="2" :step="1" :controls="false" style="width: 100px" />
          </template>
        </el-table-column>
        <el-table-column :label="`最低（${minPct}%）每小时`" width="150">
          <template #default="{ row }">
            <span :class="{ free: !(rates[row.key] > 0) }">{{ rates[row.key] > 0 ? +(rates[row.key] * minPct / 100).toFixed(2) + ' GB' : '不耗流量' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="参考（按档位码率估算实际流量）" min-width="220">
          <template #default="{ row }">
            <span class="tip">{{ kbps[row.key] }}kbps ≈ {{ estimateGb(kbps[row.key]) }} GB/小时</span>
          </template>
        </el-table-column>
      </el-table>
      <el-form inline style="margin-top: 12px">
        <el-form-item label="最低收费比例">
          <el-input-number v-model="minPct" :min="0" :max="100" :precision="0" :step="5" :controls="false" style="width: 80px" />
          <span class="tip">%（清晰度拉得再低也至少按这个比例扣）</span>
        </el-form-item>
        <el-form-item label="每日赠送">
          <el-input-number v-model="dailyFreeGb" :min="0" :max="10000" :precision="2" :controls="false" style="width: 100px" />
          <span class="tip">GB（0 = 不送）</span>
        </el-form-item>
        <el-form-item label="开通原画质赠送">
          <el-input-number v-model="level5GiftGb" :min="0" :max="100000" :precision="2" :controls="false" style="width: 100px" />
          <span class="tip">GB（0 = 不送）</span>
        </el-form-item>
        <el-form-item label="普通日卡赠送">
          <el-input-number v-model="dailyCardGiftGb" :min="0" :max="100000" :precision="2" :controls="false" style="width: 100px" />
          <span class="tip">GB（0 = 不送）</span>
        </el-form-item>
      </el-form>
      <div class="tip" style="line-height: 1.8">
        · 只有这 3 个 SRT码档收费，都要先开通 SRT全码（原画质）；其余档位不收费。SRS 推流没有 1920×1440。<br>
        · 这里填的是清晰度（码流）<b>100%</b> 时 1 小时最多消耗多少 GB。实际按 PC 清晰度等比扣（10% 一档向上取整），最低按「最低收费比例」：
          例如 1920×1440 填 40GB、最低 30%：清晰度 50% → 20GB/小时，清晰度 10% → 12GB/小时。<br>
        · 1 积分 = 1GB，充值 / 扣减都按 GB。推流时服务器按分钟扣，不满 1 分钟按 1 分钟；PC「SRT设置」档位按钮下和清晰度旁边显示实时消耗。<br>
        · 每日赠送：账号充值流量为 0 时，每天有这么多可用（用不用隔天都恢复成这个数，不累计）；充值后只算充值的，不和赠送叠加，充值用完再回到每日赠送。<br>
        · 开通原画质赠送：开通或升级到原画质（第 5 级，激活码 / 升级码 / 代理开通 / 总后台改等级）时，同时开通 SRT全码（3 个 SRT码档，到期跟会员），并一次性送这么多充值流量；移机不送。<br>
        · 普通日卡赠送：第 1~4 级日试用码激活时也解锁 3 个 SRT码档（到期跟日卡），并送这么多充值流量，推流照常扣。<br>
        · 原画质测试（第 5 级日试用码）：同 SRT码，解锁 3 个 SRT码档（到期跟日卡），SRT码档不扣流量，也不送。<br>
        · 保存后 10 秒内对推流中的设备生效。
      </div>
    </el-card>

    <!-- SRT全码默认时长配置 -->
    <el-card shadow="never" class="mb">
      <template #header><span>SRT全码 默认时长</span></template>
      <el-form inline>
        <el-form-item label="开通时长（小时）">
          <el-input-number v-model="durationHours" :min="1" :max="87600" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="savingDuration" @click="saveDuration">保存</el-button>
        </el-form-item>
        <el-form-item>
          <span class="tip">开通 SRT全码（总后台 / 代理 / App 输 SRT码）时若未单独指定时长，按此默认值（缺省 12 小时，客户测试用），不跟会员到期。原画质（第 5 级）顺带开的不受影响。</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 代理：流量 + SRT全码配额 -->
    <el-card shadow="never" class="mb">
      <template #header><span>代理：流量 / SRT全码配额</span></template>
      <el-form inline>
        <el-form-item label="代理">
          <el-select v-model="agentId" filterable placeholder="选择代理" style="width: 220px">
            <el-option v-for="a in agents" :key="a.id" :label="(a.nickname || a.username) + ' (#' + a.id + ')'" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="流量（GB）">
          <el-input-number v-model="agentAmount" :min="0.01" :max="1000000" :precision="2" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="agentReason" placeholder="可选" style="width: 180px" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :loading="busy" @click="doAgentPoints(1)">充值流量</el-button>
          <el-button type="warning" :loading="busy" @click="doAgentPoints(-1)">扣减流量</el-button>
        </el-form-item>
      </el-form>
      <el-form inline>
        <el-form-item label="SRT全码配额（个）">
          <el-input-number v-model="agentQuota" :min="1" :max="100000" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="busy" @click="doAgentSrtQuota">加 SRT全码配额</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 用户：流量 + 开通 SRT全码 -->
    <el-card shadow="never" class="mb">
      <template #header><span>用户：充值流量 / 开通 SRT全码</span></template>
      <el-form inline>
        <el-form-item label="用户">
          <el-input v-model="userKey" placeholder="用户ID / 账号 / 昵称" clearable style="width: 200px" />
        </el-form-item>
        <el-form-item label="流量（GB）">
          <el-input-number v-model="userAmount" :min="0.01" :max="1000000" :precision="2" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="userReason" placeholder="可选" style="width: 160px" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :loading="busy" @click="doUserPoints(1)">充值流量</el-button>
          <el-button type="warning" :loading="busy" @click="doUserPoints(-1)">扣减流量</el-button>
        </el-form-item>
      </el-form>
      <el-form inline>
        <el-form-item label="开通时长（小时）">
          <el-input-number v-model="openHours" :min="1" :max="87600" placeholder="默认" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="busy" @click="doOpenSrtFull">给该用户开通 SRT全码</el-button>
          <span class="tip">留空按上方默认时长（不跟会员到期）；填了就按填的小时数。没过期的从原到期往后加。开通后 SRT 所有档位可选；推流按上面各档位消耗扣流量。</span>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 流水 -->
    <el-card shadow="never">
      <template #header>
        <div class="log-header">
          <span>流量流水</span>
          <div>
            <el-radio-group v-model="logKind" size="small" style="margin-right: 8px" @change="loadLogs(1)">
              <el-radio-button label="manual">充值 / 调整</el-radio-button>
              <el-radio-button label="daily">推流扣费（按天）</el-radio-button>
              <el-radio-button label="deduct">推流扣费（每分钟）</el-radio-button>
              <el-radio-button label="">全部</el-radio-button>
            </el-radio-group>
            <el-radio-group v-model="logOwnerType" size="small" @change="loadLogs(1)">
              <el-radio-button label="">代理+用户</el-radio-button>
              <el-radio-button label="AGENT">代理</el-radio-button>
              <el-radio-button label="USER">用户</el-radio-button>
            </el-radio-group>
            <el-input v-model="logUsername" placeholder="账号（可空）" clearable size="small"
                      style="width: 140px; margin: 0 8px" @keyup.enter="loadLogs(1)" @clear="loadLogs(1)" />
            <el-button size="small" @click="loadLogs(1)">查询</el-button>
          </div>
        </div>
      </template>
      <el-table v-if="logKind === 'daily'" :data="logs" v-loading="logLoading" size="small" border>
        <el-table-column prop="day" label="日期" width="120" />
        <el-table-column prop="ownerUsername" label="账号" width="150" />
        <el-table-column label="用量" width="120">
          <template #default="{ row }">{{ fmtGb(row.usedMb) }}</template>
        </el-table-column>
        <el-table-column prop="minutes" label="扣费分钟数" width="110" />
        <el-table-column label="时段" min-width="140">
          <template #default="{ row }">{{ row.firstAt }} ~ {{ row.lastAt }}</template>
        </el-table-column>
      </el-table>
      <el-table v-else :data="logs" v-loading="logLoading" size="small" border>
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column prop="ownerType" label="账户" width="70" />
        <el-table-column prop="ownerUsername" label="账号" width="130" />
        <el-table-column prop="amount" label="变动" width="100">
          <template #default="{ row }">
            <span :style="{ color: row.amount >= 0 ? '#16a34a' : '#dc2626' }">{{ (row.amount >= 0 ? '+' : '') + fmtGb(row.amount) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="balanceAfter" label="变动后" width="100">
          <template #default="{ row }">{{ fmtGb(row.balanceAfter) }}</template>
        </el-table-column>
        <el-table-column prop="bizType" label="类型" width="90" />
        <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作人" width="210" show-overflow-tooltip>
          <template #default="{ row }">{{ row.subOperator || row.operatorUsername || '-' }}</template>
        </el-table-column>
      </el-table>
      <el-pagination
        class="pager"
        layout="prev, pager, next, total"
        :total="logTotal"
        :page-size="logSize"
        :current-page="logPage"
        @current-change="loadLogs"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { LEVEL_NAMES } from '@/utils/levels'
import {
  getAgentSimpleList, adjustAgentPoints, adjustUserPoints, adminOpenSrtFull,
  getPointsLogs, allocateQuota, getSystemConfigs, setSystemConfig,
  getSrtTrafficConfig, setSrtTrafficConfig, getSrtDirectConfig
} from '@/api/admin'

const DURATION_KEY = 'srt.full.default.hours'

// 只有 SRT码档收费（与后端 SrtTrafficConfig.FULL_CODE_PROFILES 一致）
const PROFILES = [
  { key: 'p1440', get name() { return LEVEL_NAMES[5] + ' 1920×1440（SRT码）' } },
  { key: 'srt2k', name: '2K 2560×1440（SRT码）' },
  { key: 'srt4k', name: '4K 3840×2160（SRT码）' }
]
const DEFAULT_RATES = { p1440: 40, srt2k: 60, srt4k: 80 }
const DEFAULT_MIN_PCT = 30
// 与「参数设置」内置默认一致；页面加载后换成实际下发的档位码率
const BUILTIN_KBPS = { p1440: 6000, srt2k: 10000, srt4k: 16000 }

const rates = reactive({ ...DEFAULT_RATES })
const kbps = reactive({ ...BUILTIN_KBPS })
const minPct = ref(DEFAULT_MIN_PCT)
const dailyFreeGb = ref(10)
const level5GiftGb = ref(600)
const dailyCardGiftGb = ref(50)
const savingTraffic = ref(false)

const estimateGb = (k) => +((k || 0) * 3600 / 8 / 1e6).toFixed(2)
// 流水按 MB 存
const fmtGb = (mb) => +((mb || 0) / 1024).toFixed(2) + 'GB'

const agents = ref([])
const agentId = ref(null)
const agentAmount = ref(100)
const agentQuota = ref(1)
const agentReason = ref('')

const userKey = ref('')
const userAmount = ref(10)
const userReason = ref('')
const openHours = ref(null)

const durationHours = ref(12)
const savingDuration = ref(false)
const busy = ref(false)

const logs = ref([])
const logTotal = ref(0)
const logPage = ref(1)
const logSize = ref(20)
const logLoading = ref(false)
const logOwnerType = ref('')
const logUsername = ref('')
// 每分钟推流扣费量很大，默认只看充值 / 调整
const logKind = ref('manual')

const loadTraffic = async () => {
  try {
    const res = await getSrtTrafficConfig()
    for (const { key } of PROFILES) if (res.rates?.[key] !== undefined) rates[key] = res.rates[key]
    if (res.minPct !== undefined) minPct.value = res.minPct
    if (res.dailyFreeGb !== undefined) dailyFreeGb.value = res.dailyFreeGb
    if (res.level5GiftGb !== undefined) level5GiftGb.value = res.level5GiftGb
    if (res.dailyCardGiftGb !== undefined) dailyCardGiftGb.value = res.dailyCardGiftGb
  } catch (e) { /* ignore */ }
  try {
    const res = await getSrtDirectConfig()
    const presets = res?.params?.presets || {}
    for (const { key } of PROFILES) {
      if (presets[key]?.bitrateKbps) kbps[key] = presets[key].bitrateKbps
    }
  } catch (e) { /* ignore */ }
}

const resetRates = () => {
  Object.assign(rates, DEFAULT_RATES)
  minPct.value = DEFAULT_MIN_PCT
  dailyFreeGb.value = 10
  level5GiftGb.value = 600
  dailyCardGiftGb.value = 50
  ElMessage.info('已填入默认值（1920×1440 40GB / 2K 60GB / 4K 80GB，最低 30%，每日赠送 10GB，开通原画质送 600GB，普通日卡送 50GB），点「保存」生效')
}

const saveTraffic = async () => {
  for (const { key, name } of PROFILES) {
    const v = rates[key]
    if (v === null || v === undefined || !(v >= 0 && v <= 1000)) return ElMessage.error(`${name}：1 小时最大消耗要在 0~1000 GB`)
  }
  if (!(minPct.value >= 0 && minPct.value <= 100)) return ElMessage.error('最低收费比例要在 0~100%')
  if (!(dailyFreeGb.value >= 0)) return ElMessage.error('每日赠送要 ≥ 0')
  if (!(level5GiftGb.value >= 0)) return ElMessage.error('开通原画质赠送要 ≥ 0')
  if (!(dailyCardGiftGb.value >= 0)) return ElMessage.error('普通日卡赠送要 ≥ 0')
  savingTraffic.value = true
  try {
    const res = await setSrtTrafficConfig({ rates: { ...rates }, minPct: minPct.value, dailyFreeGb: dailyFreeGb.value,
      level5GiftGb: level5GiftGb.value, dailyCardGiftGb: dailyCardGiftGb.value })
    ElMessage.success(res.message || '已保存')
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally { savingTraffic.value = false }
}

const loadAgents = async () => {
  try { agents.value = (await getAgentSimpleList()) || [] } catch (e) { /* ignore */ }
}

const loadDuration = async () => {
  try {
    const list = (await getSystemConfigs()) || []
    const item = list.find(c => (c.configKey || c.key) === DURATION_KEY)
    const v = item ? (item.configValue || item.value) : null
    if (v) durationHours.value = parseInt(v) || 12
  } catch (e) { /* ignore */ }
}

const saveDuration = async () => {
  savingDuration.value = true
  try {
    await setSystemConfig({ key: DURATION_KEY, value: String(durationHours.value), description: 'SRT全码默认开通时长（小时），开通时未指定则用此值，不跟会员到期' })
    ElMessage.success('已保存')
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally { savingDuration.value = false }
}

const doAgentPoints = async (sign) => {
  if (!agentId.value) return ElMessage.warning('请选择代理')
  busy.value = true
  try {
    const res = await adjustAgentPoints({ agentId: agentId.value, amount: sign * agentAmount.value, reason: agentReason.value })
    ElMessage.success('操作成功' + (res?.balanceText ? '，代理余额 ' + res.balanceText : ''))
    loadLogs(1)
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const doAgentSrtQuota = async () => {
  if (!agentId.value) return ElMessage.warning('请选择代理')
  busy.value = true
  try {
    await allocateQuota(agentId.value, { quotaType: 12, amount: agentQuota.value, reason: agentReason.value || 'SRT全码配额' })
    ElMessage.success('已加 SRT全码配额')
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

// 后端回 {userId, username, nickname}：提示里带上实际操作到的人，防止按昵称误操作
const who = (res) => res?.username ? `（ID ${res.userId} 账号 ${res.username}${res.nickname ? ' 昵称 ' + res.nickname : ''}）` : ''

const doUserPoints = async (sign) => {
  const user = userKey.value.trim()
  if (!user) return ElMessage.warning('请输入用户ID / 账号 / 昵称')
  busy.value = true
  try {
    const res = await adjustUserPoints({ user, amount: sign * userAmount.value, reason: userReason.value })
    ElMessage.success('操作成功' + who(res) + (res?.balanceText ? '，充值流量余额 ' + res.balanceText : ''))
    loadLogs(1)
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const doOpenSrtFull = async () => {
  const user = userKey.value.trim()
  if (!user) return ElMessage.warning('请输入用户ID / 账号 / 昵称')
  busy.value = true
  try {
    const body = { user }
    if (openHours.value) body.hours = openHours.value
    const res = await adminOpenSrtFull(body)
    ElMessage.success('SRT全码开通成功' + who(res))
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const loadLogs = async (page) => {
  logPage.value = page || 1
  logLoading.value = true
  try {
    const params = { page: logPage.value - 1, size: logSize.value }
    if (logOwnerType.value) params.ownerType = logOwnerType.value
    if (logUsername.value.trim()) params.username = logUsername.value.trim()
    if (logKind.value) params.kind = logKind.value
    const res = await getPointsLogs(params)
    logs.value = res?.list || []
    logTotal.value = res?.total || 0
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '加载流水失败')
  } finally { logLoading.value = false }
}

onMounted(() => {
  loadTraffic()
  loadAgents()
  loadDuration()
  loadLogs(1)
})
</script>

<style scoped>
.srt-points { padding: 4px; }
.mb { margin-bottom: 12px; }
.tip { color: #909399; font-size: 12px; }
.free { color: #909399; }
.log-header { display: flex; justify-content: space-between; align-items: center; }
.pager { margin-top: 12px; text-align: right; justify-content: flex-end; }
</style>
