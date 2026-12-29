<template>
  <!-- 二级代理后台各列表共用的搜索栏：fields 写要哪些条件，点「搜索」/ 回车才查，重置清空后重查 -->
  <el-form :inline="true" class="search-bar" @submit.prevent>
    <el-form-item v-if="has('keyword')">
      <el-input v-model="form.keyword" :placeholder="keywordPlaceholder" clearable @keyup.enter="submit" style="width: 330px">
        <template #prepend v-if="has('keywordField')">
          <el-select v-model="form.keywordField" placeholder="全部" clearable style="width: 105px">
            <el-option v-for="o in KEYWORD_FIELDS.filter(f => !noOwnerRemark || f.value !== 'ownerRemark')" :key="o.value" v-bind="o" />
          </el-select>
        </template>
      </el-input>
    </el-form-item>
    <el-form-item v-for="s in selects" :key="s.key" :label="s.label">
      <el-select v-model="form[s.key]" placeholder="全部" clearable :filterable="s.key === 'sub'" :style="{ width: s.width + 'px' }">
        <el-option v-for="o in s.options" :key="o.value" :value="o.value" :label="o.label" />
      </el-select>
    </el-form-item>
    <el-form-item v-if="has('time')" :label="timeFields.length ? '' : timeLabel">
      <el-select v-if="timeFields.length" v-model="form.timeField" style="width: 110px; margin-right: 6px">
        <el-option v-for="o in timeFields" :key="o.value" :value="o.value" :label="o.label" />
      </el-select>
      <el-date-picker v-model="form.from" type="date" value-format="YYYY-MM-DD" placeholder="开始日期" style="width: 140px" />
      <span style="margin: 0 6px">~</span>
      <el-date-picker v-model="form.to" type="date" value-format="YYYY-MM-DD" placeholder="结束日期" style="width: 140px" />
    </el-form-item>
    <el-form-item>
      <el-button type="primary" @click="submit">搜索</el-button>
      <el-button @click="reset">重置</el-button>
    </el-form-item>
  </el-form>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { getSubAccountOptions } from '@/api/agent'
import { KEYWORD_FIELDS, OPEN_TYPES, PLATFORMS, levelOptions, toParams } from '@/utils/search'

const props = defineProps({
  // keyword keywordField platform level banned openType type success status sub time
  fields: { type: Array, required: true },
  noOwnerRemark: { type: Boolean, default: false }, // PC 账号没有账号所属人备注
  keywordPlaceholder: { type: String, default: '昵称 / 设备号 / 备注' },
  zeroLevel: { type: String, default: '' },        // 等级里要不要「未开通」，写了就用它当名字
  levels: { type: Array, default: null },          // PC 的等级和会员不一样，单独给
  types: { type: Array, default: () => [] },
  typeLabel: { type: String, default: '类型' },
  statuses: { type: Array, default: () => [] },
  timeFields: { type: Array, default: () => [] },  // 能搜好几种时间时的选项，默认选第一个
  timeLabel: { type: String, default: '时间' },
  subLabel: { type: String, default: '开通/操作人' }
})
const emit = defineEmits(['search'])

const has = (name) => props.fields.includes(name)
const empty = () => ({ keyword: '', keywordField: '', platform: '', level: '', banned: '', openType: '', type: '', success: '', status: '',
  sub: '', timeField: props.timeFields[0]?.value || '', from: '', to: '' })
const form = reactive(empty())
const subs = ref([])
const memberLevels = levelOptions(!!props.zeroLevel, props.zeroLevel || undefined)

const selects = computed(() => [
  { key: 'platform', label: '会员类型', width: 130, options: PLATFORMS },
  { key: 'level', label: '等级', width: 110, options: props.levels || memberLevels.value },
  { key: 'type', label: props.typeLabel, width: 125, options: props.types },
  { key: 'success', label: '结果', width: 90, options: [{ value: 1, label: '成功' }, { value: 0, label: '失败' }] },
  { key: 'status', label: '状态', width: 125, options: props.statuses },
  { key: 'openType', label: '开通方式', width: 110, options: OPEN_TYPES },
  { key: 'banned', label: '封禁', width: 90, options: [{ value: 0, label: '正常' }, { value: 1, label: '已封禁' }] },
  { key: 'sub', label: props.subLabel, width: 190,
    options: [{ value: 'none', label: '二级代理本人' }, { value: 'any', label: '全部子帐户' }, ...subs.value] }
].filter(s => has(s.key)))

const submit = () => emit('search', toParams(form))
const reset = () => {
  Object.assign(form, empty())
  submit()
}

onMounted(async () => {
  if (!has('sub')) return
  try {
    subs.value = (await getSubAccountOptions()).map(s => ({ value: String(s.id), label: s.name }))
  } catch { /* 拿不到名单时还能按本人 / 全部子帐户搜 */ }
})
</script>

<style scoped lang="scss">
.search-bar :deep(.el-form-item) {
  margin-bottom: 12px;
}
</style>
