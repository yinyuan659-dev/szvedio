<template>
  <div class="otg-settings">
    <el-card shadow="never">
      <template #header><span>OTG 各等级分辨率上限 / 最高帧率</span></template>
      <el-alert type="info" :closable="false" show-icon class="mb"
        title="OTG 按 OTG 等级码 OTG-1~OTG-4 开通：开通 N 级，PC-OTG 里不超过第 N 级上限的分辨率可选（更高的灰显不可点），推送帧率不超过第 N 级最高帧率；试用账号不限。分辨率按长边/短边比较，横竖都适用。改完 PC-OTG 重新登录后生效。" />
      <el-table :data="rows" v-loading="loading" border style="max-width: 820px">
        <el-table-column label="等级" width="140">
          <template #default="{ row }">{{ row.level }}（{{ levelName(row.level) }}）</template>
        </el-table-column>
        <el-table-column label="宽">
          <template #default="{ row }">
            <el-input-number v-model="row.width" :min="160" :max="7680" :step="16" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="高">
          <template #default="{ row }">
            <el-input-number v-model="row.height" :min="120" :max="4320" :step="16" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="最高帧率">
          <template #default="{ row }">
            <el-input-number v-model="row.fps" :min="1" :max="480" :step="10" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="默认" width="150">
          <template #default="{ row }">{{ defaultText(row.level) }}</template>
        </el-table-column>
      </el-table>
      <div class="actions">
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
        <el-button @click="resetDefaults">恢复默认</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'

const rows = ref([])
const defaults = ref([])
const loading = ref(false)
const saving = ref(false)

const levelName = (l) => ({ 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧' })[l] || ''
const defaultText = (l) => {
  const d = defaults.value.find(x => x.level === l)
  return d ? `${d.width}x${d.height} @${d.fps}fps` : '-'
}

const load = async () => {
  loading.value = true
  try {
    const res = await request.get('/admin/otg/level-resolutions')
    rows.value = (res?.list || []).map(r => ({ ...r }))
    defaults.value = res?.defaults || []
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '加载失败')
  } finally { loading.value = false }
}

const save = async () => {
  saving.value = true
  try {
    const res = await request.post('/admin/otg/level-resolutions', { list: rows.value })
    rows.value = (res?.list || rows.value).map(r => ({ ...r }))
    ElMessage.success(res?.message || '已保存')
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally { saving.value = false }
}

const resetDefaults = () => {
  rows.value = defaults.value.map(d => ({ ...d }))
}

onMounted(load)
</script>

<style scoped>
.otg-settings { padding: 4px; }
.mb { margin-bottom: 12px; }
.actions { margin-top: 14px; }
</style>
