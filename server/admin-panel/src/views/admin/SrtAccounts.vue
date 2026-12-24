<template>
  <div class="srt-accounts">
    <el-card shadow="never" class="mb">
      <template #header>
        <div class="bar">
          <el-radio-group v-model="filter" size="small" @change="load(1)">
            <el-radio-button label="opened">已开通SRT全码 {{ counts.opened ?? '' }}</el-radio-button>
            <el-radio-button label="full">有效 {{ counts.active ?? '' }}</el-radio-button>
            <el-radio-button label="expired">已过期 {{ counts.expired ?? '' }}</el-radio-button>
            <el-radio-button label="paid">有充值流量 {{ counts.paid ?? '' }}</el-radio-button>
            <el-radio-button label="banned">SRT码档已停用 {{ counts.banned ?? '' }}</el-radio-button>
            <el-radio-button label="srt">用过SRT</el-radio-button>
            <el-radio-button label="all">全部用户</el-radio-button>
          </el-radio-group>
          <div>
            <el-input v-model="keyword" placeholder="ID / 账号 / 昵称 / 备注，模糊搜，空格分多个词" clearable size="small"
                      style="width: 260px; margin-right: 8px" @keyup.enter="search" @clear="load(1)" />
            <el-button size="small" type="primary" @click="search">搜索</el-button>
          </div>
        </div>
      </template>
      <el-table :data="list" v-loading="loading" size="small" border>
        <el-table-column prop="userId" label="ID" width="75" />
        <el-table-column prop="username" label="账号" min-width="130" />
        <el-table-column prop="nickname" label="昵称" min-width="100" show-overflow-tooltip />
        <el-table-column label="SRT码档" width="96">
          <template #default="{ row }">
            <el-tooltip v-if="row.srtHighDisabled" :content="row.srtHighDisabledReason || '无原因'" placement="top">
              <el-tag type="danger" size="small">已停用</el-tag>
            </el-tooltip>
            <el-tag v-else type="success" size="small">正常</el-tag>
            <el-tooltip v-if="row.banned" :content="'账号已封禁：' + (row.banReason || '无原因')" placement="top">
              <el-tag type="info" size="small" style="margin-top: 2px">账号封禁</el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="120">
          <template #default="{ row }">
            <span class="remark" @click="editRemark(row)">{{ row.remark || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="当前剩余" width="110">
          <template #default="{ row }">
            <b :style="{ color: row.remainingMb > 0 ? '#16a34a' : '#dc2626' }">{{ fmtGb(row.remainingMb) }}</b>
            <div v-if="row.usingFree" class="tip">每日赠送</div>
          </template>
        </el-table-column>
        <el-table-column label="充值流量" width="100">
          <template #default="{ row }">{{ fmtGb(row.paidMb) }}</template>
        </el-table-column>
        <el-table-column label="今日用量" width="100">
          <template #default="{ row }">{{ row.todayUsedMb > 0 ? fmtGb(row.todayUsedMb) : '-' }}</template>
        </el-table-column>
        <el-table-column label="累计用量" width="100">
          <template #default="{ row }">{{ row.totalUsedMb > 0 ? fmtGb(row.totalUsedMb) : '-' }}</template>
        </el-table-column>
        <el-table-column label="最后推流扣费" width="140">
          <template #default="{ row }">{{ row.lastUsedAt ? fmtTime(row.lastUsedAt) : '-' }}</template>
        </el-table-column>
        <el-table-column label="SRT全码" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.srtFullActive" type="success" size="small">有效</el-tag>
            <el-tag v-else-if="row.srtFullActivated" type="danger" size="small">已过期</el-tag>
            <span v-else class="tip">未开通</span>
          </template>
        </el-table-column>
        <el-table-column label="开通 / 到期" width="150">
          <template #default="{ row }">
            <template v-if="row.srtFullActivated">
              <div class="tip">{{ row.srtFullActivationTime ? fmtTime(row.srtFullActivationTime) : '-' }}</div>
              <div>{{ row.srtFullExpireAt ? fmtTime(row.srtFullExpireAt) : '永久' }}</div>
            </template>
            <span v-else class="tip">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openPoints(row)">充值/扣减</el-button>
            <el-button link type="primary" size="small" @click="openFull(row)">{{ row.srtFullActivated ? '续期' : '开通' }}</el-button>
            <el-button link type="primary" size="small" @click="openLogs(row)">流水</el-button>
            <el-dropdown trigger="click" @command="(c) => onMore(c, row)">
              <el-button link type="primary" size="small" style="margin-left: 8px">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="remark">备注</el-dropdown-item>
                  <el-dropdown-item command="ban">{{ row.srtHighDisabled ? '启用 SRT码档' : '停用 SRT码档' }}</el-dropdown-item>
                  <el-dropdown-item command="delete" divided><span style="color: #dc2626">删除账号</span></el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination class="pager" layout="prev, pager, next, total" :total="total" :page-size="size"
                     :current-page="page" @current-change="load" />
      <div class="tip" style="margin-top: 8px">
        当前剩余：有充值流量时是充值余额；充值为 0 时是今天还剩的每日赠送（每天 {{ dailyFreeGb }}GB）。用量只算推流扣费。
      </div>
    </el-card>

    <!-- 充值 / 扣减 -->
    <el-dialog v-model="pointsVisible" :title="`充值 / 扣减流量：${cur?.username || ''}`" width="420px">
      <el-form label-width="90px">
        <el-form-item label="当前充值">{{ fmtGb(cur?.paidMb) }}</el-form-item>
        <el-form-item label="流量（GB）">
          <el-input-number v-model="amount" :min="0.01" :max="1000000" :precision="2" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="reason" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pointsVisible = false">取消</el-button>
        <el-button type="warning" :loading="busy" @click="doPoints(-1)">扣减</el-button>
        <el-button type="success" :loading="busy" @click="doPoints(1)">充值</el-button>
      </template>
    </el-dialog>

    <!-- 开通 / 续期 SRT全码 -->
    <el-dialog v-model="fullVisible" :title="`${cur?.srtFullActivated ? '续期' : '开通'} SRT全码：${cur?.username || ''}`" width="420px">
      <el-form label-width="90px">
        <el-form-item v-if="cur?.srtFullActivated" label="当前到期">{{ cur?.srtFullExpireAt ? fmtTime(cur.srtFullExpireAt) : '永久' }}</el-form-item>
        <el-form-item label="时长（小时）">
          <el-input-number v-model="hours" :min="1" :max="87600" placeholder="默认" />
          <div class="tip">留空按「流量/SRT全码」页的默认时长（缺省 12 小时，不跟会员到期）；填了就按填的小时数。未过期的从到期日往后加。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="fullVisible = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="doFull">确定</el-button>
      </template>
    </el-dialog>

    <!-- 个人流水 -->
    <el-dialog v-model="logsVisible" :title="`流量流水：${cur?.username || ''}`" width="900px">
      <el-radio-group v-model="logKind" size="small" style="margin-bottom: 10px" @change="loadLogs(1)">
        <el-radio-button label="daily">推流扣费（按天）</el-radio-button>
        <el-radio-button label="manual">充值 / 调整</el-radio-button>
        <el-radio-button label="deduct">推流扣费（每分钟）</el-radio-button>
        <el-radio-button label="">全部</el-radio-button>
      </el-radio-group>
      <el-table v-if="logKind === 'daily'" :data="logs" v-loading="logLoading" size="small" border>
        <el-table-column prop="day" label="日期" width="120" />
        <el-table-column label="用量" width="120">
          <template #default="{ row }">{{ fmtGb(row.usedMb) }}</template>
        </el-table-column>
        <el-table-column prop="minutes" label="扣费分钟数" width="110" />
        <el-table-column label="时段" min-width="140">
          <template #default="{ row }">{{ row.firstAt }} ~ {{ row.lastAt }}</template>
        </el-table-column>
      </el-table>
      <el-table v-else :data="logs" v-loading="logLoading" size="small" border>
        <el-table-column prop="createdAt" label="时间" width="160" />
        <el-table-column label="变动" width="100">
          <template #default="{ row }">
            <span :style="{ color: row.amount >= 0 ? '#16a34a' : '#dc2626' }">{{ (row.amount >= 0 ? '+' : '') + fmtGb(row.amount) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="变动后" width="100">
          <template #default="{ row }">{{ fmtGb(row.balanceAfter) }}</template>
        </el-table-column>
        <el-table-column prop="bizType" label="类型" width="80" />
        <el-table-column prop="reason" label="原因" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作人" width="210" show-overflow-tooltip>
          <template #default="{ row }">{{ row.subOperator || row.operatorUsername || '-' }}</template>
        </el-table-column>
      </el-table>
      <el-pagination class="pager" layout="prev, pager, next, total" :total="logTotal" :page-size="logSize"
                     :current-page="logPage" @current-change="loadLogs" />
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getSrtAccounts, getPointsLogs, adjustUserPoints, adminOpenSrtFull,
  setUserRemark, setSrtHighDisabled, deleteIosUser
} from '@/api/admin'

// 流量都按 MB 存
const fmtGb = (mb) => +((Number(mb) || 0) / 1024).toFixed(2) + 'GB'
const fmtTime = (t) => String(t).replace('T', ' ').slice(0, 16)

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const filter = ref('opened')
const keyword = ref('')
const counts = ref({})
const dailyFreeGb = ref(10)

// 有关键词时在「全部用户」里搜（停在「已开通」等页签上，没开全码的人搜不到）；搜到后可再点页签缩小范围
const search = () => {
  if (keyword.value.trim() && filter.value !== 'all') filter.value = 'all'
  load(1)
}

const load = async (p) => {
  page.value = p || 1
  loading.value = true
  try {
    const res = await getSrtAccounts({
      keyword: keyword.value.trim() || undefined,
      filter: filter.value,
      page: page.value - 1,
      size: size.value
    })
    list.value = res?.list || []
    total.value = res?.total || 0
    counts.value = res?.counts || {}
    if (res?.dailyFreeGb !== undefined) dailyFreeGb.value = res.dailyFreeGb
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '加载失败')
  } finally { loading.value = false }
}

const cur = ref(null)
const busy = ref(false)

const pointsVisible = ref(false)
const amount = ref(10)
const reason = ref('')
const openPoints = (row) => { cur.value = row; reason.value = ''; pointsVisible.value = true }
const doPoints = async (sign) => {
  busy.value = true
  try {
    const res = await adjustUserPoints({ user: String(cur.value.userId), amount: sign * amount.value, reason: reason.value })
    ElMessage.success('操作成功' + (res?.balanceText ? '，充值流量余额 ' + res.balanceText : ''))
    pointsVisible.value = false
    load(page.value)
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const fullVisible = ref(false)
const hours = ref(null)
const openFull = (row) => { cur.value = row; hours.value = null; fullVisible.value = true }
const doFull = async () => {
  busy.value = true
  try {
    const body = { user: String(cur.value.userId) }
    if (hours.value) body.hours = hours.value
    await adminOpenSrtFull(body)
    ElMessage.success(cur.value.srtFullActivated ? '续期成功' : 'SRT全码开通成功')
    fullVisible.value = false
    load(page.value)
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const logsVisible = ref(false)
const logKind = ref('daily')
const logs = ref([])
const logTotal = ref(0)
const logPage = ref(1)
const logSize = ref(15)
const logLoading = ref(false)
const openLogs = (row) => { cur.value = row; logKind.value = 'daily'; logsVisible.value = true; loadLogs(1) }
const loadLogs = async (p) => {
  logPage.value = p || 1
  logLoading.value = true
  try {
    const res = await getPointsLogs({
      ownerType: 'USER', ownerId: cur.value.userId, kind: logKind.value || undefined,
      page: logPage.value - 1, size: logSize.value
    })
    logs.value = res?.list || []
    logTotal.value = res?.total || 0
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '加载流水失败')
  } finally { logLoading.value = false }
}

const errMsg = (e, def) => e?.response?.data?.error || def
const onMore = (cmd, row) => {
  if (cmd === 'remark') editRemark(row)
  else if (cmd === 'ban') doBan(row)
  else if (cmd === 'delete') doDelete(row)
}

const editRemark = async (row) => {
  let value
  try {
    ({ value } = await ElMessageBox.prompt(`账号 ${row.username}`, '备注', {
      inputValue: row.remark || '', inputPlaceholder: '可留空（最多 500 字）',
      inputValidator: (v) => (v || '').length <= 500 || '最多 500 字'
    }))
  } catch { return }
  try {
    await setUserRemark(row.userId, { remark: (value || '').trim() })
    row.remark = (value || '').trim()
    ElMessage.success('备注已保存')
  } catch (e) { ElMessage.error(errMsg(e, '保存失败')) }
}

// 只停 SRT码档（1920×1440 / 2K / 4K），不封账号：照常登录、1920 及以下照常用，SRT全码和流量都保留
const doBan = async (row) => {
  const disabled = !row.srtHighDisabled
  let reason = ''
  try {
    if (disabled) {
      ({ value: reason } = await ElMessageBox.prompt(
        `停用后账号 ${row.username} 不能再用 1920×1440 / 2K / 4K（正在用的几秒内自动降到 1920×1080），` +
        '账号照常登录，1920 及以下照常用，SRT全码和流量都保留。', '停用 SRT码档',
        { inputPlaceholder: '停用原因（可选）', confirmButtonText: '停用', type: 'warning' }))
    } else {
      await ElMessageBox.confirm(`恢复账号 ${row.username} 的 SRT码档（1920×1440 及以上）？`, '启用 SRT码档', { type: 'info' })
    }
  } catch { return }
  try {
    const res = await setSrtHighDisabled(row.userId, { disabled, reason: (reason || '').trim() || undefined })
    ElMessage.success(res?.message || (disabled ? '已停用 SRT码档' : '已恢复 SRT码档'))
    load(page.value)
  } catch (e) { ElMessage.error(errMsg(e, '操作失败')) }
}

const doDelete = async (row) => {
  try {
    await ElMessageBox.prompt(
      `删除后账号、剩余流量和 SRT全码都没了，绑定它的 PC 会被解绑，不能恢复。确认请输入账号 ${row.username}`,
      '删除账号', {
        type: 'error', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger',
        inputPlaceholder: row.username,
        inputValidator: (v) => (v || '').trim() === row.username || '输入的账号不对'
      })
  } catch { return }
  try {
    const res = await deleteIosUser(row.userId)
    ElMessage.success(res?.message || '已删除')
    load(list.value.length === 1 && page.value > 1 ? page.value - 1 : page.value)
  } catch (e) { ElMessage.error(errMsg(e, '删除失败')) }
}

onMounted(() => load(1))
</script>

<style scoped>
.srt-accounts { padding: 4px; }
.mb { margin-bottom: 12px; }
.bar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }
.tip { color: #909399; font-size: 12px; }
.pager { margin-top: 12px; justify-content: flex-end; }
.remark { cursor: pointer; color: #606266; }
.remark:hover { color: #409eff; }
</style>
