<template>
  <div class="pc-settings">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>PC设置</span>
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon class="tip-alert">
        <div>· <b>电脑数上限</b>：一个 PC 账号最多能在几台电脑（PC 设备号）上登录；满了以后新电脑登录会被拒绝，可在「用户管理 → PC 账号 → 更多 → PC设备」里移除不用的电脑。</div>
        <div>· <b>{{ form.secondaryName || '二级密码' }}</b>：默认关闭，用户在 PC「切换账户 → {{ form.secondaryName || '二级密码' }}」里自己开启并设置；开启后改 PC 密码、解绑、备注、新电脑第一次登录都要输，登录过的电脑以后不再问。</div>
        <div>· <b>默认值</b>：总后台在 PC设备 面板里「重置」时改成这个值。</div>
      </el-alert>

      <el-form label-width="160px" class="config-form" v-loading="loading">
        <el-form-item label="每个账号最多电脑数">
          <el-input-number v-model="form.maxDevices" :min="1" :max="100" />
        </el-form-item>
        <el-form-item label="二级密码名称">
          <el-input v-model="form.secondaryName" maxlength="10" placeholder="二级密码" style="width: 220px" />
          <span class="form-tip">PC 上弹框、提示里显示的名字</span>
        </el-form-item>
        <el-form-item label="二级密码默认值">
          <el-input v-model="form.secondaryDefault" maxlength="20" placeholder="888888" style="width: 220px" />
          <span class="form-tip">4~20 位字母或数字</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="save">保存</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getPcSettings, savePcSettings } from '@/api/admin'

const loading = ref(false)
const saving = ref(false)
const form = reactive({ maxDevices: 10, secondaryName: '二级密码', secondaryDefault: '888888' })

const load = async () => {
  loading.value = true
  try {
    const res = await getPcSettings()
    form.maxDevices = res.maxDevices ?? 10
    form.secondaryName = res.secondaryName ?? '二级密码'
    form.secondaryDefault = res.secondaryDefault ?? '888888'
  } catch (e) {
    ElMessage.error('加载失败: ' + (e.message || '未知错误'))
  } finally {
    loading.value = false
  }
}

const save = async () => {
  if (!/^[A-Za-z0-9]{4,20}$/.test(form.secondaryDefault.trim())) {
    ElMessage.warning('默认值只能是 4~20 位字母或数字')
    return
  }
  saving.value = true
  try {
    const res = await savePcSettings({
      maxDevices: form.maxDevices,
      secondaryName: form.secondaryName.trim(),
      secondaryDefault: form.secondaryDefault.trim()
    })
    ElMessage.success(res.message || '保存成功')
    await load()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || '未知错误'))
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.card-header { display: flex; justify-content: space-between; align-items: center; }
.tip-alert { margin-bottom: 16px; }
.tip-alert div { line-height: 1.8; }
.form-tip { margin-left: 10px; color: #909399; font-size: 12px; }
</style>
