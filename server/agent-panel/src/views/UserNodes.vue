<template>
  <div class="user-nodes">
    <el-card>
      <template #header>
        <div class="card-header">
          <span>用户节点 / 设备重置</span>
          <span class="scope-tip">{{ scopeTip }}</span>
        </div>
      </template>

      <div class="search-bar">
        <el-input
          v-model="keyword"
          placeholder="账号 / 昵称，或设备号（6 位以上）"
          clearable
          style="width: 320px;"
          @keyup.enter="doSearch"
        />
        <el-button type="primary" :loading="loading" @click="doSearch">搜索</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" stripe style="width: 100%; margin-top: 12px;" empty-text="搜索账号后显示（只显示你有权限操作的账号）">
        <el-table-column prop="username" label="账号" min-width="140" />
        <el-table-column prop="nickname" label="昵称" min-width="120" />
        <el-table-column prop="platform" label="平台" width="110" />
        <el-table-column label="激活" width="80">
          <template #default="{ row }">
            <el-tag :type="row.activated ? 'success' : 'info'" size="small">{{ row.activated ? '已激活' : '未激活' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归属" width="80">
          <template #default="{ row }">
            <el-tag :type="row.own ? 'primary' : 'warning'" size="small">{{ row.own ? '名下' : '其他' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="推流节点" min-width="260">
          <template #default="{ row }">
            <div>SRS：{{ row.srsNode || '自动' }}<span v-if="row.srsNode" class="exp">　{{ expireLabel(row.srsExpireAt, row.srsExpired, row.srsRemainingHours) }}</span></div>
            <div>SRT：{{ row.srtNode || '自动' }}<span v-if="row.srtNode" class="exp">　{{ expireLabel(row.srtExpireAt, row.srtExpired, row.srtRemainingHours) }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="360" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.canSetNode" size="small" type="primary" link @click="openNode(row)">推流节点</el-button>
            <!-- 重置芯片 / 退出程序和重置设备覆盖是同一个权限范围（row.canReset） -->
            <template v-if="row.canReset">
              <el-button size="small" type="danger" link @click="doReset(row)">重置设备覆盖</el-button>
              <el-button size="small" type="danger" link @click="resetChip(row, row.username)">重置芯片</el-button>
              <el-button size="small" type="warning" link @click="exitApp(row, row.username)">退出程序</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="nodeDialog" title="设置推流节点" width="560px">
      <div v-if="current" style="margin-bottom: 12px;">账号：{{ current.username }}（{{ current.platform }}）<span v-if="current.memberExpireAt" class="exp">　会员到期 {{ String(current.memberExpireAt).replace('T', ' ').slice(0, 16) }}</span></div>
      <el-form label-width="90px">
        <el-form-item label="SRS 节点">
          <el-select v-model="nodeForm.streamIpId" clearable placeholder="自动" style="width: 100%;">
            <el-option :value="null" label="自动" />
            <el-option v-for="n in srsNodes" :key="n.id" :value="n.id" :label="n.ip + (n.remark ? '（' + n.remark + '）' : '') + (n.enabled === false ? ' [停用]' : '')" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="nodeForm.streamIpId" label="SRS 到期">
          <NodeExpireInput v-model="nodeForm.srsHours" :member-hours="current?.memberHours ?? 0" />
        </el-form-item>
        <el-form-item label="SRT 节点">
          <el-select v-model="nodeForm.srtNodeId" clearable placeholder="自动" style="width: 100%;">
            <el-option :value="null" label="自动" />
            <el-option v-for="n in srtNodes" :key="n.id" :value="n.id" :label="n.name + '（' + n.host + '）' + (n.enabled === false ? ' [停用]' : '')" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="nodeForm.srtNodeId" label="SRT 到期">
          <NodeExpireInput v-model="nodeForm.srtHours" :member-hours="current?.memberHours ?? 0" />
        </el-form-item>
        <div class="tip">账号下次登录生效。SRS / SRT 分开指定、分开到期；到期按小时（0 = 不到期），到期后回到自动分配。</div>
      </el-form>
      <template #footer>
        <el-button @click="nodeDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveNode">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { searchDeviceUsers, getDeviceUserNodes, setDeviceUserStreamNode } from '@/api/agent'
import { resetOverride, resetChip, exitApp } from '@/utils/deviceOps'
import NodeExpireInput from '@/components/NodeExpireInput.vue'
import { expireLabel, initHours } from '@/utils/nodeExpire'

const userStore = useUserStore()
const keyword = ref('')
const rows = ref([])
const loading = ref(false)

const SCOPE = { 0: '无', 1: '名下', 2: '全网' }
const scopeTip = computed(() => {
  const r = userStore.permResetOverride
  const n = userStore.permStreamNode
  return `重置设备覆盖 / 重置芯片 / 退出程序：${SCOPE[r]}　推流节点：${n === 1 ? '名下 + 未激活' : SCOPE[n]}`
})

const doSearch = async () => {
  const kw = keyword.value.trim()
  if (kw.length < 2) {
    ElMessage.warning('关键词至少 2 个字')
    return
  }
  loading.value = true
  try {
    const res = await searchDeviceUsers(kw)
    rows.value = res.rows || []
    if (!rows.value.length) ElMessage.info('没有你可操作的账号')
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

// 重置后设备号清空，重新搜一次让这一行的设备号 / 平台跟着变
const doReset = async (row) => {
  if (await resetOverride(row, row.username)) doSearch()
}

const nodeDialog = ref(false)
const saving = ref(false)
const current = ref(null)
const srsNodes = ref([])
const srtNodes = ref([])
const nodeForm = reactive({ streamIpId: null, srtNodeId: null, srsHours: 0, srtHours: 0 })
// 打开时的值：节点没换、小时没改就不传小时，后端保持原到期（不然每存一次都会按向上取整多出一点）
const orig = reactive({ streamIpId: null, srtNodeId: null, srsHours: 0, srtHours: 0 })

const openNode = async (row) => {
  current.value = row
  nodeForm.streamIpId = row.assignedStreamIpId ?? null
  nodeForm.srtNodeId = row.srtNodeId ?? null
  nodeForm.srsHours = initHours(row.srsExpireAt, row.srsExpired, row.srsRemainingHours)
  nodeForm.srtHours = initHours(row.srtExpireAt, row.srtExpired, row.srtRemainingHours)
  Object.assign(orig, nodeForm)
  if (!srsNodes.value.length && !srtNodes.value.length) {
    const res = await getDeviceUserNodes()
    srsNodes.value = res.srs || []
    srtNodes.value = res.srt || []
  }
  nodeDialog.value = true
}

const saveNode = async () => {
  saving.value = true
  try {
    const changed = (node, hours) => nodeForm[node] !== orig[node] || nodeForm[hours] !== orig[hours]
    const res = await setDeviceUserStreamNode(current.value.id, {
      streamIpId: nodeForm.streamIpId,
      srtNodeId: nodeForm.srtNodeId,
      srsExpireHours: changed('streamIpId', 'srsHours') ? (nodeForm.srsHours || 0) : undefined,
      srtExpireHours: changed('srtNodeId', 'srtHours') ? (nodeForm.srtHours || 0) : undefined
    })
    ElMessage.success(res.message || '已保存')
    nodeDialog.value = false
    doSearch()
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.card-header { display: flex; justify-content: space-between; align-items: center; }
.scope-tip { font-size: 12px; color: #909399; }
.search-bar { display: flex; gap: 8px; }
.tip { font-size: 12px; color: #909399; margin-left: 90px; }
.exp { font-size: 12px; color: #909399; }
</style>
