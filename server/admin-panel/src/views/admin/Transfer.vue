<template>
  <div class="page-container">
    <h2 class="page-title">移机管理</h2>
    
    <el-row :gutter="20">
      <el-col :span="12">
        <el-card>
          <template #header>
            <span>直接移机</span>
            <el-tag type="success" style="margin-left: 10px">管理员无需移机码</el-tag>
          </template>
          
          <el-form :model="transferForm" :rules="rules" ref="formRef" label-width="100px">
            <el-form-item label="用户A账号" prop="usernameA">
              <el-input v-model="transferForm.usernameA" placeholder="账号A" />
            </el-form-item>
            <el-form-item label="用户B账号" prop="usernameB">
              <el-input v-model="transferForm.usernameB" placeholder="账号B" />
            </el-form-item>
            <el-form-item label="账号信息">
              <TransferAccountCompare :a="preview.a" :b="preview.b" :loading="previewLoading" />
              <el-alert v-if="preview.blockReason" type="error" :closable="false" show-icon :title="preview.blockReason" style="margin-top: 8px" />
            </el-form-item>
            <el-form-item label="流量">
              <el-checkbox v-model="transferForm.carryTraffic">流量一起移走</el-checkbox>
              <div class="tip">不勾：流量余额留在账号A。原画质始终跟会员一起转到账号B。</div>
            </el-form-item>
            <el-form-item label="账号所属人">
              <el-input v-model="transferForm.ownerRemark" maxlength="200" placeholder="留空 = 不变，跟着会员一起移过去" />
              <div class="tip">要变更所属人就改这里，移机后写到账号B 的账号所属人备注。</div>
            </el-form-item>
            <el-form-item label="账号A备注">
              <el-input v-model="transferForm.remarkA" maxlength="500" placeholder="留空不改" />
            </el-form-item>
            <el-form-item label="账号B备注">
              <el-input v-model="transferForm.remarkB" maxlength="500" placeholder="留空不改" />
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
            <p style="margin: 5px 0">移机操作会交换两个账号的设备ID：</p>
            <p style="margin: 2px 0">• 账号A的设备 → 账号B</p>
            <p style="margin: 2px 0">• 账号B的设备 → 账号A</p>
          </el-alert>
        </el-card>
      </el-col>
      
      <el-col :span="12">
        <el-card>
          <template #header>
            <span>移机日志</span>
          </template>
          
          <el-table :data="logs" v-loading="logsLoading" stripe size="small">
            <el-table-column prop="userAUsername" label="用户A" width="110" />
            <el-table-column prop="userBUsername" label="用户B" width="110" />
            <el-table-column prop="operatorType" label="操作类型" width="90">
              <template #default="{ row }">
                <el-tag :type="row.operatorType === 'ADMIN' ? 'success' : 'primary'" size="small">
                  {{ row.operatorType === 'ADMIN' ? '管理员' : (row.subOperator ? '子帐户' : '客户') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.operatorName || '-' }}</template>
            </el-table-column>
            <el-table-column prop="transferCode" label="移机码" width="180">
              <template #default="{ row }">
                <span class="code">{{ row.transferCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="时间" width="170">
              <template #default="{ row }">
                {{ formatDate(row.createdAt) }}
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="110" show-overflow-tooltip>
              <template #default="{ row }">{{ row.remark || '-' }}</template>
            </el-table-column>
          </el-table>
          
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            :total="total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadLogs"
            @current-change="loadLogs"
          />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, reactive, watch, onMounted } from 'vue'
import { doTransfer, getTransferLogs, previewTransfer } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'
import TransferAccountCompare from '@/components/TransferAccountCompare.vue'

const formRef = ref()
const loading = ref(false)
const logsLoading = ref(false)
const logs = ref([])
const currentPage = ref(1)
const pageSize = ref(10)
const total = ref(0)

const transferForm = reactive({
  usernameA: '',
  usernameB: '',
  ownerRemark: '',     // 变更账号所属人；三个备注都预填现在的，留空不改
  remarkA: '',
  remarkB: '',
  carryTraffic: true   // 流量跟随，默认跟着会员一起移走
})

const rules = {
  usernameA: [{ required: true, message: '请输入用户A账号', trigger: 'blur' }],
  usernameB: [{ required: true, message: '请输入用户B账号', trigger: 'blur' }]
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
  return `（${[info.platform, info.deviceModel].filter(Boolean).join(' · ') || '-'}，${level}，到期 ${expire}${info.ownerRemark ? '，账号所属人 ' + info.ownerRemark : ''}${info.remark ? '，备注 ' + info.remark : ''}）`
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
      `确定要执行移机吗？\n\n账号A: ${transferForm.usernameA}${describe(preview.a)}\n账号B: ${transferForm.usernameB}${describe(preview.b)}\n流量: ${transferForm.carryTraffic ? '一起移走' : '留在账号A'}\n账号所属人: ${ownerText()}\n\n两个账号的设备将会互换`,
      '确认移机',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' }
    )
  } catch { return }
  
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
    transferForm.carryTraffic = true
    preview.a = null
    preview.b = null
    preview.blockReason = null
    
    // 刷新日志
    loadLogs()
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const loadLogs = async () => {
  logsLoading.value = true
  try {
    const res = await getTransferLogs({
      page: currentPage.value - 1,
      size: pageSize.value
    })
    logs.value = res.content || []
    total.value = res.totalElements || 0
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
  loadLogs()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
}

.page-title {
  margin-bottom: 20px;
}

.code {
  font-family: monospace;
  font-size: 12px;
}

.tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}

.pagination {
  margin-top: 15px;
  justify-content: flex-end;
}
</style>

