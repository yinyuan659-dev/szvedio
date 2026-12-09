<template>
  <!-- PC 远程控制（ToDesk）节点的中转设置：只有总后台管理员能取到，取不到（子代理 / 老后端）整块不显示 -->
  <el-card v-if="info" shadow="never" class="todesk-card">
    <template #header>
      <div class="todesk-header">
        <span>ToDesk 节点（PC 远程控制的打洞 / 中转）</span>
        <el-button size="small" @click="load">刷新</el-button>
      </div>
    </template>
    <div class="todesk-row">
      <span class="todesk-label">当前生效的节点</span>
      <template v-if="info.hosts && info.hosts.length">
        <el-tag v-for="h in info.hosts" :key="h" size="small" type="danger" style="margin-right: 6px">{{ h }}</el-tag>
      </template>
      <span v-else class="todesk-warn">还没有。到节点的编辑框里勾「ToDesk」；一台都没有时两台电脑只能靠公共打洞服务器直连，打不通就连不上</span>
    </div>
    <div class="todesk-row">
      <span class="todesk-label">中转密钥</span>
      <span class="todesk-mono">{{ shown ? info.secret : '••••••••••••••••' }}</span>
      <el-button size="small" link type="primary" @click="shown = !shown">{{ shown ? '隐藏' : '显示' }}</el-button>
      <el-button size="small" link type="primary" @click="copy">复制</el-button>
    </div>
    <div class="todesk-tip">
      · 勾了 ToDesk 并启用的节点（SRS 节点、SRT 节点两边合在一起）会下发给 PC 端：两台电脑先用它打洞直连，直连不通才经它中转。走中转时画面流量一进一出都过节点，和推流共用带宽。<br>
      · 节点要先装 coturn 再勾：把 <code>tools/节点部署工具/todesk-node-install.sh</code> 传到节点上，执行
      <code>TURN_SECRET='上面的密钥' bash todesk-node-install.sh</code>。它用 {{ info.port }}（TCP + UDP）和 49160–49999（UDP），云厂商安全组也要放行。<br>
      · PC 端拿到的是每次连接临时算出来的中转账号（{{ info.ttlHours }} 小时有效），不是这个密钥。密钥只在这里和节点上，不要发给别人。
    </div>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getTodeskTurn } from '@/api/admin'

const info = ref(null)
const shown = ref(false)

const load = async () => {
  try {
    const res = await getTodeskTurn()
    info.value = res && res.secret ? res : null
  } catch (e) {
    info.value = null   // 没权限 / 后端还没这个接口：不显示
  }
}

const copy = async () => {
  try {
    await navigator.clipboard.writeText(info.value.secret)
    ElMessage.success('密钥已复制')
  } catch (e) {
    shown.value = true
    ElMessage.warning('浏览器不让自动复制，已显示出来，请手动选中复制')
  }
}

onMounted(load)
</script>

<style scoped>
.todesk-card { margin-top: 20px; }
.todesk-header { display: flex; justify-content: space-between; align-items: center; }
.todesk-row { display: flex; align-items: center; flex-wrap: wrap; margin-bottom: 10px; font-size: 13px; }
.todesk-label { width: 110px; color: #606266; flex: none; }
.todesk-mono { font-family: Consolas, monospace; font-size: 12px; margin-right: 10px; word-break: break-all; }
.todesk-warn { color: #e6a23c; }
.todesk-tip { font-size: 12px; color: #909399; line-height: 1.9; }
</style>
