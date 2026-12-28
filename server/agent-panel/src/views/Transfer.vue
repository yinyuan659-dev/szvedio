<template>
  <div class="page-container">
    <h2>执行移机</h2>
    
    <el-row :gutter="20">
      <el-col :span="12">
        <el-card>
          <template #header>
            <span>移机操作</span>
          </template>
          
          <el-form :model="transferForm" :rules="rules" ref="formRef" label-width="100px">
            <el-form-item label="用户A昵称" prop="usernameA">
              <el-input v-model="transferForm.usernameA" placeholder="输入用户A的昵称" />
            </el-form-item>
            <el-form-item label="用户B昵称" prop="usernameB">
              <el-input v-model="transferForm.usernameB" placeholder="输入用户B的昵称" />
            </el-form-item>
            <el-form-item label="账号信息">
              <TransferAccountCompare :a="preview.a" :b="preview.b" :loading="previewLoading" />
              <el-alert v-if="preview.blockReason" type="error" :closable="false" show-icon :title="preview.blockReason" style="margin-top: 8px" />
            </el-form-item>
            <el-form-item label="流量">
              <el-checkbox v-model="transferForm.carryTraffic">流量一起移走</el-checkbox>
              <div class="tip">不勾：流量余额留在用户A。原画质始终跟会员一起转到用户B。</div>
            </el-form-item>
            <el-form-item label="账号所属人">
              <el-input v-model="transferForm.ownerRemark" maxlength="200" placeholder="留空 = 不变，跟着会员一起移过去" />
              <div class="tip">要变更所属人就改这里，移机后写到用户B 的账号所属人备注。</div>
            </el-form-item>
            <el-form-item label="用户A备注">
              <el-input v-model="transferForm.remarkA" maxlength="500" placeholder="留空不改" />
            </el-form-item>
            <el-form-item label="用户B备注">
              <el-input v-model="transferForm.remarkB" maxlength="500" placeholder="留空不改" />
            </el-form-item>
            <el-form-item label="移机备注">
              <el-input v-model="transferForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="可选，移机备注（会显示在移机记录、移机追踪、操作日志）" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleTransfer" :loading="loading" :disabled="!!preview.blockReason">
                <el-icon><Sort /></el-icon>
                执行移机
              </el-button>
            </el-form-item>
          </el-form>
          
          <el-alert type="info" :closable="false" style="margin-top: 20px">
            <template #title>
              <strong>移机说明</strong>
            </template>
            <p>移机操作会将会员等级从账号A转移到账号B：</p>
            <p>• 账号A（会员）→ 普通用户</p>
            <p>• 账号B（普通用户）→ 获得账号A的会员等级</p>
            <p>• 账号所属人备注跟着会员一起移到账号B，要换人可以在上面改；普通备注留在各自账号上</p>
            <p style="color: #67c23a; margin-top: 8px;">✅ 系统将自动判断移机配额并扣减，无需手动输入移机码</p>
            <p style="color: #e6a23c; margin-top: 4px;">⚠️ 账号A必须是没过期的会员，账号B必须是普通用户（还有没过期的会员会被拦下）</p>
          </el-alert>
        </el-card>
      </el-col>
      
      <el-col :span="12">
        <el-card>
          <template #header>
            <span>最近移机记录</span>
          </template>
          
          <el-table :data="recentLogs" v-loading="logsLoading" stripe size="small">
            <el-table-column prop="nicknameA" label="用户A(从)" width="100" />
            <el-table-column label="类型A" width="105">
              <template #default="{ row }"><PlatformTag :name="row.platformA" /></template>
            </el-table-column>
            <el-table-column prop="nicknameB" label="用户B(到)" width="100" />
            <el-table-column label="类型B" width="105">
              <template #default="{ row }"><PlatformTag :name="row.platformB" /></template>
            </el-table-column>
            <!-- §58 移机追踪：账号A 移机时的归属代理（全网移机后跨代理可追溯；老记录显示 -） -->
            <el-table-column prop="fromAgentName" label="原归属代理" width="100">
              <template #default="{ row }">
                {{ row.fromAgentName || '-' }}
              </template>
            </el-table-column>
            <el-table-column label="账号所属人备注" width="120" show-overflow-tooltip>
              <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="时间">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="100" show-overflow-tooltip>
              <template #default="{ row }">{{ row.remark || '-' }}</template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, watch, onMounted } from 'vue'
import { doTransfer, getMyTransferLogs, previewTransfer } from '@/api/agent'
import { ElMessage, ElMessageBox } from 'element-plus'
import TransferAccountCompare from '@/components/TransferAccountCompare.vue'
import PlatformTag from '@/components/PlatformTag.vue'

const formRef = ref()
const loading = ref(false)
const logsLoading = ref(false)
const recentLogs = ref([])

const transferForm = reactive({
  usernameA: '',
  usernameB: '',
  remark: '',
  ownerRemark: '',     // 变更账号所属人；三个备注都预填现在的，留空不改
  remarkA: '',
  remarkB: '',
  carryTraffic: true   // 流量跟随，默认跟着会员一起移走
})

const rules = {
  usernameA: [{ required: true, message: '请输入用户A昵称', trigger: 'blur' }],
  usernameB: [{ required: true, message: '请输入用户B昵称', trigger: 'blur' }]
}

// 输入停 0.6 秒后查两个账号的机型 / 会员等级 / 到期时间 / 备注
const preview = reactive({ a: null, b: null, blockReason: null })   // blockReason：后端判断不能移的原因
const previewLoading = ref(false)
let previewTimer = null
let previewSeq = 0
const loadPreview = async () => {
  const a = transferForm.usernameA.trim()
  const b = transferForm.usernameB.trim()
  preview.blockReason = null
  if (!a && !b) { preview.a = null; preview.b = null; return }
  const seq = ++previewSeq
  previewLoading.value = true
  try {
    const res = await previewTransfer(a, b)
    if (seq !== previewSeq) return
    preview.a = a ? res.a : null
    preview.b = b ? res.b : null
    preview.blockReason = a && b ? (res.blockReason || null) : null
    // 预填现在的备注，方便在原有基础上改；已经填了的不覆盖
    if (!transferForm.ownerRemark) transferForm.ownerRemark = preview.a?.ownerRemark || ''
    if (!transferForm.remarkA) transferForm.remarkA = preview.a?.remark || ''
    if (!transferForm.remarkB) transferForm.remarkB = preview.b?.remark || ''
  } catch (e) {
    console.error(e)
  } finally {
    if (seq === previewSeq) previewLoading.value = false
  }
}
// 换了账号，上一个账号的备注马上清掉，不能带到新账号上
watch(() => transferForm.usernameA, () => { transferForm.ownerRemark = ''; transferForm.remarkA = '' })
watch(() => transferForm.usernameB, () => { transferForm.remarkB = '' })
watch(() => [transferForm.usernameA, transferForm.usernameB], () => {
  previewSeq++   // 还没回来的旧查询作废，不能把上一个账号的备注填进来
  previewLoading.value = false
  clearTimeout(previewTimer)
  previewTimer = setTimeout(loadPreview, 600)
})

const describe = (info) => {
  if (!info || !info.found) return ''
  const level = info.member ? (info.activationLevelName || '会员') : '普通用户'
  const expire = info.member ? (info.activationExpireAt ? new Date(info.activationExpireAt).toLocaleString('zh-CN', { hour12: false }) : '永久') : '-'
  return `（类型 ${info.platform || '-'}${info.deviceModel ? '，机型 ' + info.deviceModel : ''}，${level}，到期 ${expire}${info.ownerRemark ? '，账号所属人 ' + info.ownerRemark : ''}${info.remark ? '，备注 ' + info.remark : ''}）`
}

const ownerText = () => {
  const from = preview.a?.ownerRemark || '没填'
  const to = transferForm.ownerRemark.trim()
  return to && to !== from ? `${from} → ${to}` : from
}

const handleTransfer = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  
  try {
    await ElMessageBox.confirm(
      `确定要执行移机吗？\n\n用户A: ${transferForm.usernameA}${describe(preview.a)}（会员 → 普通用户）\n用户B: ${transferForm.usernameB}${describe(preview.b)}（普通用户 → 获得会员）\n流量: ${transferForm.carryTraffic ? '一起移走' : '留在用户A'}\n账号所属人: ${ownerText()}\n\n系统将自动扣减1个移机配额`,
      '确认移机',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  
  loading.value = true
  try {
    const res = await doTransfer(transferForm)
    ElMessage.success(res.message || '移机成功')
    
    // 清空表单（流量跟随保持默认勾选）
    transferForm.usernameA = ''
    transferForm.usernameB = ''
    transferForm.ownerRemark = ''
    transferForm.remarkA = ''
    transferForm.remarkB = ''
    transferForm.remark = ''
    transferForm.carryTraffic = true
    preview.a = null
    preview.b = null
    preview.blockReason = null
    
    // 刷新记录
    loadRecentLogs()
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const loadRecentLogs = async () => {
  logsLoading.value = true
  try {
    const res = await getMyTransferLogs({ page: 0, size: 10 })
    recentLogs.value = res.content || []
  } catch (e) {
    console.error(e)
  } finally {
    logsLoading.value = false
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadRecentLogs()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
  
  h2 {
    margin-bottom: 20px;
  }

  .tip {
    font-size: 12px;
    color: #909399;
    line-height: 1.5;
  }
}
</style>
