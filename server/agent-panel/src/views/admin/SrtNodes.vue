<template>
  <div class="srt-nodes">
    <el-alert type="info" :closable="false" show-icon class="tip-alert" title="SRT直推节点（MediaMTX，推 / 拉同一台）">
      <div>设备（金凤凰 Android / srtapp / iOS 新版）登录时分配 SRT 节点（与 SRS 节点互相独立）：<b>账号指定</b> &gt; 启用节点按<b>优先级</b>（数字小优先），取第一台<b>推流数没满、带宽也没到上限</b>的，任一个到了就去下一台 &gt; 只是带宽都到上限时会员去占用最低的一台 &gt; 推流数都满时挤第一台。非会员没有空节点就提示节点繁忙；账号指定的不看推流数和带宽。节点改动只影响<b>之后登录</b>的设备。</div>
      <div>· 实时状态来自节点每 10 秒上报（节点上装 <code>mediamtx-stats-report</code> 服务）；超过 45 秒没上报显示离线。</div>
      <div>· 节点地址自动加入回调白名单（鉴权 / 生命周期 / 流量上报）。</div>
      <div>· 与「SRS节点管理」是<b>两套独立的池子</b>：这里的节点只要装 MediaMTX，不需要装 SRS；SRS 节点也不需要装 MediaMTX。同一台机器两样都装也可以（MediaMTX 只开 SRT 8890/udp + 网页播放 8889/8189，<b>RTMP 必须关</b>，否则和 SRS 抢 1935），人数上限两边各算各的；带宽按整台机器算，两边都会看，只填一边就行。</div>
    </el-alert>

    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>节点列表</span>
          <div>
            <el-switch v-model="autoRefresh" active-text="自动刷新" style="margin-right: 12px" />
            <el-button size="small" :loading="loading" @click="load">刷新</el-button>
            <el-button size="small" type="primary" @click="openEdit()">新增节点</el-button>
          </div>
        </div>
      </template>
      <el-table :data="nodes" border v-loading="loading" size="small">
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag v-if="!row.enabled" type="info" size="small">已停用</el-tag>
            <el-tag v-else-if="row.live.online" type="success" size="small">在线</el-tag>
            <el-tag v-else-if="row.live.everReported" type="danger" size="small">离线</el-tag>
            <el-tag v-else type="warning" size="small">未上报</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="名称" prop="name" min-width="130" />
        <el-table-column label="地址" min-width="160">
          <template #default="{ row }"><span class="mono">{{ row.host }}:{{ row.port }}</span></template>
        </el-table-column>
        <el-table-column label="优先级" prop="priority" width="70" />
        <el-table-column label="分组" width="170">
          <template #default="{ row }">
            <el-tag v-if="(row.nodeLevel || 1) & 1" size="small" type="info" style="margin-right: 4px">会员级别1</el-tag>
            <el-tag v-if="(row.nodeLevel || 1) & 2" size="small" type="warning" style="margin-right: 4px">会员级别2</el-tag>
            <el-tag v-if="(row.nodeLevel || 1) & 4" size="small" type="success">非会员</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="ToDesk" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.todesk" size="small" type="danger">ToDesk</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="推流 / 上限" width="100">
          <template #default="{ row }">
            {{ row.live.online ? row.live.publishers : '-' }} / {{ row.maxStreams > 0 ? row.maxStreams : '不限' }}
          </template>
        </el-table-column>
        <el-table-column label="带宽 / 上限" width="190">
          <template #header>
            <el-tooltip placement="top">
              <template #content>
                这台机器最近 1 分钟平均流量（收、发取大的那个；SRS、SRT、远程中转都算在内）/ 上限（最大带宽 × 最高用到）<br/>
                到了上限，自动分配就去下一台；流量「-」= 节点没上报，只按人数判断
              </template>
              <span>带宽 / 上限</span>
            </el-tooltip>
          </template>
          <template #default="{ row }">
            <template v-if="row.bw">
              {{ row.bw.usedMbps == null ? '-' : row.bw.usedMbps + 'M' }} / {{ row.bw.maxMbps > 0 ? row.bw.limitMbps + 'M' : '没填' }}
              <div v-if="row.bw.maxMbps > 0" style="color: #909399; font-size: 12px">最大 {{ row.bw.maxMbps }}M，最高用到 {{ row.bw.pct }}%</div>
              <el-tag v-if="row.bw.over" type="danger" size="small">到上限，分到下一台</el-tag>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="PC缓冲" width="80">
          <template #default="{ row }">{{ row.pcJitterMs > 0 ? row.pcJitterMs + 'ms' : '默认' }}</template>
        </el-table-column>
        <el-table-column label="观看" width="60">
          <template #default="{ row }">{{ row.live.online ? row.live.readers : '-' }}</template>
        </el-table-column>
        <el-table-column label="出口（发送）" width="100">
          <template #default="{ row }"><span class="mono">{{ row.live.online ? fmtMbps(row.live.txMbps) : '-' }}</span></template>
        </el-table-column>
        <el-table-column label="入口（接收）" width="100">
          <template #default="{ row }"><span class="mono">{{ row.live.online ? fmtMbps(row.live.rxMbps) : '-' }}</span></template>
        </el-table-column>
        <el-table-column label="负载 / 内存" width="150">
          <template #default="{ row }">
            <span v-if="row.live.online" class="mono">{{ row.live.load1 }}（{{ row.live.cpus }}核） / 剩 {{ row.live.memAvailMb }}M</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="备注" prop="remark" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" :type="row.enabled ? 'warning' : 'success'" plain @click="toggle(row)">{{ row.enabled ? '停用' : '启用' }}</el-button>
            <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>账号指定节点（测试 / 大客户专用节点）</span>
          <div>
            <el-input v-model="assignUser" placeholder="设备账号" size="small" style="width: 180px; margin-right: 8px" clearable />
            <el-select v-model="assignNode" placeholder="选择节点" size="small" style="width: 220px; margin-right: 8px">
              <el-option v-for="n in nodes" :key="n.id" :label="`${n.name}（${n.host}）`" :value="n.id" />
            </el-select>
            <el-button size="small" type="primary" @click="doAssign">指定</el-button>
          </div>
        </div>
      </template>
      <div class="assign-expire">
        <span class="assign-expire-label">到期时间</span>
        <NodeExpireInput v-model="assignHours" :fetch-member="() => fetchMemberHours(assignUser)" />
      </div>
      <div class="tip" style="margin: 0 0 8px;">只管 SRT 节点，SRS 节点在「SRS节点管理」单独指定。到期时间按小时（0 = 不到期），到期后该账号回到自动分配；「按会员到期」= 账号当前等级到期时间换算成小时。</div>
      <el-empty v-if="!assignments.length" description="暂无指定（全部按优先级自动分配）" />
      <el-table v-else :data="assignments" border size="small">
        <el-table-column label="账号" prop="username" width="200" />
        <el-table-column label="节点">
          <template #default="{ row }">
            {{ row.nodeName }} <span class="mono">{{ row.nodeHost }}</span>
            <el-tag v-if="row.nodeHost && !row.nodeEnabled" type="info" size="small">节点已停用→改走自动分配</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="到期" width="240">
          <template #default="{ row }">
            <el-tag v-if="row.expired" type="info" size="small">{{ expireLabel(row.expireAt, row.expired, row.remainingHours) }}</el-tag>
            <span v-else>{{ expireLabel(row.expireAt, row.expired, row.remainingHours) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" prop="updatedAt" width="180" />
        <el-table-column label="操作" width="170">
          <template #default="{ row }">
            <el-button size="small" plain @click="openExpire(row)">改到期</el-button>
            <el-button size="small" type="danger" plain @click="unassign(row.username)">取消</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <TodeskTurnCard />

    <el-dialog v-model="expireVisible" title="修改到期时间" width="460px">
      <div v-if="expireRow" style="margin-bottom: 10px;">账号：{{ expireRow.username }}　节点：{{ expireRow.nodeName }}</div>
      <NodeExpireInput v-if="expireRow" v-model="expireHours" :fetch-member="() => fetchMemberHours(expireRow.username)" />
      <div class="tip" style="margin-left: 0">从现在起算；0 = 不到期</div>
      <template #footer>
        <el-button @click="expireVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveExpire">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="editVisible" :title="form.id ? '编辑节点' : '新增节点'" width="520px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="名称" required><el-input v-model="form.name" maxlength="64" /></el-form-item>
        <el-form-item label="地址" required><el-input v-model="form.host" placeholder="公网 IP 或域名" /></el-form-item>
        <el-form-item label="SRT 端口"><el-input-number v-model="form.port" :min="1" :max="65535" :controls="false" /></el-form-item>
        <el-form-item label="启用"><el-switch v-model="form.enabled" /></el-form-item>
        <el-form-item label="优先级"><el-input-number v-model="form.priority" :min="0" :max="10000" /><span class="tip">数字小优先</span></el-form-item>
        <el-form-item label="最大推流数"><el-input-number v-model="form.maxStreams" :min="0" :max="10000" /><span class="tip">0=不限；满了新设备分到下一台</span></el-form-item>
        <el-form-item label="最大带宽Mbps"><el-input-number v-model="form.bandwidthMbps" :min="0" :max="100000" /><span class="tip">机器买的带宽；0=没填，不按带宽判断</span></el-form-item>
        <el-form-item label="最高用到 %"><el-input-number v-model="form.bandwidthPct" :min="1" :max="100" /><span class="tip"><template v-if="form.bandwidthMbps > 0">= {{ Math.round(form.bandwidthMbps * (form.bandwidthPct || 90) / 100) }}M，</template>到了新设备就分到下一台</span></el-form-item>
        <el-form-item label="PC拉流缓冲ms"><el-input-number v-model="form.pcJitterMs" :min="0" :max="1000" :step="10" /><span class="tip">0=PC 默认 80；跨洋节点（香港 / 美国）建议 400，容得下一次重传</span></el-form-item>
        <el-form-item label="分组">
          <el-checkbox-group v-model="form.nodeLevels">
            <el-checkbox :value="1">会员级别1</el-checkbox>
            <el-checkbox :value="2">会员级别2</el-checkbox>
            <el-checkbox :value="4">非会员</el-checkbox>
          </el-checkbox-group>
          <div class="tip">可多选。先按会员 / 非会员分开，两组互不借用：非会员（试用、日试用、会员已到期）只分到勾了「非会员」的节点，没有或全满就提示节点繁忙；会员只分到会员节点，再按级别：级别1 = 只能用 1920 以下档位的会员（等级 1、2），级别2 = 能用 1920 及以上档位的会员（含超高清 1920×1080：等级 3 及以上，或 SRT全码有效）。三组互不借用：级别2 没有节点 / 全满都不会用级别1 的节点，反过来也一样，请按需手动调节点。OTG 专版不用 SRT 节点（在「SRS节点管理」的「OTG 分组」里单独分），账号指定节点不看分组。会员节点不要勾「非会员」</div>
        </el-form-item>
        <el-form-item label="ToDesk">
          <el-checkbox v-model="form.todesk">远程控制节点</el-checkbox>
          <div class="tip">只管 PC 远程控制（ToDesk），和上面的会员分组分开：勾不勾都不影响 SRT 节点怎么分配。勾上 = 这台节点给远程控制当打洞 / 中转节点（节点上要装 coturn）；和「SRS节点管理」里勾的合在一起用，同一台机器两边都勾只算一次。停用的节点不算</div>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getSrtNodes, saveSrtNode, deleteSrtNode, getSrtAssignments, setSrtAssignment, getSrtMemberHours } from '@/api/admin'
import NodeExpireInput from '@/components/NodeExpireInput.vue'
import TodeskTurnCard from '@/components/TodeskTurnCard.vue'
import { expireLabel, initHours } from '@/utils/nodeExpire'

const loading = ref(false)
const saving = ref(false)
const nodes = ref([])
const assignments = ref([])
const autoRefresh = ref(true)
const editVisible = ref(false)
const form = reactive({})
const assignUser = ref('')
const assignNode = ref(null)
const assignHours = ref(0)
const expireVisible = ref(false)
const expireRow = ref(null)
const expireHours = ref(0)
let timer = null

const fetchMemberHours = async (username) => {
  const u = (username || '').trim()
  if (!u) {
    ElMessage.warning('先填账号')
    return null
  }
  return await getSrtMemberHours(u)
}

const openExpire = (row) => {
  expireRow.value = row
  expireHours.value = initHours(row.expireAt, row.expired, row.remainingHours)
  expireVisible.value = true
}

const saveExpire = async () => {
  if (!expireRow.value?.nodeHost) return ElMessage.warning('节点已删除，请重新指定')
  saving.value = true
  try {
    const res = await setSrtAssignment(expireRow.value.username, expireRow.value.nodeId, expireHours.value || 0)
    ElMessage.success(res.message || '已保存')
    expireVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

const fmtMbps = (v) => `${Number(v || 0).toFixed(2)} Mbps`

const load = async () => {
  loading.value = true
  try {
    const [n, a] = await Promise.all([getSrtNodes(), getSrtAssignments()])
    nodes.value = n.nodes || []
    assignments.value = a.assignments || []
  } finally {
    loading.value = false
  }
}

const refreshSilently = async () => {
  try {
    const n = await getSrtNodes()
    nodes.value = n.nodes || []
  } catch (e) { /* 静默 */ }
}

const openEdit = (row) => {
  Object.keys(form).forEach(k => delete form[k])
  Object.assign(form, row
    ? { id: row.id, name: row.name, host: row.host, port: row.port, enabled: row.enabled, priority: row.priority,
        maxStreams: row.maxStreams, bandwidthMbps: row.bandwidthMbps, bandwidthPct: row.bandwidthPct || 90, pcJitterMs: row.pcJitterMs || 0,
        nodeLevels: [1, 2, 4].filter(b => ((row.nodeLevel || 1) & b) !== 0), todesk: !!row.todesk, remark: row.remark || '' }
    : { name: '', host: '', port: 8890, enabled: true, priority: 100, maxStreams: 0, bandwidthMbps: 0, bandwidthPct: 90, pcJitterMs: 0, nodeLevels: [1], todesk: false, remark: '' })
  editVisible.value = true
}

const save = async () => {
  if (!form.name || !form.host) return ElMessage.warning('名称和地址必填')
  const nodeLevel = (form.nodeLevels || []).reduce((s, b) => s | b, 0)
  if (!nodeLevel) return ElMessage.warning('级别至少选一个')
  saving.value = true
  try {
    const payload = { ...form, host: String(form.host).trim(), nodeLevel }
    delete payload.nodeLevels
    const res = await saveSrtNode(payload)
    ElMessage.success(res.message || '已保存')
    editVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

const toggle = async (row) => {
  await saveSrtNode({ ...row, live: undefined, bw: undefined, enabled: !row.enabled })
  ElMessage.success(row.enabled ? '已停用（不再分配新设备）' : '已启用')
  await load()
}

const remove = async (row) => {
  await ElMessageBox.confirm(`删除节点「${row.name}」（${row.host}）？已在推的设备不受影响，下次登录重新分配。`, '确认', { type: 'warning' })
  const res = await deleteSrtNode(row.id)
  ElMessage.success(res.message || '已删除')
  await load()
}

const doAssign = async () => {
  const u = (assignUser.value || '').trim()
  if (!u || !assignNode.value) return ElMessage.warning('请填写账号并选择节点')
  const res = await setSrtAssignment(u, assignNode.value, assignHours.value || 0)
  ElMessage.success(res.message || '已指定')
  assignUser.value = ''
  assignHours.value = 0
  await load()
}

const unassign = async (username) => {
  const res = await setSrtAssignment(username, null)
  ElMessage.success(res.message || '已取消')
  await load()
}

const startTimer = () => {
  stopTimer()
  if (autoRefresh.value) timer = setInterval(refreshSilently, 10000)
}
const stopTimer = () => { if (timer) { clearInterval(timer); timer = null } }
watch(autoRefresh, startTimer)

onMounted(async () => { await load(); startTimer() })
onBeforeUnmount(stopTimer)
</script>

<style scoped>
.srt-nodes { display: flex; flex-direction: column; gap: 12px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.tip-alert { margin-bottom: 4px; }
.tip { margin-left: 8px; color: #909399; font-size: 12px; }
.mono { font-family: Consolas, monospace; font-size: 12px; }
.assign-expire { display: flex; align-items: flex-start; gap: 8px; margin-bottom: 6px; }
.assign-expire-label { font-size: 13px; color: #606266; line-height: 24px; }
</style>
