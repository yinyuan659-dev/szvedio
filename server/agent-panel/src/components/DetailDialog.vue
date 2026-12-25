<template>
  <!-- 点一行看全部内容。items = [[标题, 内容], ...]，内容为空的显示 - -->
  <el-dialog :model-value="!!items" :title="title" width="620px" @update:model-value="$emit('close')">
    <el-descriptions :column="1" border size="small">
      <el-descriptions-item v-for="[label, value] in items || []" :key="label" :label="label" label-class-name="detail-label">
        <span style="white-space: pre-wrap; word-break: break-all">{{ value === null || value === undefined || value === '' ? '-' : value }}</span>
      </el-descriptions-item>
    </el-descriptions>
    <template #footer>
      <el-button @click="$emit('close')">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
defineProps({ title: { type: String, default: '详情' }, items: { type: Array, default: null } })
defineEmits(['close'])
</script>

<style>
.detail-label {
  width: 130px;
}
</style>
