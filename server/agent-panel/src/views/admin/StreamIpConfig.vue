<template>
  <div class="page-container">
    <h2 class="page-title">SRS节点管理</h2>
    
    <!-- 说明卡片 -->
    <el-alert type="info" :closable="false" style="margin-bottom: 20px;">
      <template #title>
        <strong>节点分配规则（按容量自动分配）：</strong>
      </template>
      <div style="margin-top: 8px;">
        1. 用户登录时按优先级取第一台<strong>连接数没满、带宽也没到上限</strong>的节点，任一个到了就去下一台<br>
        2. 带宽上限 = 最大带宽 × 最高用到（默认 90%），按整台机器的流量算；同一台机器在「SRT管理 → 节点管理」填过就不用再填<br>
        &nbsp;&nbsp;&nbsp;只是带宽都到上限时：会员去占用最低的一台，非会员 / OTG 提示节点繁忙；已经在用的不会被赶走；手动指定的账号不看带宽<br>
        3. 用户WebSocket断开时，自动释放节点（连接数-1）<br>
        4. 优先级数字越小越优先分配
      </div>
    </el-alert>
    
    <!-- 操作区 -->
    <el-card class="filter-card">
      <el-button type="primary" @click="showAddDialog">
        <el-icon><Plus /></el-icon>
        添加SRS节点
      </el-button>
      <el-button @click="loadList">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
    </el-card>
    
    <!-- 列表 -->
    <el-card>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="ipAddress" label="IP地址" width="140">
          <template #default="{ row }">
            <span class="ip-text">{{ row.ipAddress }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="port" label="端口" width="70" />
        <el-table-column width="200">
          <template #header>
            <el-tooltip placement="top">
              <template #content>
                已分配：登录后被分到本节点、WebSocket 尚未断开的账号数（分配容量按它算）<br/>
                推流中：其中设备心跳 publishStatus=1（最近 60 秒在推流）的账号数，与「用户管理·在线」同口径
              </template>
              <span>连接数 <el-icon style="vertical-align: -2px"><QuestionFilled /></el-icon></span>
            </el-tooltip>
          </template>
          <template #default="{ row }">
            <div class="connection-info">
              <el-progress 
                :percentage="getConnectionPercent(row)" 
                :status="getConnectionStatus(row)"
                :stroke-width="16"
                :show-text="false"
                style="width: 80px; display: inline-block;"
              />
              <span class="connection-text" :class="getConnectionClass(row)">
                {{ row.currentConnections || 0 }} / {{ row.maxConnections || 50 }}
              </span>
            </div>
            <div class="streaming-info">
              推流中 <el-tag size="small" :type="(row.streamingConnections || 0) > 0 ? 'success' : 'info'" effect="plain">{{ row.streamingConnections || 0 }}</el-tag>
            </div>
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
        <el-table-column prop="priority" label="优先级" width="80">
          <template #default="{ row }">
            <el-tag size="small" type="info">{{ row.priority }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nodeLevel" label="分组" width="170">
          <template #default="{ row }">
            <el-tag v-if="(row.nodeLevel || 1) & 1" size="small" type="info" style="margin-right: 4px">会员级别1</el-tag>
            <el-tag v-if="(row.nodeLevel || 1) & 2" size="small" type="warning" style="margin-right: 4px">会员级别2</el-tag>
            <el-tag v-if="(row.nodeLevel || 1) & 4" size="small" type="success">非会员</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="otgGroup" label="OTG 分组" width="130">
          <template #default="{ row }">
            <el-tag v-if="(row.otgGroup || 0) & 1" size="small" type="warning" style="margin-right: 4px">OTG会员</el-tag>
            <el-tag v-if="(row.otgGroup || 0) & 2" size="small" type="success">OTG非会员</el-tag>
            <span v-if="!row.otgGroup">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="todesk" label="ToDesk" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.todesk" size="small" type="danger">ToDesk</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="120">
          <template #default="{ row }">
            {{ row.remark || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="enabled" label="状态" width="80">
          <template #default="{ row }">
            <el-switch 
              v-model="row.enabled" 
              @change="handleToggle(row)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" @click="showEditDialog(row)">编辑</el-button>
            <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 账号指定 SRS 节点（= 用户管理「指定节点」的 SRS 部分；SRT 指定在「SRT管理 → 节点管理」，两套分开） -->
    <el-card class="assign-card">
      <template #header>
        <div class="card-header">
          <span>账号指定节点（测试 / 大客户专用节点）</span>
          <div>
            <el-input v-model="assignUser" placeholder="设备账号" size="small" style="width: 180px; margin-right: 8px" clearable />
            <el-select v-model="assignNode" placeholder="选择 SRS 节点" size="small" style="width: 240px; margin-right: 8px">
              <el-option
                v-for="n in list"
                :key="n.id"
                :value="n.id"
                :label="n.ipAddress + (n.remark ? '（' + n.remark + '）' : '') + (n.enabled === false ? ' [停用]' : '')"
              />
            </el-select>
            <el-button size="small" type="primary" :loading="assigning" @click="doAssign">指定</el-button>
          </div>
        </div>
      </template>
      <div class="assign-expire">
        <span class="assign-expire-label">到期时间</span>
        <NodeExpireInput v-model="assignHours" :fetch-member="() => fetchMemberHours(assignUser)" />
      </div>
      <div class="form-tip" style="margin: 0 0 8px;">只管 SRS 节点，SRT 节点在「SRT管理 → 节点管理」单独指定。指定的节点启用且未满就用它，满了 / 停用 / 到期转自动；该账号下次登录生效。到期时间按小时（0 = 不到期），「按会员到期」= 账号当前等级到期时间换算成小时。</div>
      <el-empty v-if="!assignments.length" description="暂无指定（全部按优先级自动分配）" />
      <el-table v-else :data="assignments" border size="small">
        <el-table-column label="账号" prop="username" width="200" />
        <el-table-column label="昵称" prop="nickname" width="160" />
        <el-table-column label="SRS 节点">
          <template #default="{ row }">
            <template v-if="row.nodeIp">
              <span class="ip-text">{{ row.nodeIp }}</span>
              <span v-if="row.nodeRemark">（{{ row.nodeRemark }}）</span>
              <el-tag v-if="!row.nodeEnabled" type="info" size="small" style="margin-left: 6px">节点已停用→改走自动分配</el-tag>
            </template>
            <span v-else>（节点已删除，改走自动分配）</span>
          </template>
        </el-table-column>
        <el-table-column label="到期" width="240">
          <template #default="{ row }">
            <el-tag v-if="row.expired" type="info" size="small">{{ expireLabel(row.expireAt, row.expired, row.remainingHours) }}</el-tag>
            <span v-else>{{ expireLabel(row.expireAt, row.expired, row.remainingHours) }}</span>
          </template>
        </el-table-column>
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
      <div v-if="expireRow" style="margin-bottom: 10px;">账号：{{ expireRow.username }}　节点：{{ expireRow.nodeIp || ('#' + expireRow.streamIpId) }}</div>
      <NodeExpireInput v-if="expireRow" v-model="expireHours" :fetch-member="() => fetchMemberHours(expireRow.username)" />
      <div class="form-tip">从现在起算；0 = 不到期</div>
      <template #footer>
        <el-button @click="expireVisible = false">取消</el-button>
        <el-button type="primary" :loading="assigning" @click="saveExpire">保存</el-button>
      </template>
    </el-dialog>
    
    <!-- 添加/编辑对话框 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑SRS节点' : '添加SRS节点'" width="500px">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
        <el-form-item label="IP地址" prop="ipAddress">
          <el-input v-model="form.ipAddress" placeholder="如: 171.80.4.72" />
        </el-form-item>
        <el-form-item label="端口" prop="port">
          <el-input-number v-model="form.port" :min="1" :max="65535" />
        </el-form-item>
        <el-form-item label="最大连接数" prop="maxConnections">
          <el-input-number v-model="form.maxConnections" :min="1" :max="500" />
          <div class="form-tip">当前节点最多允许多少用户同时推流</div>
        </el-form-item>
        <el-form-item label="最大带宽M">
          <el-input-number v-model="form.bandwidthMbps" :min="0" :max="100000" />
          <div class="form-tip">机器买的带宽（Mbps）。0 = 没填：SRT 节点里同一台机器填了就用那边的，都没填就不按带宽判断</div>
        </el-form-item>
        <el-form-item label="最高用到 %">
          <el-input-number v-model="form.bandwidthPct" :min="1" :max="100" />
          <div class="form-tip"><template v-if="form.bandwidthMbps > 0">= {{ Math.round(form.bandwidthMbps * (form.bandwidthPct || 90) / 100) }}M，</template>到了新登录的就分到下一台</div>
        </el-form-item>
        <el-form-item label="优先级" prop="priority">
          <el-input-number v-model="form.priority" :min="1" :max="999" />
          <div class="form-tip">数字越小越优先分配</div>
        </el-form-item>
        <el-form-item label="分组">
          <el-checkbox-group v-model="form.nodeLevels">
            <el-checkbox :value="1">会员级别1</el-checkbox>
            <el-checkbox :value="2">会员级别2</el-checkbox>
            <el-checkbox :value="4">非会员</el-checkbox>
          </el-checkbox-group>
          <div class="form-tip">可多选。先按会员 / 非会员分开，两组互不借用：非会员（试用、日试用、会员已到期）只分到勾了「非会员」的节点，没有或全满就提示节点繁忙；会员只分到会员节点，再按级别：级别1 = 只能用 1920 以下档位的会员（等级 1、2），级别2 = 能用 1920 及以上档位的会员（含超高清 1920×1080：等级 3 及以上，或 SRT全码有效）。三组互不借用：级别2 没有节点 / 全满都不会用级别1 的节点，反过来也一样，请按需手动调节点。OTG 专版不看这里，看下面的「OTG 分组」；后台指定节点不看分组。会员节点不要勾「非会员」，否则会员节点 IP 会给到试用账号</div>
        </el-form-item>
        <el-form-item label="OTG 分组">
          <el-checkbox-group v-model="form.otgGroups">
            <el-checkbox :value="1">OTG会员</el-checkbox>
            <el-checkbox :value="2">OTG非会员</el-checkbox>
          </el-checkbox-group>
          <div class="form-tip">只管 OTG 专版（和安卓 / iOS 分开，只用 SRS 节点）。会员 / 非会员口径同上；OTG 会员只分到勾了「OTG会员」的节点，OTG 非会员只分到勾了「OTG非会员」的，两组互不借用，没有或全满都提示节点繁忙。都不勾 = 不给 OTG 用</div>
        </el-form-item>
        <el-form-item label="ToDesk">
          <el-checkbox v-model="form.todesk">远程控制节点</el-checkbox>
          <div class="form-tip">只管 PC 远程控制（ToDesk），和上面的会员分组、OTG 分组分开：勾不勾都不影响推流节点怎么分配。勾上 = 这台节点给远程控制当打洞 / 中转节点（节点上要装 coturn）；和「SRT管理 → 节点管理」里勾的合在一起用，同一台机器两边都勾只算一次。停用的节点不算</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="如: SRS主节点" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitting">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { 
  getStreamIpList, 
  getCarrierTypes, 
  addStreamIp, 
  updateStreamIp, 
  deleteStreamIp,
  toggleStreamIp,
  getSrsAssignments,
  setSrsAssignment,
  getSrsMemberHours
} from '@/api/admin'
import NodeExpireInput from '@/components/NodeExpireInput.vue'
import TodeskTurnCard from '@/components/TodeskTurnCard.vue'
import { expireLabel, initHours } from '@/utils/nodeExpire'
import { ElMessage, ElMessageBox } from 'element-plus'
import { QuestionFilled } from '@element-plus/icons-vue'

const loading = ref(false)
const submitting = ref(false)
const list = ref([])
const carrierTypes = ref([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const formRef = ref(null)

// 自动刷新定时器
let refreshTimer = null

const form = reactive({
  id: null,
  ipAddress: '',
  port: 1935,
  carrierType: 'ALL',
  priority: 100,
  maxConnections: 50,
  bandwidthMbps: 0,
  bandwidthPct: 90,
  nodeLevels: [1],
  otgGroups: [],
  todesk: false,
  remark: ''
})

// 级别掩码 ↔ 多选：1 = 会员级别1，2 = 会员级别2，4 = 非会员，可相加
const levelsOf = (mask) => [1, 2, 4].filter(b => ((mask || 1) & b) !== 0)
const maskOf = (levels) => (levels || []).reduce((s, b) => s | b, 0)
// OTG 分组掩码：1 = OTG会员，2 = OTG非会员，0 = 不给 OTG
const otgOf = (mask) => [1, 2].filter(b => ((mask || 0) & b) !== 0)

const rules = {
  ipAddress: [{ required: true, message: '请输入IP地址', trigger: 'blur' }],
  port: [{ required: true, message: '请输入端口', trigger: 'blur' }],
  maxConnections: [{ required: true, message: '请输入最大连接数', trigger: 'blur' }]
}

// 计算连接数百分比
const getConnectionPercent = (row) => {
  const current = row.currentConnections || 0
  const max = row.maxConnections || 50
  return Math.min(100, Math.round((current / max) * 100))
}

// 获取连接数状态颜色
const getConnectionStatus = (row) => {
  const percent = getConnectionPercent(row)
  if (percent >= 90) return 'exception'
  if (percent >= 70) return 'warning'
  return 'success'
}

// 获取连接数文字样式
const getConnectionClass = (row) => {
  const percent = getConnectionPercent(row)
  if (percent >= 90) return 'connection-full'
  if (percent >= 70) return 'connection-warning'
  return 'connection-normal'
}

// 加载列表
const loadList = async (showLoading = true) => {
  if (showLoading) loading.value = true
  try {
    const res = await getStreamIpList()
    list.value = res.data || []
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 账号指定 SRS 节点
const assignments = ref([])
const assignUser = ref('')
const assignNode = ref(null)
const assignHours = ref(0)
const assigning = ref(false)
const expireVisible = ref(false)
const expireRow = ref(null)
const expireHours = ref(0)

const fetchMemberHours = async (username) => {
  const u = (username || '').trim()
  if (!u) {
    ElMessage.warning('先填账号')
    return null
  }
  return await getSrsMemberHours(u)
}

const openExpire = (row) => {
  expireRow.value = row
  expireHours.value = initHours(row.expireAt, row.expired, row.remainingHours)
  expireVisible.value = true
}

const saveExpire = async () => {
  if (!expireRow.value?.streamIpId) return ElMessage.warning('节点已删除，请重新指定')
  assigning.value = true
  try {
    const res = await setSrsAssignment(expireRow.value.username, expireRow.value.streamIpId, expireHours.value || 0)
    ElMessage.success(res.message || '已保存')
    expireVisible.value = false
    await loadAssignments()
  } catch (e) {
    console.error(e)
  } finally {
    assigning.value = false
  }
}

const loadAssignments = async () => {
  try {
    const res = await getSrsAssignments()
    assignments.value = res.assignments || []
  } catch (e) {
    console.error(e)
  }
}

const doAssign = async () => {
  const u = (assignUser.value || '').trim()
  if (!u || !assignNode.value) return ElMessage.warning('请填写账号并选择节点')
  assigning.value = true
  try {
    const res = await setSrsAssignment(u, assignNode.value, assignHours.value || 0)
    ElMessage.success(res.message || '已指定')
    assignUser.value = ''
    assignHours.value = 0
    await loadAssignments()
  } catch (e) {
    console.error(e)
  } finally {
    assigning.value = false
  }
}

const unassign = async (username) => {
  try {
    const res = await setSrsAssignment(username, null)
    ElMessage.success(res.message || '已取消')
    await loadAssignments()
  } catch (e) {
    console.error(e)
  }
}

// 加载运营商类型（保留兼容）
const loadCarrierTypes = async () => {
  try {
    const res = await getCarrierTypes()
    carrierTypes.value = res.data || []
  } catch (e) {
    carrierTypes.value = [
      { value: 'ALL', label: '全部/三网通用' }
    ]
  }
}

// 显示添加对话框
const showAddDialog = () => {
  isEdit.value = false
  form.id = null
  form.ipAddress = ''
  form.port = 1935
  form.carrierType = 'ALL'
  form.priority = 100
  form.maxConnections = 50
  form.bandwidthMbps = 0
  form.bandwidthPct = 90
  form.nodeLevels = [1]
  form.otgGroups = []
  form.todesk = false
  form.remark = ''
  dialogVisible.value = true
}

// 显示编辑对话框
const showEditDialog = (row) => {
  isEdit.value = true
  form.id = row.id
  form.ipAddress = row.ipAddress
  form.port = row.port
  form.carrierType = row.carrierType || 'ALL'
  form.priority = row.priority
  form.maxConnections = row.maxConnections || 50
  form.bandwidthMbps = row.bandwidthMbps || 0
  form.bandwidthPct = row.bandwidthPct || 90
  form.nodeLevels = levelsOf(row.nodeLevel)
  form.otgGroups = otgOf(row.otgGroup)
  form.todesk = !!row.todesk
  form.remark = row.remark || ''
  dialogVisible.value = true
}

// 提交表单
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  const nodeLevel = maskOf(form.nodeLevels)
  if (!nodeLevel) return ElMessage.warning('级别至少选一个')
  const payload = { ...form, nodeLevel, otgGroup: maskOf(form.otgGroups) }
  delete payload.nodeLevels
  delete payload.otgGroups
  
  submitting.value = true
  try {
    if (isEdit.value) {
      await updateStreamIp(form.id, payload)
      ElMessage.success('更新成功')
    } else {
      await addStreamIp(payload)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    loadList()
  } catch (e) {
    console.error(e)
  } finally {
    submitting.value = false
  }
}

// 切换启用状态
const handleToggle = async (row) => {
  try {
    await toggleStreamIp(row.id, row.enabled)
    ElMessage.success(row.enabled ? '已启用' : '已禁用')
  } catch (e) {
    row.enabled = !row.enabled
    console.error(e)
  }
}

// 删除
const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定要删除SRS节点 "${row.ipAddress}" 吗？`,
      '确认删除',
      { type: 'warning' }
    )
    
    await deleteStreamIp(row.id)
    ElMessage.success('删除成功')
    loadList()
  } catch (e) {
    if (e !== 'cancel') console.error(e)
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

// 启动自动刷新（每10秒更新连接数）
const startAutoRefresh = () => {
  refreshTimer = setInterval(() => {
    loadList(false)  // 静默刷新，不显示loading
  }, 10000)
}

// 停止自动刷新
const stopAutoRefresh = () => {
  if (refreshTimer) {
    clearInterval(refreshTimer)
    refreshTimer = null
  }
}

onMounted(() => {
  loadList()
  loadAssignments()
  loadCarrierTypes()
  startAutoRefresh()
})

// 组件卸载时停止刷新
onUnmounted(() => {
  stopAutoRefresh()
})
</script>

<style lang="scss" scoped>
.filter-card {
  margin-bottom: 20px;
}

.assign-card {
  margin-top: 20px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.assign-expire {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 6px;
}

.assign-expire-label {
  font-size: 13px;
  color: #606266;
  line-height: 24px;
}

.ip-text {
  font-family: monospace;
  font-weight: bold;
}

.streaming-info {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
}

.form-tip {
  font-size: 12px;
  color: #909399;
  margin-top: 4px;
}

.connection-info {
  display: flex;
  align-items: center;
  gap: 8px;
}

.connection-text {
  font-size: 13px;
  font-weight: bold;
  min-width: 55px;
}

.connection-normal {
  color: #67c23a;
}

.connection-warning {
  color: #e6a23c;
}

.connection-full {
  color: #f56c6c;
}
</style>

