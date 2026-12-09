<template>
  <div class="srt-direct">
    <el-alert type="info" :closable="false" show-icon class="tip-alert" title="SRT直推（§134）">
      <div>Android 新版默认走「SRT直推」：手机 Camera2 直写编码器 → SRT 推到 MediaMTX 节点 → PC 用 GStreamer 直拉。本页参数在登录时下发，<b>保存后立即推给在线设备</b>（分辨率/帧率/GOP/QP 变化时手机换编码器、SRT 不断；SRT 延迟/限速变化时手机自动重连一次）。</div>
      <div>· 生效顺序：手机内置默认 ⊕ 全局（本页上半部分）⊕ 按账号覆盖（只存与全局不同的项）。</div>
      <div>· 推流节点在「SRT管理 → 节点管理」配置，只在<b>下次登录</b>生效（推流中不会切换）。</div>
      <div style="color:#e6a23c;">⚠️ 节点容量有限（118：1 核 / 出口约 48Mbps；香港：2 核），8~10Mbps 一路时观看人数很少，正式放量前先扩节点。</div>
    </el-alert>

    <!-- PC P键弹框权限（随手机心跳发给 PC） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header"><span>PC P键弹框</span></div>
      </template>
      <el-switch v-model="pPanelFree" :loading="pPanelSaving" inline-prompt active-text="不限" inactive-text="要原画质"
                 @change="savePPanel" />
      <span style="margin-left: 12px">{{ pPanelFree ? '谁都能打开 P 键弹框（默认）' : 'PC 账号开通 PC原画质，且手机账号开通 SRT全码或「原画质」会员（第 5 级），PC 才能打开 P 键弹框' }}</span>
      <div class="tip" style="margin-top: 8px; color: #909399; font-size: 12px">
        不管开关怎么设，PC 没连上在线设备时都打不开 P 键弹框。关掉后 10 秒内对在线的 PC 生效，已打开的弹框会自动关掉。<br>
        PC原画质在「用户管理」PC 账号的「更多」里开通 / 续期 / 取消，代理在子代理后台「PC端」页开通（扣 PC原画质配额）；开通后 PC 1 分钟内生效，不用重新登录。<br>
        手机正在用日卡（日试用码）的账号要不要也要求 PC原画质，在「PC设置 → 日卡也要 PC原画质」里单独设。
      </div>
      <div style="margin-top: 10px">
        PC原画质默认时长
        <el-input-number v-model="pcOriginalMonths" :min="1" :max="120" size="small" style="margin: 0 6px" /> 个月
        <el-button size="small" type="primary" :loading="pcOriginalSaving" style="margin-left: 8px" @click="savePcOriginalMonths">保存</el-button>
      </div>
    </el-card>

    <!-- 观看人数：SRS / SRT 各一套，按推流分辨率细分（只在服务器拉流鉴权生效，不下发设备） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>观看人数（按分辨率，SRS / SRT 分开）</span>
          <div>
            <el-button size="small" @click="resetViewerRes">恢复默认</el-button>
            <el-button size="small" type="primary" :loading="viewersSaving" @click="saveViewers">保存</el-button>
          </div>
        </div>
      </template>
      <el-table :data="viewerRows" size="small" border style="max-width: 720px">
        <el-table-column label="推流分辨率（按长边）" prop="name" width="260" />
        <el-table-column label="SRS（多人线路 / OTG）" width="200">
          <template #default="{ row }">
            <el-input-number v-model="viewerForm[row.key].srs" :min="row.global ? 1 : 0" :max="100" :controls="false" style="width: 80px" />
            <span class="tip">{{ row.global ? '人' : (viewerForm[row.key].srs > 0 ? '人' : '跟随全局') }}</span>
          </template>
        </el-table-column>
        <el-table-column label="SRT直推" width="200">
          <template #default="{ row }">
            <el-input-number v-model="viewerForm[row.key].srt" :min="row.global ? 1 : 0" :max="100" :controls="false" style="width: 80px" />
            <span class="tip">{{ row.global ? '人' : (viewerForm[row.key].srt > 0 ? '人' : '跟随全局') }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="tip" style="margin: 8px 0 0 12px; line-height: 1.8">
        · 拉流时后端按这路流<b>当前</b>的分辨率选人数：手机 SRT直推看档位（2K = 2560×1440、4K = 3840×2160），OTG 外接摄像头看当前采集尺寸（OTG 也是 2K/4K 都适用）；认不出分辨率（自带摄像头走 SRS，最高 1920）用「全局」。<br>
        · 填 0 = 跟随全局。默认 2K/4K 都只许 1 人看：原画码率高，多人看节点出口 ≈ 码率 × 人数，网络易崩溃。PC 档位下会提示「8K原画下禁止多人观看 网络易崩溃」，有别的电脑在看时切不上 2K/4K。<br>
        · 人数按观看端公网 IP 去重（同一网络多台 PC 算 1 人）。保存后新拉流立即生效，已在看的不受影响。SRS 全局也能在「系统配置」改，是同一个值。
      </div>
    </el-card>

    <!-- 按分辨率默认延迟：手机推流（档位没单独填时用）+ PC 直连拉流 -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>SRT 延迟（按分辨率默认）</span>
          <div>
            <el-button size="small" @click="resetLatencyRes">恢复默认</el-button>
            <el-button size="small" type="primary" :loading="latencySaving" @click="saveLatencyRes">保存并下发</el-button>
          </div>
        </div>
      </template>
      <el-table :data="latencyRows" size="small" border style="max-width: 720px">
        <el-table-column label="推流分辨率（按长边）" prop="name" width="300" />
        <el-table-column label="默认延迟" width="240">
          <template #default="{ row }">
            <el-input-number v-model="latencyForm[row.key]" :min="0" :max="5000" :step="50" :controls="false" style="width: 90px" />
            <span class="tip">{{ latencyForm[row.key] > 0 ? 'ms' : `跟随全局（${globalLatency}ms）` }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="tip" style="margin: 8px 0 0 12px; line-height: 1.8">
        · 手机推流（手机→服务器）：下面「全局默认参数」档位表里<b>没单独填「延迟ms」</b>的档位，按它的分辨率用这里的值；单独填了的以档位为准。账号覆盖里单独改过全局「SRT延迟ms」的账号不按分辨率补。<br>
        · PC 直连拉流（服务器→PC）：按手机当前档位分辨率用同一个值；PC「SRT设置」里手动调过的按分辨率记在那台电脑上。<br>
        · PC「手机延迟」手动调只改<b>当前档位</b>，换档后回到那个档的默认；手机下次登录或这里再下发时恢复后台值。<br>
        · 分辨率越高 I 帧越大，延迟要留够，否则一抖就丢包花屏。填 0 = 跟随全局；范围 80~5000ms（服务器最低 120ms）。保存后立即下发在线手机，延迟变了的手机会自动重连一次。
      </div>
    </el-card>

    <!-- 手机多久收不到 PC 在线消息才降最低档（随 TryDisconnect 下发手机） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>没有 PC 在线时手机降到最低档的等待时间</span>
          <el-button size="small" type="primary" :loading="noPcLowSaving" @click="saveNoPcLow">保存</el-button>
        </div>
      </template>
      <el-input-number v-model="noPcLowSeconds" :min="10" :max="3600" :step="30" :controls="false" style="width: 100px" />
      <span class="tip">秒（默认 300 = 5 分钟）</span>
      <div class="tip" style="margin: 8px 0 0 12px; line-height: 1.8">
        · 手机连续这么久收不到任何一台 PC 的在线消息，才自己切回超低网档位；PC 断线重连、后端部署、电脑短暂休眠期间保持原档位。原来写死 20 秒。<br>
        · 要手机新版 App（安卓 / iOS）才生效；老版本照旧 20 秒。
      </div>
    </el-card>

    <!-- PC 顶部状态栏码流显示倍数（随 TryDisconnect 下发 PC，下一条心跳就生效） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>PC 码流显示倍数（按分辨率，SRS / SRT 分开）</span>
          <div>
            <el-button size="small" @click="resetKbpsDisplay">恢复默认</el-button>
            <el-button size="small" type="primary" :loading="kbpsDisplaySaving" @click="saveKbpsDisplay">保存</el-button>
          </div>
        </div>
      </template>
      <el-table :data="kbpsDisplayRows" size="small" border style="max-width: 720px">
        <el-table-column label="PC 收到的画面分辨率" prop="name" width="300" />
        <el-table-column label="SRS（多人线路 / P2P / OTG）" width="200">
          <template #default="{ row }">
            <el-input-number v-model="kbpsDisplayForm.srs[row.key]" :min="0.1" :max="20" :step="0.5" :precision="1" :controls="false" style="width: 80px" />
            <span class="tip">倍</span>
          </template>
        </el-table-column>
        <el-table-column label="SRT直推" width="200">
          <template #default="{ row }">
            <el-input-number v-model="kbpsDisplayForm.srt[row.key]" :min="0.1" :max="20" :step="0.5" :precision="1" :controls="false" style="width: 80px" />
            <span class="tip">倍</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="tip" style="margin: 8px 0 0 12px; line-height: 1.8">
        · PC 顶部状态栏显示的码流 = 手机上报码率 × 这里的倍数（原来统一 ×3）。默认 1920 及以下 2 倍、2K / 4K 3 倍，范围 0.1~20。<br>
        · 分辨率按 PC 实际收到的画面算；手机走 SRT直推用 SRT 那列，其它（SRS / P2P / OTG）用 SRS 那列。保存后 PC 下一条心跳（约 1 秒）就按新倍数显示，要 PC 8.7.8 及以上。
      </div>
    </el-card>

    <!-- PC 可调 QP 范围（后端转发 PC 的 srt_params 前夹紧；不下发设备） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>PC 可调 QP 范围（防误设拉爆带宽）</span>
          <div>
            <el-button size="small" @click="resetQpLimits">恢复默认</el-button>
            <el-button size="small" type="primary" :loading="qpLimitsSaving" @click="saveQpLimits">保存</el-button>
          </div>
        </div>
      </template>
      <el-form inline label-width="80px" class="param-form">
        <el-form-item v-for="f in QP_LIMIT_ROWS" :key="f.p" :label="f.name">
          <span class="qp-lbl">下限</span>
          <el-input-number v-model="qpLimits[f.p + 'MinLo']" :min="0" :max="51" :controls="false" style="width: 56px" />
          <span style="margin: 0 6px">~</span>
          <el-input-number v-model="qpLimits[f.p + 'MinHi']" :min="0" :max="51" :controls="false" style="width: 56px" />
          <span class="qp-lbl" style="margin-left: 18px">上限</span>
          <el-input-number v-model="qpLimits[f.p + 'MaxLo']" :min="0" :max="51" :controls="false" style="width: 56px" />
          <span style="margin: 0 6px">~</span>
          <el-input-number v-model="qpLimits[f.p + 'MaxHi']" :min="0" :max="51" :controls="false" style="width: 56px" />
        </el-form-item>
      </el-form>
      <div class="tip" style="margin-left: 12px; line-height: 1.8">
        PC「SRT设置」改 QP 时，后端先把 I/P 帧的下限、上限分别夹进各自的区间再转给手机（手机回报的是夹过的值）；夹完下限仍高于上限时，下限压到上限。<br>
        例：I 帧下限 20~24、上限 25~28 → PC 填 I 18~30 实际下发 20~28。上限压得太低，画面一动编码器只能拼命加码率，是把节点上下行拉爆的主因。<br>
        默认 I 帧下限 20~24 / 上限 25~28，P 帧下限 22~26 / 上限 28~34。只管 PC，本页总后台自己保存的参数不受限。
      </div>
    </el-card>

    <!-- 全局参数（§137 节点改到「SRT管理 → 节点管理」） -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>全局默认参数</span>
          <div>
            <el-button size="small" :loading="loading" @click="load">刷新</el-button>
            <el-button size="small" @click="resetGlobalToBuiltin">填入内置默认</el-button>
            <el-button size="small" type="primary" :loading="saving" @click="saveGlobal">保存并下发</el-button>
          </div>
        </div>
      </template>
      <ParamForm :model="globalForm" />
    </el-card>

    <!-- 按账号覆盖 -->
    <el-card shadow="never" class="block">
      <template #header>
        <div class="card-header">
          <span>按账号覆盖</span>
          <div>
            <el-input v-model="searchUser" placeholder="输入 Android 账号" size="small" style="width: 200px; margin-right: 8px" clearable @keyup.enter="openUser(searchUser)" />
            <el-button size="small" type="primary" @click="openUser(searchUser)">编辑该账号</el-button>
          </div>
        </div>
      </template>
      <el-empty v-if="!overrides.length" description="暂无按账号覆盖（全部账号使用全局参数）" />
      <el-table v-else :data="overrides" border size="small">
        <el-table-column label="账号" prop="username" width="180" />
        <el-table-column label="覆盖项">
          <template #default="{ row }">
            <span class="mono">{{ summarize(row.params) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" prop="updatedAt" width="180" />
        <el-table-column label="操作" width="160">
          <template #default="{ row }">
            <el-button size="small" @click="openUser(row.username)">编辑</el-button>
            <el-button size="small" type="danger" plain @click="clearUser(row.username)">清除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="userDialog" :title="`账号覆盖：${editingUser}`" width="1100px" top="4vh" destroy-on-close>
      <el-alert type="info" :closable="false" class="tip-alert"
        title="表单里是该账号当前生效值；保存时只把与全局不同的项存为覆盖，其余继续跟随全局。" />
      <ParamForm :model="userForm" />
      <template #footer>
        <el-button @click="userDialog = false">取消</el-button>
        <el-button type="danger" plain @click="clearUser(editingUser, true)">清除覆盖</el-button>
        <el-button type="primary" :loading="saving" @click="saveUser">保存并下发</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, defineComponent, h, resolveComponent } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { LEVEL_NAMES } from '@/utils/levels'
import {
  getSrtDirectConfig, setSrtDirectConfig,
  getSrtDirectUser, setSrtDirectUser, deleteSrtDirectUser,
  getViewerResLimits, setViewerResLimits, getKbpsDisplay, setKbpsDisplay, getNoPcLow, setNoPcLow,
  getSrtLatencyRes, setSrtLatencyRes,
  getSrtQpLimits, setSrtQpLimits,
  getSrtPPanel, setSrtPPanel,
  getPcOriginalConfig, setPcOriginalConfig
} from '@/api/admin'

const pcOriginalMonths = ref(12)
const pcOriginalSaving = ref(false)
const loadPcOriginalMonths = async () => {
  try {
    pcOriginalMonths.value = (await getPcOriginalConfig()).defaultMonths || 12
  } catch { /* 老后端没有该接口 */ }
}
const savePcOriginalMonths = async () => {
  pcOriginalSaving.value = true
  try {
    const res = await setPcOriginalConfig(pcOriginalMonths.value)
    ElMessage.success(res.message || '已保存')
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || e.message || '保存失败')
  } finally { pcOriginalSaving.value = false }
}

const pPanelFree = ref(true)
const pPanelSaving = ref(false)
const loadPPanel = async () => {
  try {
    const res = await getSrtPPanel()
    pPanelFree.value = res.free !== false
  } catch { /* 老后端没有该接口 */ }
}
const savePPanel = async (v) => {
  pPanelSaving.value = true
  try {
    const res = await setSrtPPanel(v)
    ElMessage.success(res.message || '已保存')
  } catch (e) {
    pPanelFree.value = !v
    ElMessage.error(e?.response?.data?.error || '保存失败')
  } finally { pPanelSaving.value = false }
}

// 与 Android SrtDirectParams.DEFAULT_JSON 保持一致（§134.1）
const BUILTIN = {
  presets: {
    low: { width: 640, height: 480, fps: 25, bitrateKbps: 1500 },
    standard: { width: 1024, height: 768, fps: 25, bitrateKbps: 2500 },
    high: { width: 1440, height: 1080, fps: 25, bitrateKbps: 4500 },
    ultra: { width: 1280, height: 720, fps: 50, bitrateKbps: 4000 },
    p4k: { width: 1920, height: 1080, fps: 25, bitrateKbps: 5000 },
    p1440: { width: 1920, height: 1440, fps: 25, bitrateKbps: 6000 },
    srt2k: { width: 2560, height: 1440, fps: 25, bitrateKbps: 10000, peakKbps: 16000 },
    srt4k: { width: 3840, height: 2160, fps: 25, bitrateKbps: 16000, peakKbps: 24000, latencyMs: 1000, gopSec: 3, qpPMin: 25, qpPMax: 34 }
  },
  bitrateMode: 2, cbrQpMin: 0, iosQpMin: 18, iosQpCeil: 42, iosMinFpsPct: 80,
  qpIMin: 22, qpIMax: 30, qpPMin: 24, qpPMax: 33,
  gopSec: 2, latencyMs: 800, maxBwKbps: 0, peakKbps: 14000,
  peakCtrl: { enable: true, qpStep: 2, qpCeil: 38, holdSec: 2, recoverSec: 5 },
  disableStabilization: true
}
const PROFILES = [
  { key: 'low', name: '超低网(low)' },
  { key: 'standard', name: '高清(standard)' },
  { key: 'high', name: '超清(high)' },
  { key: 'ultra', name: '超高帧(ultra)' },
  { key: 'p4k', name: '超高清(p4k)' },
  // SRT码档（开通 SRT全码、按流量扣）：1920×1440 / 2K / 4K
  { key: 'p1440', get name() { return 'SRT全码 1920×1440(p1440)' } },
  { key: 'srt2k', name: 'SRT全码 2560×1440(srt2k)' },
  { key: 'srt4k', name: 'SRT全码 3840×2160(srt4k)' }
]
const GLOBAL_KEYS = ['bitrateMode', 'qpIMin', 'qpIMax', 'qpPMin', 'qpPMax', 'gopSec', 'latencyMs', 'maxBwKbps', 'peakKbps', 'disableStabilization']
const PRESET_BASE = ['width', 'height', 'fps', 'bitrateKbps']
const PRESET_OPT = ['peakKbps', 'latencyMs', 'gopSec', 'qpPMax']

const clone = (o) => JSON.parse(JSON.stringify(o ?? {}))
const isObj = (v) => v && typeof v === 'object' && !Array.isArray(v)
const deepMerge = (base, patch) => {
  for (const k of Object.keys(patch || {})) {
    if (isObj(base[k]) && isObj(patch[k])) deepMerge(base[k], patch[k])
    else base[k] = patch[k]
  }
  return base
}

// 参数 JSON → 表单（档位可选项为空串 = 跟随全局）
const toForm = (p) => {
  const f = reactive({ ...clone(p), peakCtrl: { ...clone(p.peakCtrl) }, presets: {}, sharpness: p.sharpness ?? null })
  for (const { key } of PROFILES) {
    const src = (p.presets || {})[key] || {}
    const row = {}
    PRESET_BASE.forEach(k => { row[k] = src[k] ?? null })
    PRESET_OPT.forEach(k => { row[k] = src[k] ?? '' })
    f.presets[key] = row
  }
  return f
}
// 表单 → 参数 JSON（完整一份）
const fromForm = (f) => {
  const out = { presets: {} }
  GLOBAL_KEYS.forEach(k => { out[k] = f[k] })
  out.cbrQpMin = Number(f.cbrQpMin) || 0
  out.iosQpMin = f.iosQpMin === null || f.iosQpMin === undefined || f.iosQpMin === '' ? 18 : Number(f.iosQpMin)
  out.iosQpCeil = f.iosQpCeil === null || f.iosQpCeil === undefined || f.iosQpCeil === '' ? 42 : Number(f.iosQpCeil)
  out.iosMinFpsPct = f.iosMinFpsPct === null || f.iosMinFpsPct === undefined || f.iosMinFpsPct === '' ? 80 : Number(f.iosMinFpsPct)
  // 边缘锐化不填 = 手机相机默认，不下发
  if (f.sharpness !== null && f.sharpness !== undefined && f.sharpness !== '') out.sharpness = Number(f.sharpness)
  out.peakCtrl = { ...f.peakCtrl }
  for (const { key } of PROFILES) {
    const r = f.presets[key]
    const o = {}
    PRESET_BASE.forEach(k => { o[k] = Number(r[k]) })
    PRESET_OPT.forEach(k => { if (r[k] !== '' && r[k] !== null && !isNaN(Number(r[k]))) o[k] = Number(r[k]) })
    if (o.qpPMax !== undefined) o.qpIMax = o.qpPMax
    out.presets[key] = o
  }
  // QP 只用一个上限（I/P 同一个，不设下限）。下限字段界面不显示，但老版本 App 还在用，也会把上限钳到 ≥ 下限 → 保存时压到不高于最低的上限
  out.qpIMax = out.qpPMax
  const lowestMax = Math.min(Number(out.qpPMax), ...Object.values(out.presets).map(o => o.qpPMax ?? Infinity))
  out.qpPMin = Math.min(Number(f.qpPMin), lowestMax)
  out.qpIMin = Math.min(Number(f.qpIMin), lowestMax)
  return out
}
// 只留与 base 不同的项（账号覆盖用）
const diff = (val, base) => {
  const out = {}
  for (const k of Object.keys(val || {})) {
    if (isObj(val[k])) {
      const d = diff(val[k], isObj(base?.[k]) ? base[k] : {})
      if (Object.keys(d).length) out[k] = d
    } else if (val[k] !== base?.[k]) out[k] = val[k]
  }
  return out
}

// QP 上限检查（只提醒不拦截）：全局 + 档位里单独填了 QP 上限的
const qpWarnings = (m) => {
  const out = []
  const check = (name, qpMax) => {
    if (qpMax > 36) out.push(`${name}QP 上限 ${qpMax} 超过 36：运动画面会明显马赛克`)
    if (qpMax < 22) out.push(`${name}QP 上限 ${qpMax} 很小：复杂画面码率会冲很高（守 QP 不守码率），上行不够会卡`)
    const pc = m.peakCtrl || {}
    if (pc.enable) {
      const ceil = Number(pc.qpCeil)
      if (ceil < qpMax) out.push(`${name}峰值控制「QP 封顶」${ceil} 小于 QP 上限 ${qpMax}：峰值控制没法抬 QP，只能直接降码率`)
      else if (ceil - qpMax > 5) out.push(`${name}峰值控制「QP 封顶」${ceil} 比 QP 上限 ${qpMax} 高 ${ceil - qpMax}：介入后画面会明显变糊，建议只高 2~3`)
    }
  }
  check('', Number(m.qpPMax))
  const cbrMin = Number(m.cbrQpMin) || 0
  if (cbrMin > 0 && cbrMin >= Number(m.qpPMax)) out.push(`CBR QP下限 ${cbrMin} 不小于默认QP ${m.qpPMax}：CBR 时 QP 会被钉死在 ${m.qpPMax}，码率不再跟目标`)
  for (const { key, name } of PROFILES) {
    const r = (m.presets || {})[key] || {}
    if (r.qpPMax !== '' && r.qpPMax !== null && r.qpPMax !== undefined && !isNaN(Number(r.qpPMax))) check(`${name}：`, Number(r.qpPMax))
  }
  return out
}

// 参数表单（全局 / 账号对话框共用）
const ParamForm = defineComponent({
  props: { model: { type: Object, required: true } },
  setup(props) {
    const C = (n) => resolveComponent(n)
    const num = (obj, key, min, max, w = 110) => h(C('el-input-number'), {
      modelValue: obj[key], 'onUpdate:modelValue': (v) => { obj[key] = v },
      min, max, controls: false, style: `width:${w}px`
    })
    const item = (label, child, tip) => h(C('el-form-item'), { label }, () => tip
      ? [child, h('span', { class: 'tip' }, tip)] : [child])
    return () => {
      const m = props.model
      return h('div', [
        h(C('el-form'), { inline: true, labelWidth: '110px', class: 'param-form' }, () => [
          item('码率模式', h(C('el-select'), {
            modelValue: m.bitrateMode, 'onUpdate:modelValue': (v) => { m.bitrateMode = v }, style: 'width:170px'
          }, () => [h(C('el-option'), { label: '弱网平衡模式(CBR)', value: 2 }), h(C('el-option'), { label: 'SRS性能模式(VBR)', value: 1 })]),
          '默认模式；弱网平衡：网速一般、细节画质一般；SRS性能：网速极高、细节画质极佳。PC P 键「SRT设置」可临时切换，PC 恢复默认 / 手机重新登录回到这里的值'),
          item('CBR QP下限', num(m, 'cbrQpMin', 0, 51, 70), '只在弱网平衡模式(CBR)生效，I/P 帧同一个；0 = 不设；要小于默认QP（大于时按默认QP）。动态码率(VBR)不设下限。新安卓才认'),
          item('iOS QP下限', num(m, 'iosQpMin', 0, 51, 70), '只对 iOS 生效（CBR / VBR 都管，I/P 帧同一个），默认 18；0 = 不设。越大越省码率、画面越糊；不能高过默认QP（高过按默认QP）。需 iOS 16 及以上、新版 iOS App'),
          item('iOS 保帧%', num(m, 'iosMinFpsPct', 30, 100, 70), '只对 iOS 生效（低延迟码控）：码率守住、QP 到上限还超时编码器会丢帧；出帧低于这个比例连续 2 秒，就把 QP 上限抬 6×log2(保帧%/实际出帧%)（单次 1~6），默认 80'),
          item('iOS QP最高抬到', num(m, 'iosQpCeil', 10, 51, 70), '只对 iOS 生效：保帧时 QP 上限最多抬到多少，默认 42（不低于默认QP）；画面简单后每 5 秒降 2 回到默认QP'),
          item('默认QP', num(m, 'qpPMax', 10, 51, 70), '= 手机编码器 QP 上限，I/P 帧同一个，不设下限（和参考 App 一样）；越小越清晰、码率越高，一般 28~33；档位表格可单独填'),
          item('GOP(秒)', num(m, 'gopSec', 1, 10, 80)),
          item('SRT延迟ms', num(m, 'latencyMs', 80, 5000, 90)),
          item('发送限速kbps', num(m, 'maxBwKbps', 0, 200000, 100), '0=不限'),
          item('峰值上限kbps', num(m, 'peakKbps', 0, 200000, 100)),
          item('关防抖', h(C('el-switch'), {
            modelValue: m.disableStabilization, 'onUpdate:modelValue': (v) => { m.disableStabilization = v }
          })),
          item('边缘锐化', h(C('el-input-number'), {
            modelValue: m.sharpness, 'onUpdate:modelValue': (v) => { m.sharpness = v },
            min: 0, max: 1, step: 0.05, precision: 2, controls: false, placeholder: '相机默认', style: 'width:90px'
          }), '0~1，空=相机默认；安卓硬件只有三档：<0.1 关 / <0.5 标准 / ≥0.5 强（PC「边缘锐化」滑条可临时改）'),
        ]),
        h('div', { class: 'qp-hint' }, [
          h('div', [h('b', '默认QP（= QP 上限）：'), '和参考 App 一样只设一个上限（I/P/B 帧同一个），不设下限：画面简单 / 开降噪时编码器能把 QP 降下去多花码率换细节。',
            'QP 越小越清晰、码率越高；参考 App 默认 30。上限一般 ≤35，再大运动画面就是马赛克。下面档位表格可按档位单独填（空=用这里的值）。']),
          h('div', '峰值控制「QP 封顶」设成比 QP 上限高 2~3 即可（如上限 32 → 封顶 34~35）。')
        ]),
        ...(() => {
          const w = qpWarnings(m)
          return w.length ? [h(C('el-alert'), { type: 'warning', closable: false, class: 'qp-warn', title: 'QP 设置提醒（不影响保存）' },
            () => w.map(t => h('div', `· ${t}`)))] : []
        })(),
        h(C('el-form'), { inline: true, labelWidth: '110px', class: 'param-form' }, () => [
          item('峰值控制', h(C('el-switch'), {
            modelValue: m.peakCtrl.enable, 'onUpdate:modelValue': (v) => { m.peakCtrl.enable = v }
          })),
          item('QP 步长', num(m.peakCtrl, 'qpStep', 1, 10, 70)),
          item('QP 封顶', num(m.peakCtrl, 'qpCeil', 0, 51, 70)),
          item('持续(秒)', num(m.peakCtrl, 'holdSec', 1, 30, 70), '超峰值/发送缓冲>45%延迟 持续多久介入'),
          item('回落(秒)', num(m.peakCtrl, 'recoverSec', 1, 120, 70))
        ]),
        // 行数据必须带上当前表单的档位对象：表格主体只在 data 变化时重画，单元格若从闭包里的 m 读写，
        //   load() 换了新表单后表格仍显示 / 修改打开页面时那份内置默认（改了存不进去、刷新又回内置值）
        h(C('el-table'), { data: PROFILES.map(p => ({ key: p.key, name: p.name, preset: m.presets[p.key] })), border: true, size: 'small' }, () => [
          h(C('el-table-column'), { label: '档位', prop: 'name', width: 130 }),
          ...[...PRESET_BASE.map(k => [k, { width: '宽', height: '高', fps: 'fps', bitrateKbps: '码率kbps' }[k], false]),
            ...PRESET_OPT.map(k => [k, { peakKbps: '峰值kbps', latencyMs: '延迟ms', gopSec: 'GOP秒', qpPMax: '默认QP' }[k], true])]
            .map(([k, label, opt]) => h(C('el-table-column'), { label: opt ? `${label}（空=${k === 'latencyMs' ? '按分辨率' : '全局'}）` : label, minWidth: opt ? 110 : 90 }, {
              default: ({ row }) => h(C('el-input'), {
                modelValue: row.preset[k] ?? '',
                'onUpdate:modelValue': (v) => { row.preset[k] = opt ? v : (v === '' ? null : Number(v)) },
                size: 'small', placeholder: !opt ? '' : (k === 'latencyMs' ? latencyPlaceholder(m, row.key) : '跟随全局')
              })
            }))
        ])
      ])
    }
  }
})

const loading = ref(false)
const saving = ref(false)
const globalParams = ref({})          // 后端存的全局覆盖（可能为空）
const globalForm = ref(toForm(clone(BUILTIN)))
const overrides = ref([])
const searchUser = ref('')
const userDialog = ref(false)
const editingUser = ref('')
const userForm = ref(toForm(clone(BUILTIN)))

const globalEffective = () => deepMerge(clone(BUILTIN), clone(globalParams.value))

const viewerRows = [
  { key: 'global', name: '全局（认不出分辨率时）', global: true },
  { key: 'r720', name: '720P 及以下（≤1280）' },
  { key: 'r1080', name: '1080P（≤1920，含 1440×1080 / 1920×1440）' },
  { key: 'r2k', name: '2K（≤2560，如 2560×1440）' },
  { key: 'r4k', name: '4K 原画（>2560，如 3840×2160）' }
]
const VIEWER_RES_DEFAULTS = { r720: { srs: 0, srt: 0 }, r1080: { srs: 0, srt: 0 }, r2k: { srs: 1, srt: 1 }, r4k: { srs: 1, srt: 1 } }
const viewerForm = reactive({ global: { srs: 4, srt: 4 }, ...clone(VIEWER_RES_DEFAULTS) })
const viewersSaving = ref(false)
const loadViewers = async () => {
  try {
    const res = await getViewerResLimits()
    viewerForm.global.srs = res.globalSrs ?? 4
    viewerForm.global.srt = res.globalSrt ?? 4
    for (const k of Object.keys(VIEWER_RES_DEFAULTS)) {
      if (res.limits?.[k]) Object.assign(viewerForm[k], res.limits[k])
    }
  } catch { /* 老后端没有该接口：保持默认显示 */ }
}
const resetViewerRes = () => {
  for (const k of Object.keys(VIEWER_RES_DEFAULTS)) Object.assign(viewerForm[k], VIEWER_RES_DEFAULTS[k])
  ElMessage.info('已填入默认（2K/4K 只许 1 人看，其余跟随全局），点「保存」生效')
}
const saveViewers = async () => {
  for (const p of ['srs', 'srt']) {
    const g = Number(viewerForm.global[p])
    if (!(g >= 1 && g <= 100)) return ElMessage.error('全局观看人数范围 1~100')
  }
  const limits = {}
  for (const k of Object.keys(VIEWER_RES_DEFAULTS)) {
    const r = viewerForm[k]
    if (!(r.srs >= 0 && r.srs <= 100 && r.srt >= 0 && r.srt <= 100)) return ElMessage.error('各分辨率人数要在 0~100（0=跟随全局）')
    limits[k] = { srs: Number(r.srs), srt: Number(r.srt) }
  }
  viewersSaving.value = true
  try {
    const res = await setViewerResLimits({ limits, globalSrs: viewerForm.global.srs, globalSrt: viewerForm.global.srt })
    ElMessage.success(res.message || '已保存')
  } finally {
    viewersSaving.value = false
  }
}

// 按分辨率默认延迟（与后端 SrtDirectService.latencyResBuiltin 一致；0 = 跟随全局 latencyMs）
const LATENCY_RES_DEFAULTS = { r720: 300, r1080: 500, r2k: 800, r4k: 1000 }
const latencyRows = [
  { key: 'r720', name: '720P 及以下（≤1280，如 640×480 / 1280×720）' },
  { key: 'r1080', name: '1080P（≤1920，含 1440×1080 / 1920×1440）' },
  { key: 'r2k', name: '2K（≤2560，如 2560×1440）' },
  { key: 'r4k', name: '4K 原画（>2560，如 3840×2160）' }
]
const latencyForm = reactive({ ...LATENCY_RES_DEFAULTS })
const latencySaving = ref(false)
const globalLatency = ref(800)
const resBucket = (w, h) => {
  const e = Math.max(Number(w) || 0, Number(h) || 0)
  return e <= 1280 ? 'r720' : (e <= 1920 ? 'r1080' : (e <= 2560 ? 'r2k' : 'r4k'))
}
// 档位表「延迟ms」空着时实际用多少（账号表单里改了全局延迟时显示全局）
function latencyPlaceholder (m, key) {
  const r = m.presets?.[key] || {}
  const v = Number(latencyForm[resBucket(r.width, r.height)])
  return v > 0 ? `按分辨率 ${v}` : `跟随全局 ${m.latencyMs}`
}
const loadLatencyRes = async () => {
  try {
    const res = await getSrtLatencyRes()
    Object.assign(latencyForm, res.latency || {})
  } catch { /* 老后端没有该接口：保持默认显示 */ }
}
const resetLatencyRes = () => {
  Object.assign(latencyForm, LATENCY_RES_DEFAULTS)
  ElMessage.info('已填入默认（720P 300 / 1080P 500 / 2K 800 / 4K 1000），点「保存并下发」生效')
}
const saveLatencyRes = async () => {
  for (const { key, name } of latencyRows) {
    const v = Number(latencyForm[key])
    if (!(v === 0 || (v >= 80 && v <= 5000))) return ElMessage.error(`${name}：延迟要在 80~5000ms（0=跟随全局）`)
  }
  latencySaving.value = true
  try {
    const res = await setSrtLatencyRes({ ...latencyForm })
    ElMessage.success(res.message || '已保存')
  } finally {
    latencySaving.value = false
  }
}

// PC 码流显示倍数（与后端 PcKbpsDisplayService.defaults 一致）
const KBPS_DISPLAY_BUCKET_DEFAULTS = { r720: 2, r1080: 2, r1440: 2, r2k: 3, r4k: 3 }
const kbpsDisplayRows = [
  { key: 'r720', name: '720P 及以下（长边 ≤1280）' },
  { key: 'r1080', name: '1080P（长边 ≤1920、短边 ≤1080，含 1440×1080）' },
  { key: 'r1440', name: '1920×1440' },
  { key: 'r2k', name: '2K（长边 ≤2560，如 2560×1440）' },
  { key: 'r4k', name: '4K（长边 >2560，如 3840×2160）' }
]
const kbpsDisplayForm = reactive({ srs: { ...KBPS_DISPLAY_BUCKET_DEFAULTS }, srt: { ...KBPS_DISPLAY_BUCKET_DEFAULTS } })
const kbpsDisplaySaving = ref(false)
const loadKbpsDisplay = async () => {
  try {
    const res = await getKbpsDisplay()
    for (const p of ['srs', 'srt']) Object.assign(kbpsDisplayForm[p], res.multiplier?.[p] || {})
  } catch { /* 老后端没有该接口：保持默认显示 */ }
}
const resetKbpsDisplay = () => {
  for (const p of ['srs', 'srt']) Object.assign(kbpsDisplayForm[p], KBPS_DISPLAY_BUCKET_DEFAULTS)
  ElMessage.info('已填入默认（1920 及以下 2 倍、2K / 4K 3 倍），点「保存」生效')
}
const saveKbpsDisplay = async () => {
  for (const p of ['srs', 'srt']) {
    for (const { key, name } of kbpsDisplayRows) {
      const v = Number(kbpsDisplayForm[p][key])
      if (!(v >= 0.1 && v <= 20)) return ElMessage.error(`${p.toUpperCase()} ${name}：倍数要在 0.1~20`)
    }
  }
  kbpsDisplaySaving.value = true
  try {
    const res = await setKbpsDisplay({ multiplier: { srs: { ...kbpsDisplayForm.srs }, srt: { ...kbpsDisplayForm.srt } } })
    for (const p of ['srs', 'srt']) Object.assign(kbpsDisplayForm[p], res.multiplier?.[p] || {})
    ElMessage.success('已保存，PC 下一条心跳就按新倍数显示')
  } finally {
    kbpsDisplaySaving.value = false
  }
}

const noPcLowSeconds = ref(300)
const noPcLowSaving = ref(false)
const loadNoPcLow = async () => {
  try {
    const res = await getNoPcLow()
    noPcLowSeconds.value = res.seconds
  } catch { /* 老后端没有该接口 */ }
}
const saveNoPcLow = async () => {
  const v = Number(noPcLowSeconds.value)
  if (!(v >= 10 && v <= 3600)) return ElMessage.error('范围 10~3600 秒')
  noPcLowSaving.value = true
  try {
    const res = await setNoPcLow({ seconds: v })
    noPcLowSeconds.value = res.seconds
    ElMessage.success('已保存，在线手机下一条心跳就按新时长')
  } finally {
    noPcLowSaving.value = false
  }
}

// 与后端 SrtQpGuard.defaults() 一致
const QP_LIMIT_DEFAULTS = {
  iMinLo: 20, iMinHi: 24, iMaxLo: 25, iMaxHi: 28,
  pMinLo: 22, pMinHi: 26, pMaxLo: 28, pMaxHi: 34
}
const QP_LIMIT_ROWS = [{ p: 'i', name: 'I 帧' }, { p: 'p', name: 'P 帧' }]
const qpLimits = reactive({ ...QP_LIMIT_DEFAULTS })
const qpLimitsSaving = ref(false)
const loadQpLimits = async () => {
  try {
    const res = await getSrtQpLimits()
    for (const k of Object.keys(QP_LIMIT_DEFAULTS)) {
      if (res.limits?.[k] !== undefined) qpLimits[k] = res.limits[k]
    }
  } catch { /* 老后端没有该接口：保持默认显示 */ }
}
const resetQpLimits = () => {
  Object.assign(qpLimits, QP_LIMIT_DEFAULTS)
  ElMessage.info('已填入默认范围，点「保存」生效')
}
const saveQpLimits = async () => {
  const l = qpLimits
  for (const { p, name } of QP_LIMIT_ROWS) {
    const [minLo, minHi, maxLo, maxHi] = ['MinLo', 'MinHi', 'MaxLo', 'MaxHi'].map(s => l[p + s])
    if (![minLo, minHi, maxLo, maxHi].every(v => v >= 0 && v <= 51)) return ElMessage.error(`${name} QP 要在 0~51`)
    if (minLo > minHi) return ElMessage.error(`${name}下限范围：左边不能大于右边`)
    if (maxLo > maxHi) return ElMessage.error(`${name}上限范围：左边不能大于右边`)
    if (minLo > maxLo || minHi > maxHi) return ElMessage.error(`${name}下限范围不能高过上限范围`)
  }
  qpLimitsSaving.value = true
  try {
    const res = await setSrtQpLimits({ ...qpLimits })
    ElMessage.success(res.message || '已保存')
  } finally {
    qpLimitsSaving.value = false
  }
}

const load = async () => {
  loadViewers()
  loadQpLimits()
  loadLatencyRes()
  loadKbpsDisplay()
  loadNoPcLow()
  loading.value = true
  try {
    const res = await getSrtDirectConfig()
    globalParams.value = res.params || {}
    globalForm.value = toForm(globalEffective())
    globalLatency.value = globalForm.value.latencyMs
    overrides.value = res.overrides || []
  } finally {
    loading.value = false
  }
}

const resetGlobalToBuiltin = () => {
  globalForm.value = toForm(clone(BUILTIN))
  ElMessage.info('已填入内置默认值，点「保存并下发」生效')
}

const validate = (p) => {
  if (p.qpIMin > p.qpIMax || p.qpPMin > p.qpPMax) return 'QP 下限不能大于上限'
  if (p.sharpness !== undefined && !(p.sharpness >= 0 && p.sharpness <= 1)) return '边缘锐化要在 0~1'
  for (const { key, name } of PROFILES) {
    const r = p.presets[key]
    if (!(r.width >= 160 && r.height >= 120 && r.fps >= 5 && r.fps <= 60 && r.bitrateKbps >= 300)) {
      return `${name}：宽高/帧率(5~60)/码率(≥300)不合法`
    }
    const q = (k) => r[k] ?? p[k]
    if (q('qpIMin') > q('qpIMax') || q('qpPMin') > q('qpPMax')) return `${name}：QP 下限不能大于上限`
  }
  return ''
}

// 有 QP 关系提醒时先确认一次（取消 → 返回 false）
const confirmQp = async (form) => {
  const w = qpWarnings(form)
  if (!w.length) return true
  try {
    await ElMessageBox.confirm(w.map(t => `· ${t}`).join('<br>'), 'QP 设置可能不合理，仍然保存？',
      { type: 'warning', dangerouslyUseHTMLString: true, confirmButtonText: '仍然保存', cancelButtonText: '回去改' })
    return true
  } catch {
    return false
  }
}

const saveGlobal = async () => {
  const params = fromForm(globalForm.value)
  const err = validate(params)
  if (err) return ElMessage.error(err)
  if (!(await confirmQp(globalForm.value))) return
  saving.value = true
  try {
    const res = await setSrtDirectConfig({ params })
    ElMessage.success(res.message || '已保存')
    await load()
  } finally {
    saving.value = false
  }
}

const openUser = async (username) => {
  const u = (username || '').trim()
  if (!u) return ElMessage.warning('请输入账号')
  const res = await getSrtDirectUser(u)
  editingUser.value = u
  // 表单显示该账号生效值 = 内置 ⊕ 全局 ⊕ 账号覆盖
  userForm.value = toForm(deepMerge(globalEffective(), clone(res.override || {})))
  userDialog.value = true
}

const saveUser = async () => {
  const full = fromForm(userForm.value)
  const err = validate(full)
  if (err) return ElMessage.error(err)
  if (!(await confirmQp(userForm.value))) return
  const override = diff(full, fromForm(toForm(globalEffective())))
  saving.value = true
  try {
    const res = await setSrtDirectUser(editingUser.value, override)
    ElMessage.success(Object.keys(override).length ? (res.message || '已保存') : '与全局一致，已清除该账号覆盖')
    userDialog.value = false
    await load()
  } finally {
    saving.value = false
  }
}

const clearUser = async (username, fromDialog = false) => {
  await ElMessageBox.confirm(`清除账号 ${username} 的覆盖，改回跟随全局？`, '确认', { type: 'warning' })
  const res = await deleteSrtDirectUser(username)
  ElMessage.success(res.message || '已清除')
  if (fromDialog) userDialog.value = false
  await load()
}

const summarize = (p) => {
  const parts = []
  const walk = (o, prefix) => {
    for (const k of Object.keys(o || {})) {
      if (isObj(o[k])) walk(o[k], prefix ? `${prefix}.${k}` : k)
      else parts.push(`${prefix ? prefix + '.' : ''}${k}=${o[k]}`)
    }
  }
  walk(p, '')
  return parts.join('  ') || '（空）'
}

onMounted(() => {
  load()
  loadPPanel()
  loadPcOriginalMonths()
})
</script>

<style scoped>
.srt-direct { display: flex; flex-direction: column; gap: 12px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.qp-lbl { color: #606266; margin-right: 6px; }
.tip-alert { margin-bottom: 4px; }
.block :deep(.param-form .el-form-item) { margin-right: 18px; margin-bottom: 10px; }
.block :deep(.tip), :deep(.tip) { margin-left: 6px; color: #909399; font-size: 12px; }
.mono { font-family: Consolas, monospace; font-size: 12px; }
.block :deep(.qp-hint), :deep(.qp-hint) { margin: 0 0 10px 12px; color: #606266; font-size: 12px; line-height: 1.8; }
:deep(.qp-warn) { margin: 0 0 12px; }
</style>
