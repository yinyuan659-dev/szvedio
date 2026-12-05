<template>
  <!-- 登录推流方式（system_config login.publish_mode.ios / .android，登录响应 loginPublishMode 下发） -->
  <el-card shadow="never" style="margin-bottom: 20px;">
    <template #header>
      <div class="card-header">
        <span>登录推流方式</span>
        <el-button :loading="loading" size="small" @click="load">刷新</el-button>
      </div>
    </template>
    <el-alert type="info" :closable="false" show-icon title="说明" style="margin-bottom: 16px;">
      <div>只决定登录页<b>主登录按钮</b>走哪种推流；左上角「老版本登录」永远是 SRS；用户管理「推流方式」下发后的自动重登按下发的方式。</div>
      <div>· 新版 App 才认（金凤凰 / 金凤凰cs / iOS）；健康养生固定 SRT。保存后用户<b>下次点登录</b>生效。</div>
    </el-alert>
    <el-form label-width="140px" v-loading="loading">
      <el-form-item label="iOS">
        <el-radio-group v-model="form.ios">
          <el-radio-button value="srs">SRS（省流模式）</el-radio-button>
          <el-radio-button value="srt">SRT</el-radio-button>
        </el-radio-group>
        <span class="tip">默认 SRS</span>
      </el-form-item>
      <el-form-item label="Android">
        <el-radio-group v-model="form.android">
          <el-radio-button value="srs">SRS（省流模式）</el-radio-button>
          <el-radio-button value="srt">SRT</el-radio-button>
        </el-radio-group>
        <span class="tip">默认 SRT</span>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getLoginPublishMode, setLoginPublishMode } from '@/api/admin'

const form = reactive({ ios: 'srs', android: 'srt' })
const loading = ref(false)
const saving = ref(false)

const apply = (d) => {
  form.ios = d?.ios === 'srt' ? 'srt' : 'srs'
  form.android = d?.android === 'srs' ? 'srs' : 'srt'
}

const load = async () => {
  loading.value = true
  try {
    apply(await getLoginPublishMode())
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const save = async () => {
  saving.value = true
  try {
    apply(await setLoginPublishMode({ ios: form.ios, android: form.android }))
    ElMessage.success('已保存，用户下次点登录生效')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.card-header { display: flex; justify-content: space-between; align-items: center; }
.tip { margin-left: 12px; font-size: 12px; color: #909399; }
</style>
