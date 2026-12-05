<template>
  <div class="zjc-page">
    <!-- 下发版本配置 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span>流量整形子进程（{{ exeName.replace('.exe','') }}）下发</span>
          <div class="header-actions">
            <!-- ⭐ §56.22：主版 / PC-OTG 专版双份，版本/地址/安装状态完全独立 -->
            <el-radio-group v-model="variant" size="small">
              <el-radio-button label="">主版（zjc_worker）</el-radio-button>
              <el-radio-button label="otg">OTG变体（zjc_worker_otg）</el-radio-button>
            </el-radio-group>
            <el-button size="small" :loading="listLoading" @click="refreshAll">刷新</el-button>
          </div>
        </div>
      </template>

      <el-alert type="info" :closable="false" show-icon class="tip-alert">
        <div>zjc_worker 已从 PC 主程序分离，不再随主程序打包。PC 端登录后查询此处的<b>下发版本</b>，与本机已装版本比对，缺失或过旧则自动从「下载地址」下载安装。</div>
        <div>· 发布新包流程：构建独立 zjc_worker 工程 → 把 <el-tag size="small">{{ exeName }}</el-tag> <el-tag size="small">WinDivert.dll</el-tag> <el-tag size="small">WinDivert64.sys</el-tag> 传到「下载地址」对应目录 → 把「下发版本」改成与 exe 内 <code>ZJC_WORKER_VERSION</code> 一致的版本号。</div>
        <div>· 下发版本留空 = 不下发（PC 端跳过安装检查）。下载地址默认走热更站 <code>{{ defaultBaseUrl }}</code>（域名，不暴露 IP）。</div>
        <div v-if="variant === 'otg'">· <b>OTG 变体</b>：供 PC-OTG 专版「看家Otg版本」使用——服务名/安装目录/exe 均为 <code>zjc_worker_otg</code>，与主版 zjc_worker 同机共存互不影响。</div>
      </el-alert>

      <div class="version-row">
        <span class="label">下发版本：</span>
        <el-input v-model="version" placeholder="如 1.0.0，留空则不下发" style="width: 240px" :disabled="versionLoading" />
      </div>
      <div class="version-row" style="margin-top: 12px">
        <span class="label">下载地址：</span>
        <el-input v-model="baseUrl" :placeholder="'如 ' + defaultBaseUrl" style="width: 420px" :disabled="versionLoading" />
        <el-button type="primary" :loading="versionSaving" @click="handleSaveVersion">保存</el-button>
      </div>
    </el-card>

    <!-- 各 PC 安装情况 -->
    <el-card class="box-card" shadow="never" style="margin-top: 16px">
      <template #header>
        <div class="card-header">
          <span>各 PC 安装情况（{{ filteredStatusList.length }}/{{ statusList.length }} 台）</span>
          <div class="header-actions">
            <el-input
              v-model="searchKeyword"
              placeholder="搜索：PC账号 / iOS账号 / 设备号 / 备注"
              clearable
              style="width: 260px"
              :prefix-icon="Search" />
            <el-button size="small" type="danger" :loading="uninstallAllLoading" @click="handleUninstallAll">一键卸载（全部）</el-button>
          </div>
        </div>
      </template>

      <el-alert type="warning" :closable="false" show-icon class="tip-alert">
        <div>· <b>AI编程工具</b>列：PC 本机检测到 Cursor / VS Code / Codex / Claude / Windsurf / Copilot 等 → 已<b>跳过安装</b> zjc_worker，且该机推流 fps 永远锁 30。</div>
        <div>· <b>AI白名单</b>：加入后该机<b>走原来 fps 逻辑</b>（不因装了 AI 工具锁 30）；不加入则只要装了 AI 工具就永远 30。按 PC 设备号，下次登录生效。</div>
        <div>· <b>§69 自动白名单</b>：上报检测到 AI 工具的设备会<b>自动加入 AI 白名单</b>；手动「移出」后该设备不再自动加回，手动「加入」恢复。</div>
        <div>· 「卸载」= 标记该 PC 下次登录时执行卸载并上报；「一键卸载」= 标记全部已上报 PC（需二次确认）。</div>
      </el-alert>

      <el-empty
        v-if="!filteredStatusList.length && !listLoading"
        :description="statusList.length ? '没有匹配的记录（试试换个关键词）' : '暂无上报（PC端登录后会自动上报安装结果）'" />

      <el-table v-else :data="filteredStatusList" v-loading="listLoading" border>
        <el-table-column label="PC 设备号" prop="pcDeviceId" min-width="180" show-overflow-tooltip />
        <el-table-column label="PC 账号" prop="pcAccounts" min-width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.pcAccounts || '—' }}</template>
        </el-table-column>
        <el-table-column label="绑定 iOS 账号" prop="iosAccounts" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.iosAccounts || '—' }}</template>
        </el-table-column>
        <el-table-column label="备注" prop="remark" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.remark">{{ row.remark }}</span>
            <span v-else style="color: #C0C4CC">—</span>
          </template>
        </el-table-column>
        <el-table-column label="安装状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.installed ? 'success' : 'danger'">
              {{ row.installed ? '已安装' : '未安装/失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="AI编程工具" width="170">
          <template #default="{ row }">
            <el-tooltip v-if="row.aiToolsDetected" :content="row.aiTools || '已检测到AI编程工具'" placement="top">
              <el-tag type="warning">检测到·已跳过</el-tag>
            </el-tooltip>
            <el-tag v-else type="info">未检测到</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="AI白名单" width="120">
          <template #default="{ row }">
            <el-tag :type="aiWhitelist.includes(row.pcDeviceId) ? 'success' : 'info'">
              {{ aiWhitelist.includes(row.pcDeviceId) ? '原逻辑' : (row.aiToolsDetected ? '锁7fps' : '—') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="版本" prop="version" width="90" />
        <el-table-column label="上报时间" prop="reportedAt" width="160" />
        <el-table-column label="操作" width="330" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="!aiWhitelist.includes(row.pcDeviceId)"
              size="small" @click="toggleAiWhitelist(row.pcDeviceId, 'add')">加入AI白名单</el-button>
            <el-button
              v-else
              size="small" type="warning" plain @click="toggleAiWhitelist(row.pcDeviceId, 'remove')">移出AI白名单</el-button>
            <!-- §59 重启：跑着但长期没连上→stop→start清卡死连接，不卸载不重装 -->
            <el-button size="small" type="primary" plain @click="handleRestart(row.pcDeviceId)">重启</el-button>
            <el-button size="small" type="danger" plain @click="handleUninstall(row.pcDeviceId)">卸载</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { getZjcVersion, setZjcVersion, getZjcStatus,
         zjcUninstall, zjcUninstallAll, zjcRestart, getAiWhitelist, setAiWhitelist } from '@/api/admin'

// ⭐ §56.22 变体：''=主版 zjc_worker / 'otg'=PC-OTG 专版 zjc_worker_otg（版本/地址/状态完全独立）
const variant = ref('')
const exeName = computed(() => variant.value === 'otg' ? 'zjc_worker_otg.exe' : 'zjc_worker.exe')
const defaultBaseUrl = computed(() => variant.value === 'otg'
  ? 'http://dl.jinfenghuang.vip/updatesoft/zjcotg' : 'http://dl.jinfenghuang.vip/updatesoft/zjc')

const version = ref('')
const baseUrl = ref('')
const versionLoading = ref(false)
const versionSaving = ref(false)

const statusList = ref([])
const listLoading = ref(false)
const aiWhitelist = ref([])
const uninstallAllLoading = ref(false)
const searchKeyword = ref('')

// 搜索：PC账号 / 绑定iOS账号(用户名+昵称) / PC设备号 / 备注，任一命中即保留
const filteredStatusList = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return statusList.value
  return statusList.value.filter(row => {
    const haystack = [row.pcAccounts, row.iosAccounts, row.pcDeviceId, row.remark]
      .filter(Boolean).join(' ').toLowerCase()
    return haystack.includes(kw)
  })
})

const loadVersion = async () => {
  versionLoading.value = true
  try {
    const res = await getZjcVersion(variant.value)
    version.value = res.version || ''
    baseUrl.value = res.baseUrl || ''
  } finally {
    versionLoading.value = false
  }
}

const handleSaveVersion = async () => {
  versionSaving.value = true
  try {
    const res = await setZjcVersion({ version: version.value.trim(), baseUrl: baseUrl.value.trim(), variant: variant.value })
    version.value = res.version || ''
    baseUrl.value = res.baseUrl || ''
    ElMessage.success('已保存')
  } catch (e) {
    ElMessage.error('保存失败')
  } finally {
    versionSaving.value = false
  }
}

const loadStatus = async () => {
  listLoading.value = true
  try {
    const res = await getZjcStatus(variant.value)
    const rows = []
    for (const item of (res.list || [])) {
      let row
      try {
        row = JSON.parse(item.raw)
      } catch (_) {
        row = { pcDeviceId: item.pcDeviceId || item.file, installed: false, version: '', error: '解析失败', reportedAt: '' }
      }
      // 后端附带的关联账号（用于搜索/展示）
      row.pcAccounts = item.pcAccounts || ''
      row.iosAccounts = item.iosAccounts || ''
      rows.push(row)
    }
    // 未安装/失败的排前面，方便排查
    rows.sort((a, b) => (a.installed === b.installed ? 0 : (a.installed ? 1 : -1)))
    statusList.value = rows
  } finally {
    listLoading.value = false
  }
}

const loadAiWhitelist = async () => {
  try {
    const res = await getAiWhitelist()
    aiWhitelist.value = res.list || []
  } catch (_) { /* ignore */ }
}

const toggleAiWhitelist = async (pcDeviceId, action) => {
  try {
    const res = await setAiWhitelist({ pcDeviceId, action })
    aiWhitelist.value = res.list || []
    ElMessage.success(action === 'add' ? '已加入AI白名单（该PC下次登录走原来fps逻辑，不锁7fps）' : '已移出AI白名单')
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

// §59 标记重启：下次登录 sc stop→start（不下载不重装），PC 回执后自动清标记
const handleRestart = async (pcDeviceId) => {
  try {
    await ElMessageBox.confirm(
      `确定标记该 PC 下次登录「重启」zjc_worker 服务？\n设备号：${pcDeviceId}\n\n适用：进程在跑但长期没连上后端 → 重启清掉卡死连接（不卸载不重装，会弹一次UAC）`,
      '重启确认', { type: 'info', confirmButtonText: '标记重启', cancelButtonText: '取消' })
  } catch (_) { return }
  try {
    await zjcRestart({ pcDeviceId, variant: variant.value })
    ElMessage.success('已标记，该 PC 下次登录将重启 zjc_worker 服务')
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

const handleUninstall = async (pcDeviceId) => {
  try {
    await ElMessageBox.confirm(`确定标记该 PC 下次登录卸载 zjc_worker？\n设备号：${pcDeviceId}`, '卸载确认', {
      type: 'warning', confirmButtonText: '标记卸载', cancelButtonText: '取消'
    })
  } catch (_) { return }
  try {
    await zjcUninstall({ pcDeviceId, variant: variant.value })
    ElMessage.success('已标记，该 PC 下次登录将卸载')
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

const handleUninstallAll = async () => {
  try {
    await ElMessageBox.confirm(
      '确定对「全部已上报的 PC」标记卸载？各机将在下次登录时卸载 zjc_worker。此操作影响所有机器，请谨慎。',
      '一键卸载 · 二次确认', { type: 'warning', confirmButtonText: '确认全部卸载', cancelButtonText: '取消' })
  } catch (_) { return }
  uninstallAllLoading.value = true
  try {
    const res = await zjcUninstallAll({ variant: variant.value })
    ElMessage.success(`已标记 ${res.marked ?? 0} 台，下次登录将卸载`)
  } catch (e) {
    ElMessage.error('操作失败')
  } finally {
    uninstallAllLoading.value = false
  }
}

const refreshAll = async () => {
  await Promise.all([loadVersion(), loadStatus(), loadAiWhitelist()])
}

// ⭐ §56.22 切换主版/OTG变体 → 重拉版本与安装状态
watch(variant, () => { refreshAll() })

onMounted(() => {
  refreshAll()
})
</script>

<style scoped>
.zjc-page { padding: 4px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.header-actions { display: flex; align-items: center; gap: 12px; }
.tip-alert { margin-bottom: 16px; }
.tip-alert div { line-height: 1.8; }
.version-row { display: flex; align-items: center; gap: 12px; }
.version-row .label { font-weight: 500; }
code { background: #f5f5f5; padding: 1px 5px; border-radius: 3px; }
</style>
