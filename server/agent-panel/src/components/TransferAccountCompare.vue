<template>
  <div class="compare" v-loading="loading">
    <table>
      <thead>
        <tr>
          <th class="label"></th>
          <th>{{ labelA }}</th>
          <th>{{ labelB }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.key">
          <td class="label">{{ row.title }}</td>
          <td v-for="side in sides" :key="side.key" :class="{ miss: !side.info?.found }">
            <template v-if="side.info?.found">
              <span v-if="row.key === 'level'">
                <el-tag v-if="side.info.member" type="success" size="small">{{ side.info.activationLevelName || '会员' }}</el-tag>
                <el-tag v-else type="info" size="small">普通用户</el-tag>
                <el-tag v-if="side.info.srtFull" type="warning" size="small" class="ml">原画质</el-tag>
              </span>
              <span v-else-if="row.key === 'expire'" :class="{ expired: isExpired(side.info) }">
                {{ expireText(side.info) }}
              </span>
              <span v-else>{{ row.value(side.info) || '-' }}</span>
            </template>
            <span v-else-if="row.key === 'account'" :class="side.info?.message ? 'err' : 'hint'">{{ side.info?.message || '输入后显示' }}</span>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  a: { type: Object, default: null },
  b: { type: Object, default: null },
  labelA: { type: String, default: '用户A' },
  labelB: { type: String, default: '用户B' },
  loading: { type: Boolean, default: false }
})

const sides = computed(() => [
  { key: 'a', info: props.a },
  { key: 'b', info: props.b }
])

const rows = [
  { key: 'account', title: '账号', value: i => i.nickname && i.nickname !== i.username ? `${i.nickname}（${i.username}）` : i.username },
  { key: 'owner', title: '所属代理', value: i => i.ownerAgent },
  { key: 'platform', title: '类型', value: i => i.platform },
  { key: 'model', title: '机型', value: i => i.deviceModel },
  { key: 'level', title: '会员等级' },
  { key: 'expire', title: '到期时间' },
  { key: 'ownerRemark', title: '账号所属人备注', value: i => i.ownerRemark },
  { key: 'remark', title: '备注', value: i => i.remark }
]

const isExpired = (i) => i.member && i.activationExpireAt && new Date(i.activationExpireAt) < new Date()

const expireText = (i) => {
  if (!i.member) return '-'
  if (!i.activationExpireAt) return '永久'
  const s = new Date(i.activationExpireAt).toLocaleString('zh-CN', { hour12: false })
  return isExpired(i) ? `${s}（已过期）` : s
}
</script>

<style scoped lang="scss">
.compare {
  width: 100%;
  table {
    width: 100%;
    border-collapse: collapse;
    font-size: 13px;
    table-layout: fixed;
  }
  th, td {
    border: 1px solid #ebeef5;
    padding: 6px 8px;
    text-align: left;
    word-break: break-all;
    line-height: 1.5;
  }
  th {
    background: #f5f7fa;
    font-weight: 600;
  }
  .label {
    width: 72px;
    color: #606266;
    background: #fafafa;
  }
  .miss {
    color: #c0c4cc;
  }
  .hint {
    font-size: 12px;
    color: #c0c4cc;
  }
  .err {
    font-size: 12px;
    color: #f56c6c;
  }
  .expired {
    color: #f56c6c;
  }
  .ml {
    margin-left: 4px;
  }
}
</style>
