<template>
  <el-dialog v-model="visible" title="修改 PC 账号 / 昵称" width="480px" :close-on-click-modal="false">
    <el-alert type="warning" :closable="false" show-icon style="margin-bottom: 14px"
      title="用于 PC 账号泄露：改账号或密码后，正在用旧账号的电脑会立即退回登录页，旧账号不能再登录。请先核实是客户本人，改完把新账号 / 密码告诉客户。" />
    <el-form label-width="90px">
      <el-form-item label="当前">
        <span>{{ current.username || '-' }}<span v-if="current.nickname">（{{ current.nickname }}）</span></span>
      </el-form-item>
      <el-form-item label="新账号">
        <el-input v-model="form.newUsername" placeholder="不改留空；11~24 位字母 / 数字 / _ / -" maxlength="24" clearable />
        <div class="tip">前 8 位不能和旧账号相同（登录支持前 8 位匹配，相同的话旧账号还能登），也不能和别的账号冲突</div>
      </el-form-item>
      <el-form-item label="新昵称">
        <el-input v-model="form.newNickname" placeholder="不改留空" maxlength="30" clearable />
      </el-form-item>
      <el-form-item label="新密码">
        <el-input v-model="form.newPassword" placeholder="不改留空（建议一起改）" maxlength="20" show-password clearable />
        <div class="tip">只改登录密码，PC 二级密码不变</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">确定修改</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

// submit(id, { newUsername, newNickname, newPassword }) 返回后端结果；改成功发 done(结果)
const props = defineProps({ submitFn: { type: Function, required: true } })
const emit = defineEmits(['done'])

const visible = ref(false)
const saving = ref(false)
const current = reactive({ id: null, username: '', nickname: '' })
const form = reactive({ newUsername: '', newNickname: '', newPassword: '' })

const open = (row) => {
  current.id = row.id
  current.username = row.username || ''
  current.nickname = row.nickname || ''
  form.newUsername = ''
  form.newNickname = ''
  form.newPassword = ''
  visible.value = true
}

const submit = async () => {
  const payload = {
    newUsername: form.newUsername.trim(),
    newNickname: form.newNickname.trim(),
    newPassword: form.newPassword.trim()
  }
  if (!payload.newUsername && !payload.newNickname && !payload.newPassword) {
    return ElMessage.warning('至少填一项')
  }
  if (payload.newUsername && !/^[A-Za-z0-9_-]{11,24}$/.test(payload.newUsername)) {
    return ElMessage.warning('新账号必须是 11~24 位字母、数字、下划线或横线')
  }
  const lines = []
  if (payload.newUsername) lines.push(`账号 → ${payload.newUsername}`)
  if (payload.newNickname) lines.push(`昵称 → ${payload.newNickname}`)
  if (payload.newPassword) lines.push('登录密码 → 新密码')
  try {
    await ElMessageBox.confirm(lines.join('\n') + (payload.newUsername || payload.newPassword
      ? '\n\n正在用旧账号的电脑会立即退回登录页，确定修改？' : '\n\n确定修改？'), '确认修改', { type: 'warning' })
  } catch {
    return
  }
  saving.value = true
  try {
    const res = await props.submitFn(current.id, payload)
    const tell = []
    if (res.usernameChanged) tell.push(`新账号：${res.username}`)
    if (res.passwordChanged) tell.push(`新密码：${payload.newPassword}`)
    ElMessage.success(tell.length ? `已修改，请告诉客户 ${tell.join('，')}` : '已修改')
    visible.value = false
    emit('done', res)
  } catch (e) {
    console.error(e)
  } finally {
    saving.value = false
  }
}

defineExpose({ open })
</script>

<style scoped>
.tip { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.5; margin-top: 4px; }
</style>
