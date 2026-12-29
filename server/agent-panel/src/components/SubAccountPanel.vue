<template>
  <!-- 子帐户管理：总后台（客户管理 → 子帐户）和二级代理后台（子帐户页）共用，两个面板里的这个文件保持一致 -->
  <div>
    <div class="bar">
      <el-button type="primary" @click="openCreate">
        <el-icon><Plus /></el-icon>
        新建子帐户
      </el-button>
      <el-button @click="load" :loading="loading">刷新</el-button>
      <span class="tip">用于登录 iOS 管理端。配额和流量直接扣所属二级代理的，开通的会员也归二级代理</span>
    </div>

    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="username" label="账号" min-width="120" />
      <el-table-column label="登录密码" min-width="120">
        <template #default="{ row }">
          <span v-if="row.passwordPlain">{{ row.passwordPlain }}</span>
          <el-tooltip v-else content="以前开的没有记录：对方下次用密码登录后会显示，也可以直接重置密码" placement="top">
            <span class="tip">未记录</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column label="昵称" min-width="100">
        <template #default="{ row }">{{ row.nickname || '-' }}</template>
      </el-table-column>
      <el-table-column label="身份" width="130">
        <template #default><el-tag size="small">子帐户-二级代理</el-tag></template>
      </el-table-column>
      <el-table-column label="状态" width="70">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '正常' : '禁用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="谁开的" width="110">
        <template #default="{ row }">{{ row.createdByType === 'ADMIN' ? '总后台' : '二级代理' }}</template>
      </el-table-column>
      <el-table-column label="最近登录" width="170">
        <template #default="{ row }">{{ formatDate(row.lastLoginAt) }}</template>
      </el-table-column>
      <el-table-column label="备注" min-width="110" show-overflow-tooltip>
        <template #default="{ row }">{{ row.remark || '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="340" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" link @click="openEdit(row)">编辑 / 权限</el-button>
          <el-button size="small" type="primary" link @click="openHandover(row)">整体过户</el-button>
          <el-button size="small" type="warning" link @click="resetPassword(row)">重置密码</el-button>
          <el-button size="small" :type="row.status === 1 ? 'danger' : 'success'" link @click="toggleStatus(row)">
            {{ row.status === 1 ? '禁用' : '启用' }}
          </el-button>
          <el-button size="small" type="danger" link @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="visible" :title="editing ? '编辑子帐户' : '新建子帐户'" width="680px" append-to-body>
      <el-form :model="form" label-width="110px">
        <el-form-item label="账号">
          <el-input v-model="form.username" :disabled="!!editing" placeholder="4-32 位字母、数字或下划线" autocomplete="off" />
        </el-form-item>
        <el-form-item v-if="!editing" label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="6-20 位" autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="昵称">
          <el-input v-model="form.nickname" maxlength="20" placeholder="日志里会显示，方便认人" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="200" />
        </el-form-item>

        <template v-for="g in GROUPS" :key="g.title">
          <el-divider content-position="left">{{ g.title }}</el-divider>
          <el-form-item v-for="p in g.items" :key="p.key" :label="p.label">
            <el-radio-group v-if="p.options" v-model="form.permissions[p.key]">
              <el-radio-button v-for="o in p.options" :key="o.value" :value="o.value" :disabled="o.value > limitOf(p)">
                {{ o.label }}
              </el-radio-button>
            </el-radio-group>
            <el-switch v-else v-model="form.permissions[p.key]" :active-value="1" :inactive-value="0" :disabled="limitOf(p) < 1" @change="onSwitch(p.key)" />
            <span class="hint">{{ limitOf(p) < 1 ? '二级代理没有这项权限' : (p.hint || '') }}</span>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 员工离职交接：一个子帐户的会员和 PC 账号整体过给另一个 -->
    <el-dialog v-model="handover.visible" title="会员整体过户" width="480px" append-to-body>
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="从">{{ nameOf(handover.from) }}</el-form-item>
        <el-form-item label="数量">
          <span v-if="handover.preview">会员 {{ handover.preview.members }} 个（含已到期），PC 账号 {{ handover.preview.pcAccounts }} 个</span>
          <span v-else class="tip">查询中…</span>
        </el-form-item>
        <el-form-item label="过户给" required>
          <el-select v-model="handover.toId" placeholder="请选择" filterable style="width: 100%">
            <el-option v-for="s in handoverTargets" :key="s.id" :value="s.id" :label="nameOf(s)" />
            <el-option :value="0" label="二级代理本人" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="handover.remark" maxlength="100" show-word-limit placeholder="可不填，记在会员变更日志里" />
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon>会员还在二级代理名下，只是换人管。等级、到期时间、流量、备注和以前的日志都不变。</el-alert>
      <template #footer>
        <el-button @click="handover.visible = false">取消</el-button>
        <el-button type="warning" :loading="handover.saving" :disabled="handover.toId === null || !handoverCount" @click="submitHandover">整体过户</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

const props = defineProps({
  // { list(), create(data), update(id, data), resetPassword(id, data), remove(id), handoverPreview(id), handover(id, data) }
  api: { type: Object, required: true },
  // 换一个二级代理时重新加载
  agentId: { type: [Number, String], default: null }
})

const GROUPS = [
  { title: '操作范围（两个都关 = 只能操作自己开通的会员）', items: [
    { key: 'scopeAllStaff', label: '全部员工', hint: '能操作二级代理名下所有会员，不管是哪个子帐户开通的' },
    { key: 'scopeGlobal', label: '全网', hint: '能操作所有代理的会员；二级代理自己哪几项有全网权限，这里就是哪几项' }
  ] },
  { title: '会员', items: [
    { key: 'canManageMembers', label: '会员管理', hint: '关了看不到会员页' },
    { key: 'canViewMemberList', label: '会员列表', hint: '关了只能搜索，不能浏览全部名下会员' },
    { key: 'canActivateMembers', label: '开通会员', hint: '扣二级代理的激活 / 日试用配额' },
    { key: 'canUpgradeMembers', label: '升级会员', hint: '扣二级代理的升级码配额' },
    { key: 'permLv5Scope', label: '开通' + LEVEL_NAMES[5], options: [{ value: 1, label: '名下' }, { value: 2, label: '名下 + 新账号' }], hint: '新账号 = 还没归任何代理的' },
    { key: 'canChangeMemberLevel', label: '改等级' },
    { key: 'canRemarkMembers', label: '备注会员' },
    { key: 'canBanMembers', label: '封禁会员' },
    { key: 'canResetMembers', label: '重置密码' },
    { key: 'canViewMemberPassword', label: '查看密码' },
    { key: 'permOwnerTransfer', label: '过户', hint: '把名下会员过给别的二级代理或子帐户，过完就不归他了' }
  ] },
  { title: '移机', items: [
    { key: 'canTransfer', label: '执行移机', hint: '扣二级代理的移机配额' },
    { key: 'canTransferCrossPlatform', label: '三端移机' },
    { key: 'canViewTransferLog', label: '移机记录' }
  ] },
  { title: '流量', items: [
    { key: 'canUseSrtPoints', label: '充值流量', hint: '扣二级代理的流量余额' }
  ] },
  { title: 'PC 端', items: [
    { key: 'canUsePc', label: 'PC 升级', hint: '升至尊版、开 PC原画质，扣二级代理的配额' },
    { key: 'canChangePcLevel', label: '改PC等级' },
    { key: 'canChangePcExpire', label: '改PC到期时间' },
    { key: 'permPcRename', label: '修改PC账号' },
    { key: 'permPcPassword', label: '查看PC密码', hint: '开通 / 操作过的 PC 账号' }
  ] },
  { title: '设备 / 留言 / 日志', items: [
    { key: 'permResetOverride', label: '设备重置', hint: '重置设备覆盖 / 重置芯片 / 退出程序' },
    { key: 'permStreamNode', label: '推流节点', hint: '还没激活的账号也能调' },
    { key: 'permMessages', label: '留言管理' },
    { key: 'canViewOperationLogs', label: '操作日志', hint: '只能看自己操作的，看不到二级代理和其他子帐户的' }
  ] }
]

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const defaults = ref({})
const limits = ref({})
const visible = ref(false)
const editing = ref(null)
const form = reactive({ username: '', password: '', nickname: '', remark: '', permissions: {} })

const limitOf = (p) => limits.value[p.key] ?? 0

// 全网包含全部员工：开全网时全部员工一起开，关全部员工时全网一起关
const onSwitch = (key) => {
  const p = form.permissions
  if (key === 'scopeGlobal' && p.scopeGlobal) p.scopeAllStaff = 1
  if (key === 'scopeAllStaff' && !p.scopeAllStaff) p.scopeGlobal = 0
}

const load = async () => {
  loading.value = true
  try {
    const res = await props.api.list()
    rows.value = res.list || []
    defaults.value = res.defaults || {}
    limits.value = res.limits || {}
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

const openCreate = () => {
  editing.value = null
  const perms = {}
  // 默认值不超过二级代理自己有的
  for (const k of Object.keys(defaults.value)) perms[k] = Math.min(defaults.value[k], limits.value[k] ?? 0)
  Object.assign(form, { username: '', password: '', nickname: '', remark: '', permissions: perms })
  visible.value = true
}

const openEdit = (row) => {
  editing.value = row
  Object.assign(form, { username: row.username, password: '', nickname: row.nickname || '', remark: row.remark || '', permissions: { ...row.permissions } })
  visible.value = true
}

const save = async () => {
  if (!editing.value && (!form.username.trim() || !form.password)) {
    ElMessage.warning('请填写账号和密码')
    return
  }
  saving.value = true
  try {
    const data = { nickname: form.nickname, remark: form.remark, permissions: form.permissions }
    if (editing.value) await props.api.update(editing.value.id, data)
    else await props.api.create({ ...data, username: form.username.trim(), password: form.password })
    ElMessage.success('已保存')
    visible.value = false
    load()
  } catch (e) {
    // 请求工具已经弹过错误提示
  } finally {
    saving.value = false
  }
}

const resetPassword = async (row) => {
  let value
  try {
    ({ value } = await ElMessageBox.prompt(`子帐户：${row.nickname || row.username}`, '重置密码', {
      inputType: 'password',
      inputPlaceholder: '新密码，6-20 位',
      inputValidator: (v) => ((v || '').trim().length >= 6 && v.trim().length <= 20) || '密码需 6-20 位',
      confirmButtonText: '重置',
      cancelButtonText: '取消'
    }))
  } catch {
    return
  }
  try {
    await props.api.resetPassword(row.id, { newPassword: value.trim() })
    ElMessage.success('密码已重置，手机上要重新登录')
    load()
  } catch (e) { /* 已提示 */ }
}

const nameOf = (s) => (s ? (s.nickname ? `${s.nickname}（${s.username}）` : s.username) : '')
const handover = reactive({ visible: false, saving: false, from: null, preview: null, toId: null, remark: '' })
const handoverTargets = computed(() => rows.value.filter(s => s.id !== handover.from?.id && s.status === 1))
const handoverCount = computed(() => (handover.preview ? handover.preview.members + handover.preview.pcAccounts : 0))

const openHandover = async (row) => {
  Object.assign(handover, { visible: true, from: row, preview: null, toId: null, remark: '' })
  try {
    const res = await props.api.handoverPreview(row.id)
    if (handover.from === row) handover.preview = res
  } catch (e) { handover.visible = false }
}

const submitHandover = async () => {
  const to = handover.toId === 0 ? '二级代理本人' : nameOf(handoverTargets.value.find(s => s.id === handover.toId))
  try {
    await ElMessageBox.confirm(`把「${nameOf(handover.from)}」的会员 ${handover.preview.members} 个、PC 账号 ${handover.preview.pcAccounts} 个过户给「${to}」？过完会和对方原有的合在一起，不能自动拆回来。`,
      '会员整体过户', { type: 'warning', confirmButtonText: '确认过户', cancelButtonText: '取消' })
  } catch {
    return
  }
  handover.saving = true
  try {
    const res = await props.api.handover(handover.from.id, { toId: handover.toId, remark: handover.remark.trim() })
    ElMessage.success(res.message || '已过户')
    handover.visible = false
  } catch (e) { /* 已提示 */ } finally {
    handover.saving = false
  }
}

const toggleStatus = async (row) => {
  const status = row.status === 1 ? 0 : 1
  if (status === 0) {
    try {
      await ElMessageBox.confirm(`禁用「${row.nickname || row.username}」？手机上会立刻退出登录。`, '禁用子帐户', { type: 'warning' })
    } catch {
      return
    }
  }
  try {
    await props.api.update(row.id, { status })
    ElMessage.success(status === 1 ? '已启用' : '已禁用')
    load()
  } catch (e) { /* 已提示 */ }
}

const remove = async (row) => {
  try {
    await ElMessageBox.confirm(`删除「${row.nickname || row.username}」？删除后不能恢复，以前的操作日志会保留。他的会员要交给别的子帐户管，请先用「整体过户」。`, '删除子帐户', { type: 'warning' })
  } catch {
    return
  }
  try {
    await props.api.remove(row.id)
    ElMessage.success('已删除')
    load()
  } catch (e) { /* 已提示 */ }
}

const formatDate = (s) => (s ? new Date(s).toLocaleString('zh-CN') : '-')

watch(() => props.agentId, load, { immediate: true })
</script>

<style scoped lang="scss">
.bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 15px;
}

.tip,
.hint {
  font-size: 12px;
  color: #909399;
}

.hint {
  margin-left: 12px;
}
</style>
