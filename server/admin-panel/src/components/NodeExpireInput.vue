<template>
  <div class="node-expire">
    <div class="row">
      <el-input-number
        :model-value="modelValue"
        :min="0"
        :max="9600"
        :step="1"
        :precision="0"
        size="small"
        controls-position="right"
        style="width: 120px"
        @update:model-value="v => emit('update:modelValue', v ?? 0)"
      />
      <span class="unit">小时</span>
      <el-button size="small" link @click="emit('update:modelValue', 0)">不到期</el-button>
      <el-button size="small" link @click="emit('update:modelValue', 24)">24 小时</el-button>
      <el-button size="small" link type="primary" :loading="loadingMember" @click="useMember">按会员到期</el-button>
    </div>
    <div class="tip">{{ previewExpire(modelValue) }}<span v-if="memberText">　{{ memberText }}</span></div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { previewExpire } from '@/utils/nodeExpire'

const props = defineProps({
  modelValue: { type: Number, default: 0 },
  // 「按会员到期」：直接给小时数（已知账号），或给一个返回 { hours, memberExpireAt } 的函数（现查）
  memberHours: { type: Number, default: null },
  fetchMember: { type: Function, default: null }
})
const emit = defineEmits(['update:modelValue'])

const loadingMember = ref(false)
const memberText = ref('')

const useMember = async () => {
  let hours = props.memberHours
  let exp = null
  if (props.fetchMember) {
    loadingMember.value = true
    try {
      const r = await props.fetchMember()
      if (!r) return
      hours = r.hours
      exp = r.memberExpireAt
    } catch (e) {
      return
    } finally {
      loadingMember.value = false
    }
  }
  if (!hours || hours <= 0) {
    ElMessage.warning('该账号没有有效的等级到期时间（未激活或已过期）')
    return
  }
  memberText.value = exp ? `会员 ${String(exp).replace('T', ' ').slice(0, 16)} 到期` : ''
  emit('update:modelValue', hours)
}
</script>

<style scoped>
.row { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.unit { font-size: 12px; color: #606266; margin-right: 4px; }
.tip { font-size: 12px; color: #909399; margin-top: 2px; }
</style>
