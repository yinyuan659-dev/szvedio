<template>
  <div class="login-container">
    <div class="login-card">
      <h2 class="title">客户后台登录</h2>
      <el-form ref="formRef" :model="form" :rules="rules" @submit.prevent="handleLogin">
        <el-form-item prop="username">
          <el-input 
            v-model="form.username" 
            placeholder="请输入用户名"
            prefix-icon="User"
            size="large"
          />
        </el-form-item>
        <el-form-item prop="password">
          <el-input 
            v-model="form.password" 
            type="password" 
            placeholder="请输入密码"
            prefix-icon="Lock"
            size="large"
            show-password
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-form-item>
          <el-button 
            type="primary" 
            size="large" 
            :loading="loading" 
            @click="handleLogin"
            style="width: 100%"
          >
            登录
          </el-button>
        </el-form-item>
      </el-form>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore, pickExtraPerms } from '@/stores/user'
import { login } from '@/api/agent'
import { ElMessage } from 'element-plus'

const router = useRouter()
const userStore = useUserStore()
const formRef = ref()
const loading = ref(false)

const form = reactive({
  username: '',
  password: ''
})

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const handleLogin = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  
  loading.value = true
  try {
    const res = await login(form)
    userStore.setToken(res.token)
    userStore.setUserInfo({
      id: res.id,
      username: res.username,
      nickname: res.nickname,
      canManageAgents: res.canManageAgents || false,
      canTransfer: res.canTransfer !== false,   // §56.10 移机权限（默认开启）
      canManageMembers: res.canManageMembers !== false,        // §56.29 会员管理（默认开启）
      canViewOperationLogs: res.canViewOperationLogs !== false, // §56.29 操作日志（默认开启）
      canViewMemberPassword: res.canViewMemberPassword !== false, // §56.32 查看会员密码（默认开启）
      canSearchMembers: res.canSearchMembers !== false,          // §56.32 搜索会员（默认开启）
      canResetMembers: res.canResetMembers !== false,            // §56.32 重置会员（默认开启）
      // §58 会员管理细分权限（默认开启）
      canViewMemberList: res.canViewMemberList !== false,
      canUpgradeMembers: res.canUpgradeMembers !== false,
      canChangeMemberLevel: res.canChangeMemberLevel !== false,
      canRemarkMembers: res.canRemarkMembers !== false,
      canBanMembers: res.canBanMembers !== false,
      // §59 移机记录查看权限（登录必须写入，否则 undefined!==false 导致按钮永远显示、关权限点下去 403）
      canViewTransferLog: res.canViewTransferLog !== false,
      // §59d PC端等级修改 / 延长等级时间（默认关闭）
      canChangePcLevel: res.canChangePcLevel === true,
      canChangePcExpire: res.canChangePcExpire === true,
      ...pickExtraPerms(res)
    })
    ElMessage.success('登录成功')
    router.push('/dashboard')
  } catch (error) {
    console.error('登录失败:', error)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped lang="scss">
.login-container {
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}

.login-card {
  width: 400px;
  padding: 40px;
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.15);
  
  .title {
    text-align: center;
    margin-bottom: 30px;
    color: #333;
    font-size: 24px;
  }
}
</style>

