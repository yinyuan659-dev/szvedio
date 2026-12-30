<template>
  <!-- 首次开通的等级 → 升到的每一级；升级码是 原等级 → 新等级 -->
  <div class="level-path">
    <template v-for="(lv, i) in levels" :key="i">
      <span v-if="i" class="arrow">→</span>
      <slot v-if="i === own" />
      <el-tag v-else :type="TYPES[lv] || 'info'" size="small">{{ levelName(lv) }}</el-tag>
    </template>
  </div>
  <div v-if="note" class="note">{{ note }}</div>
  <div v-if="movedTo" class="note">已移机到 {{ movedTo }}</div>
</template>

<script setup>
import { computed } from 'vue'
import { levelName, levelPathNote } from '@/utils/levels'

const props = defineProps({
  level: { type: Number, default: null },   // 这条记录自己的等级，用插槽显示
  path: { type: Array, default: null },     // 后端 LevelPathService
  movedTo: { type: String, default: null }
})

const TYPES = { 3: 'success', 4: 'warning' }
const levels = computed(() => (props.path?.length ? props.path : [props.level]))
const own = computed(() => Math.max(levels.value.indexOf(props.level), 0))
const note = computed(() => levelPathNote(props.path))
</script>

<style scoped>
.level-path {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
}

.arrow {
  color: #409eff;
  font-weight: bold;
}

.note {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}
</style>
