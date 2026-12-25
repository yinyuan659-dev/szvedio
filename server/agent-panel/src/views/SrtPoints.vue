<template>
  <div class="srt-points">
    <el-card shadow="never" class="mb">
      <template #header><span>我的流量</span></template>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="流量余额">{{ fmtGb(myPoints) }}</el-descriptions-item>
      </el-descriptions>
      <div class="tip">给用户充值流量从自己余额扣、不透支，{{ userStore.canRechargeAllMembers ? '全网会员都能充（充值不改变会员归属）' : '只能充自己名下会员' }}。</div>
      <div class="tip">用户充值流量为 0 时每天有赠送流量可用（隔天恢复、不累计）；充值后只算充值的，不和赠送叠加。</div>
    </el-card>

    <el-card shadow="never" class="mb">
      <template #header><span>给会员充值流量</span></template>
      <el-form inline>
        <el-form-item label="用户">
          <el-input v-model="userKey" placeholder="用户ID / 账号 / 昵称" clearable style="width: 200px" />
        </el-form-item>
        <el-form-item label="流量（GB）">
          <el-input-number v-model="amount" :min="0.01" :max="1000000" :precision="2" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="reason" placeholder="可选" style="width: 160px" />
        </el-form-item>
        <el-form-item>
          <el-button type="success" :loading="busy" @click="doGrant">充值流量</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <template #header><span>我的流量流水</span></template>
      <el-table :data="logs" v-loading="logLoading" size="small" border>
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column prop="amount" label="变动" width="100">
          <template #default="{ row }">
            <span :style="{ color: row.amount >= 0 ? '#16a34a' : '#dc2626' }">{{ (row.amount >= 0 ? '+' : '') + fmtGb(row.amount) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="balanceAfter" label="变动后" width="100">
          <template #default="{ row }">{{ fmtGb(row.balanceAfter) }}</template>
        </el-table-column>
        <el-table-column prop="bizType" label="类型" width="90" />
        <el-table-column prop="reason" label="原因" min-width="180" show-overflow-tooltip />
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
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getMyInfo, grantPointsToUser, getMyPointsLogs } from '@/api/agent'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

// 后端余额/流水按 MB 存
const fmtGb = (mb) => +((mb || 0) / 1024).toFixed(2) + 'GB'

const myPoints = ref(0)
const userKey = ref('')
const amount = ref(10)
const reason = ref('')
const busy = ref(false)

const logs = ref([])
const logTotal = ref(0)
const logPage = ref(1)
const logSize = ref(20)
const logLoading = ref(false)

const loadProfile = async () => {
  try {
    const info = await getMyInfo()
    const a = info?.agent || info?.data || info || {}
    myPoints.value = a.points ?? 0
  } catch (e) { /* ignore */ }
}

// 后端回 {userId, username, nickname}：提示里带上实际操作到的人，防止按昵称误操作
const who = (res) => res?.username ? `（ID ${res.userId} 账号 ${res.username}${res.nickname ? ' 昵称 ' + res.nickname : ''}）` : ''

const doGrant = async () => {
  const user = userKey.value.trim()
  if (!user) return ElMessage.warning('请输入用户ID / 账号 / 昵称')
  busy.value = true
  try {
    const res = await grantPointsToUser({ user, amount: amount.value, reason: reason.value })
    ElMessage.success('充值成功' + who(res))
    loadProfile(); loadLogs(1)
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '操作失败')
  } finally { busy.value = false }
}

const loadLogs = async (page) => {
  logPage.value = page || 1
  logLoading.value = true
  try {
    const res = await getMyPointsLogs({ page: logPage.value - 1, size: logSize.value })
    logs.value = res?.list || []
    logTotal.value = res?.total || 0
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '加载流水失败')
  } finally { logLoading.value = false }
}

onMounted(() => {
  loadProfile()
  loadLogs(1)
})
</script>

<style scoped>
.srt-points { padding: 4px; }
.mb { margin-bottom: 12px; }
.tip { color: #909399; font-size: 12px; margin-top: 8px; }
.pager { margin-top: 12px; text-align: right; justify-content: flex-end; }
</style>
