<template>
  <div class="srt-traffic">
    <el-tabs v-model="tab">
      <!-- 实时 -->
      <el-tab-pane label="实时" name="live">
        <div class="toolbar">
          <el-switch v-model="autoRefresh" active-text="每 10 秒自动刷新" />
          <el-button size="small" :loading="liveLoading" @click="loadLive">刷新</el-button>
        </div>
        <el-empty v-if="!liveNodes.length" description="暂无节点" />
        <el-card v-for="n in liveNodes" :key="n.host" shadow="never" class="block">
          <template #header>
            <div class="card-header">
              <span>
                <b>{{ n.name }}</b> <span class="mono">{{ n.host }}</span>
                <el-tag v-if="n.snapshot && n.snapshot.online" type="success" size="small">在线</el-tag>
                <el-tag v-else-if="n.snapshot" type="danger" size="small">离线（{{ n.snapshot.ageSec }}s 未上报）</el-tag>
                <el-tag v-else type="warning" size="small">未上报（节点未装上报服务）</el-tag>
              </span>
              <span v-if="n.snapshot" class="mono summary">
                出 {{ mbps(n.snapshot.txMbps) }}<template v-if="n.bandwidthMbps > 0">（{{ pct(n.snapshot.txMbps, n.bandwidthMbps) }}% / {{ n.bandwidthMbps }}M）</template>
                · 入 {{ mbps(n.snapshot.rxMbps) }} · 推流 {{ n.snapshot.publishers }}<template v-if="n.maxStreams > 0">/{{ n.maxStreams }}</template>
                · 观看 {{ n.snapshot.readers }} · 负载 {{ n.snapshot.load1 }}（{{ n.snapshot.cpus }}核） · 剩余内存 {{ n.snapshot.memAvailMb }}M
                · MediaMTX {{ n.snapshot.mediamtxVersion || '?' }}
              </span>
            </div>
          </template>
          <template v-if="n.snapshot">
            <div class="sub-title">流（{{ (n.snapshot.paths || []).length }}）</div>
            <el-table :data="n.snapshot.paths || []" border size="small" empty-text="当前没有流">
              <el-table-column label="流名" prop="name" min-width="220" show-overflow-tooltip />
              <el-table-column label="推流账号" prop="username" width="140" />
              <el-table-column label="状态" width="80">
                <template #default="{ row }"><el-tag :type="row.ready ? 'success' : 'info'" size="small">{{ row.ready ? '推流中' : '等待' }}</el-tag></template>
              </el-table-column>
              <el-table-column label="入 kbps" prop="inKbps" width="90" />
              <el-table-column label="观看" prop="readers" width="60" />
              <el-table-column label="出 kbps（全部观看）" prop="outKbps" width="140" />
              <el-table-column label="累计 入 / 出" width="170">
                <template #default="{ row }"><span class="mono">{{ size(row.bytesIn) }} / {{ size(row.bytesOut) }}</span></template>
              </el-table-column>
              <el-table-column label="开始时间" min-width="160">
                <template #default="{ row }">{{ fmtTime(row.readyTime) }}</template>
              </el-table-column>
            </el-table>
            <div class="sub-title">SRT 连接（{{ (n.snapshot.conns || []).length }}）</div>
            <el-table :data="n.snapshot.conns || []" border size="small" empty-text="当前没有 SRT 连接">
              <el-table-column label="类型" width="80">
                <template #default="{ row }"><el-tag :type="row.state === 'publish' ? 'warning' : ''" size="small">{{ stateName(row.state) }}</el-tag></template>
              </el-table-column>
              <el-table-column label="流名" prop="path" min-width="200" show-overflow-tooltip />
              <el-table-column label="账号" prop="username" width="120" />
              <el-table-column label="对端" prop="remoteAddr" width="170" />
              <el-table-column label="RTT ms" prop="msRTT" width="80">
                <template #default="{ row }">{{ num(row.msRTT, 0) }}</template>
              </el-table-column>
              <el-table-column label="收 / 发 Mbps" width="120">
                <template #default="{ row }">{{ num(row.mbpsReceiveRate) }} / {{ num(row.mbpsSendRate) }}</template>
              </el-table-column>
              <el-table-column label="丢包 收/发" width="110">
                <template #default="{ row }">{{ row.packetsReceivedLoss ?? '-' }} / {{ row.packetsSendLoss ?? '-' }}</template>
              </el-table-column>
              <el-table-column label="重传" width="70">
                <template #default="{ row }">{{ row.packetsRetrans ?? row.packetsReceivedRetrans ?? '-' }}</template>
              </el-table-column>
              <el-table-column label="迟到丢弃 收/发" width="120">
                <template #default="{ row }">{{ row.packetsReceivedDrop ?? '-' }} / {{ row.packetsSendDrop ?? '-' }}</template>
              </el-table-column>
              <el-table-column label="连接时间" min-width="160">
                <template #default="{ row }">{{ fmtTime(row.created) }}</template>
              </el-table-column>
            </el-table>
          </template>
        </el-card>
      </el-tab-pane>

      <!-- 节点·日 -->
      <el-tab-pane label="节点日统计" name="daily">
        <div class="toolbar">
          <el-radio-group v-model="days" size="small" @change="loadDaily">
            <el-radio-button :value="7">近 7 天</el-radio-button>
            <el-radio-button :value="14">近 14 天</el-radio-button>
            <el-radio-button :value="30">近 30 天</el-radio-button>
          </el-radio-group>
          <el-button size="small" :loading="dailyLoading" @click="loadDaily">刷新</el-button>
          <span class="mono summary">合计：出 {{ size(dailyTotal.tx) }} · 入 {{ size(dailyTotal.rx) }}</span>
        </div>
        <el-table :data="dailyRows" border size="small" v-loading="dailyLoading" empty-text="暂无数据（节点开始上报后才有）">
          <el-table-column label="日期" prop="day" width="120" />
          <el-table-column label="节点" prop="nodeHost" width="160" />
          <el-table-column label="出口（发送）" width="130">
            <template #default="{ row }"><span class="mono">{{ size(row.txBytes) }}</span></template>
          </el-table-column>
          <el-table-column label="入口（接收）" width="130">
            <template #default="{ row }"><span class="mono">{{ size(row.rxBytes) }}</span></template>
          </el-table-column>
          <el-table-column label="峰值出 Mbps" prop="peakTxMbps" width="110" />
          <el-table-column label="峰值入 Mbps" prop="peakRxMbps" width="110" />
          <el-table-column label="峰值推流" prop="peakPublishers" width="90" />
          <el-table-column label="峰值观看" prop="peakReaders" width="90" />
          <el-table-column label="更新时间" min-width="160">
            <template #default="{ row }">{{ fmtTime(row.updatedAt) }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 按流·日 -->
      <el-tab-pane label="按流统计" name="streams">
        <div class="toolbar">
          <el-date-picker v-model="streamDay" type="date" value-format="YYYY-MM-DD" size="small" :clearable="false" style="width: 150px" @change="loadStreams" />
          <el-input v-model="streamUser" placeholder="按账号筛选" size="small" clearable style="width: 180px" @keyup.enter="loadStreams" @clear="loadStreams" />
          <el-button size="small" type="primary" :loading="streamLoading" @click="loadStreams">查询</el-button>
          <span class="mono summary">合计：出 {{ size(streamTotal.out) }} · 入 {{ size(streamTotal.in) }}（{{ streamRows.length }} 条，最多显示 500）</span>
        </div>
        <el-table :data="streamRows" border size="small" v-loading="streamLoading" empty-text="该日没有记录">
          <el-table-column label="流名" prop="path" min-width="230" show-overflow-tooltip />
          <el-table-column label="推流账号" prop="username" width="140" />
          <el-table-column label="节点" prop="nodeHost" width="150" />
          <el-table-column label="入（推流）" width="110">
            <template #default="{ row }"><span class="mono">{{ size(row.bytesIn) }}</span></template>
          </el-table-column>
          <el-table-column label="出（全部观看）" width="120">
            <template #default="{ row }"><span class="mono">{{ size(row.bytesOut) }}</span></template>
          </el-table-column>
          <el-table-column label="最多观看" prop="maxReaders" width="90" />
          <el-table-column label="首次 / 最后" min-width="260">
            <template #default="{ row }">{{ fmtTime(row.firstSeen) }} ~ {{ fmtTime(row.lastSeen) }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { getSrtTrafficLive, getSrtTrafficDaily, getSrtTrafficStreams } from '@/api/admin'

const tab = ref('live')
const autoRefresh = ref(true)
const liveLoading = ref(false)
const liveNodes = ref([])
const days = ref(14)
const dailyLoading = ref(false)
const dailyRows = ref([])
const today = () => {
  const d = new Date()
  const p = (x) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}
const streamDay = ref(today())
const streamUser = ref('')
const streamLoading = ref(false)
const streamRows = ref([])
let timer = null

const mbps = (v) => `${Number(v || 0).toFixed(2)}Mbps`
const pct = (v, cap) => Math.round((Number(v || 0) / cap) * 100)
const num = (v, d = 2) => (v === undefined || v === null || isNaN(Number(v))) ? '-' : Number(v).toFixed(d)
const size = (b) => {
  const v = Number(b || 0)
  if (v >= 1024 ** 3) return `${(v / 1024 ** 3).toFixed(2)} GB`
  if (v >= 1024 ** 2) return `${(v / 1024 ** 2).toFixed(1)} MB`
  if (v >= 1024) return `${(v / 1024).toFixed(0)} KB`
  return `${v} B`
}
const fmtTime = (t) => {
  if (!t) return '-'
  const s = String(t).replace('T', ' ')
  return s.length > 19 ? s.substring(0, 19) : s
}
const stateName = (s) => ({ publish: '推流', read: '观看', idle: '空闲' }[s] || s || '-')

const dailyTotal = computed(() => dailyRows.value.reduce((a, r) => ({ tx: a.tx + Number(r.txBytes || 0), rx: a.rx + Number(r.rxBytes || 0) }), { tx: 0, rx: 0 }))
const streamTotal = computed(() => streamRows.value.reduce((a, r) => ({ out: a.out + Number(r.bytesOut || 0), in: a.in + Number(r.bytesIn || 0) }), { out: 0, in: 0 }))

const loadLive = async (silent = false) => {
  if (!silent) liveLoading.value = true
  try {
    const res = await getSrtTrafficLive()
    liveNodes.value = res.nodes || []
  } catch (e) { /* 静默 */ } finally {
    liveLoading.value = false
  }
}
const loadDaily = async () => {
  dailyLoading.value = true
  try {
    const res = await getSrtTrafficDaily(days.value)
    dailyRows.value = res.rows || []
  } finally {
    dailyLoading.value = false
  }
}
const loadStreams = async () => {
  streamLoading.value = true
  try {
    const res = await getSrtTrafficStreams(streamDay.value, (streamUser.value || '').trim())
    streamRows.value = res.rows || []
  } finally {
    streamLoading.value = false
  }
}

const startTimer = () => {
  stopTimer()
  if (autoRefresh.value) timer = setInterval(() => { if (tab.value === 'live') loadLive(true) }, 10000)
}
const stopTimer = () => { if (timer) { clearInterval(timer); timer = null } }
watch(autoRefresh, startTimer)
watch(tab, (t) => {
  if (t === 'daily' && !dailyRows.value.length) loadDaily()
  if (t === 'streams' && !streamRows.value.length) loadStreams()
})

onMounted(async () => { await loadLive(); startTimer() })
onBeforeUnmount(stopTimer)
</script>

<style scoped>
.srt-traffic { display: flex; flex-direction: column; gap: 12px; }
.toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; flex-wrap: wrap; }
.block { margin-bottom: 12px; }
.card-header { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }
.summary { color: #606266; font-size: 12px; }
.sub-title { margin: 8px 0 6px; font-weight: 600; color: #303133; }
.mono { font-family: Consolas, monospace; font-size: 12px; }
</style>
