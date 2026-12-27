<template>
  <el-tag v-if="name && name !== '-'" :type="platformTagType(name)" size="small" effect="plain">{{ name }}</el-tag>
  <span v-else>-</span>
</template>

<script setup>
import { platformTagType } from '@/utils/search'

// 会员类型标签：iOS / Android / Android-otg / Android-srt / Android-cs / Android-jfq，各处颜色一致
defineProps({ name: { type: String, default: '' } })
</script>
