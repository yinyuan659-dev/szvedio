<template>
  <div class="dashboard">
    <h2 class="page-title">仪表盘</h2>
    
    <!-- 管理员统计 -->
    <template v-if="userStore.isAdmin">
      <!-- 第一行：基础统计 -->
      <el-row :gutter="20" class="stat-row">
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);">
            <div class="stat-value">{{ stats.totalAgents || 0 }}</div>
            <div class="stat-label">客户总数</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #f093fb 0%, #f5576c 100%);">
            <div class="stat-value">{{ stats.totalUsers || 0 }}</div>
            <div class="stat-label">用户总数</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #4facfe 0%, #00f2fe 100%);">
            <div class="stat-value">{{ stats.totalActivations || 0 }}</div>
            <div class="stat-label">累计激活</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #43e97b 0%, #38f9d7 100%);">
            <div class="stat-value">{{ stats.todayActivations || 0 }}</div>
            <div class="stat-label">今日激活</div>
          </div>
        </el-col>
      </el-row>
      
      <!-- 第二行：iOS会员统计 -->
      <h3 class="section-title">iOS会员统计</h3>
      <el-row :gutter="20" class="stat-row">
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #11998e 0%, #38ef7d 100%);">
            <div class="stat-value">{{ stats.iosActivated || 0 }}</div>
            <div class="stat-label">已激活会员</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #eb3349 0%, #f45c43 100%);">
            <div class="stat-value">{{ stats.iosInactive || 0 }}</div>
            <div class="stat-label">未激活会员</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #5433ff 0%, #20bdff 100%);">
            <div class="stat-value">{{ stats.iosTotal || 0 }}</div>
            <div class="stat-label">iOS用户总数</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #a8c0ff 0%, #3f2b96 100%);">
            <div class="stat-value">{{ activationRate }}%</div>
            <div class="stat-label">激活率</div>
          </div>
        </el-col>
      </el-row>
      
      <!-- 第三行：各等级数量 -->
      <h3 class="section-title">各等级会员数量</h3>
      <el-row :gutter="20" class="stat-row level-row-5">
        <el-col :span="6">
          <div class="stat-card level-card" style="background: linear-gradient(135deg, #8e9eab 0%, #eef2f3 100%); color: #333;">
            <div class="stat-value">{{ stats.iosLevel1 || 0 }}</div>
            <div class="stat-label">高清会员</div>
            <div class="level-tag">等级1</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card level-card" style="background: linear-gradient(135deg, #c0c0c0 0%, #808080 100%);">
            <div class="stat-value">{{ stats.iosLevel2 || 0 }}</div>
            <div class="stat-label">超清会员</div>
            <div class="level-tag">等级2</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card level-card" style="background: linear-gradient(135deg, #f5af19 0%, #f12711 100%);">
            <div class="stat-value">{{ stats.iosLevel3 || 0 }}</div>
            <div class="stat-label">超高清会员</div>
            <div class="level-tag">等级3</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card level-card" style="background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);">
            <div class="stat-value">{{ stats.iosLevel4 || 0 }}</div>
            <div class="stat-label">超高帧会员</div>
            <div class="level-tag">等级4</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card level-card" style="background: linear-gradient(135deg, #ff416c 0%, #8e2de2 100%);">
            <div class="stat-value">{{ stats.iosLevel5 || 0 }}</div>
            <div class="stat-label">{{ LEVEL_NAMES[5] }}会员</div>
            <div class="level-tag">等级5</div>
          </div>
        </el-col>
      </el-row>
      
      <!-- 按月会员统计 -->
      <h3 class="section-title">📊 按月会员统计</h3>
      <el-card shadow="hover" class="monthly-stats-card">
        <template #header>
          <div style="display: flex; align-items: center; justify-content: space-between;">
            <span>选择月份查看各等级会员数据</span>
            <div style="display: flex; align-items: center; gap: 10px;">
              <el-date-picker
                v-model="monthPickerValue"
                type="month"
                placeholder="选择月份"
                format="YYYY年MM月"
                value-format="YYYY-MM"
                @change="onMonthPicked"
                style="width: 180px"
              />
              <!-- §104.9 当月开通详情弹框 -->
              <el-button type="primary" plain @click="openMonthDetail">当月详情</el-button>
            </div>
          </div>
        </template>
        <div v-loading="monthlyLoading">
          <el-row :gutter="20" class="stat-row">
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);">
                <div class="stat-value">{{ monthlyStats.newUsers || 0 }}</div>
                <div class="stat-label">当月新注册</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #11998e 0%, #38ef7d 100%);">
                <div class="stat-value">{{ monthlyStats.activatedTotal || 0 }}</div>
                <div class="stat-label">当月激活(不含日试用)</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #f857a6 0%, #ff5858 100%);">
                <div class="stat-value">{{ monthlyStats.dailyTrial || 0 }}</div>
                <div class="stat-label">日试用</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #8e9eab 0%, #eef2f3 100%); color: #333;">
                <div class="stat-value">{{ monthlyStats.level1 || 0 }}</div>
                <div class="stat-label">高清(L1)</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #c0c0c0 0%, #808080 100%);">
                <div class="stat-value">{{ monthlyStats.level2 || 0 }}</div>
                <div class="stat-label">超清(L2)</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #f5af19 0%, #f12711 100%);">
                <div class="stat-value">{{ monthlyStats.level3 || 0 }}</div>
                <div class="stat-label">超高清(L3)</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);">
                <div class="stat-value">{{ monthlyStats.level4 || 0 }}</div>
                <div class="stat-label">超高帧(L4)</div>
              </div>
            </el-col>
            <el-col :span="3">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #ff416c 0%, #8e2de2 100%);">
                <div class="stat-value">{{ monthlyStats.level5 || 0 }}</div>
                <div class="stat-label">{{ LEVEL_NAMES[5] }}(L5)</div>
              </div>
            </el-col>
          </el-row>
          <!-- OTG 等级码（OTG-1~OTG-4）当月开通数，单独一行，和上面主版等级分开 -->
          <el-row :gutter="20" class="stat-row">
            <el-col :span="4" v-for="lv in [1, 2, 3, 4]" :key="'otg' + lv">
              <div class="stat-card mini-stat" style="background: linear-gradient(135deg, #7c3aed 0%, #a78bfa 100%);">
                <div class="stat-value">{{ monthlyStats['otgLevel' + lv] || 0 }}</div>
                <div class="stat-label">OTG-{{ lv }} {{ ['高清', '超清', '超高清', '超高帧'][lv - 1] }}</div>
              </div>
            </el-col>
          </el-row>
        </div>
      </el-card>

      <!-- §104.9 当月开通详情弹框：正式 / 升级 / 日试用 三个 tab 分开，不混在一起 -->
      <el-dialog
        v-model="monthDetailVisible"
        :title="`${monthPickerValue} 激活码开通详情`"
        width="96%"
        top="4vh"
        destroy-on-close
      >
        <div v-loading="monthDetailLoading">
          <el-tabs v-model="monthDetailTab">
            <el-tab-pane :label="`正式开通（${monthDetail.formalCount || 0}）`" name="formal" />
            <el-tab-pane :label="`升级（${monthDetail.upgradeCount || 0}）`" name="upgrade" />
            <el-tab-pane :label="`日试用（${monthDetail.trialCount || 0}）`" name="trial" />
            <el-tab-pane :label="`OTG（${monthDetail.otgCount || 0}）`" name="otg" />
            <el-tab-pane :label="`SRT码（${monthDetail.srtCount || 0}）`" name="srt" />
          </el-tabs>

          <!-- 按类型（iOS / Android / Android-otg / Android-srt / Android-cs / Android-jfq）筛选，括号内为当前 tab 下该类型条数 -->
          <el-radio-group v-model="monthDetailPlatform" size="small" style="margin-bottom: 10px;">
            <el-radio-button v-for="p in monthDetailPlatformOptions" :key="p.value" :value="p.value">
              {{ p.label }}（{{ p.count }}）
            </el-radio-button>
          </el-radio-group>

          <!-- 按代理汇总一行 -->
          <div class="month-detail-summary">
            <span v-for="s in monthDetailAgentSummary" :key="s.agent" class="agent-chip">
              {{ s.agent }} <b>{{ s.count }}</b>
            </span>
            <span v-if="monthDetailAgentSummary.length === 0" style="color:#909399;">本月无记录</span>
          </div>

          <el-table :data="monthDetailRows" stripe size="small" max-height="560" style="width: 100%">
            <el-table-column prop="agentUsername" label="代理" width="110" sortable>
              <template #default="{ row }">
                {{ row.agentUsername || '-' }}<span v-if="row.agentNickname" style="color:#909399;"> ({{ row.agentNickname }})</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="时间" width="125" sortable>
              <template #default="{ row }">{{ fmtMonthTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column prop="username" label="账号" width="140" />
            <el-table-column prop="nickname" label="昵称" width="110">
              <template #default="{ row }">{{ row.nickname || '-' }}</template>
            </el-table-column>
            <el-table-column prop="platform" label="类型" width="110" sortable>
              <template #default="{ row }">
                <el-tag v-if="row.platform && row.platform !== '-'" size="small" effect="plain"
                        :type="row.platform === 'iOS' ? '' : row.platform === 'Android-otg' ? 'warning' : row.platform === 'Android-srt' ? 'danger' : row.platform === 'Android-cs' || row.platform === 'Android-jfq' ? 'info' : 'success'">
                  {{ row.platform }}
                </el-tag>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column prop="level" label="等级" width="95" sortable>
              <template #default="{ row }">
                <el-tag v-if="row.codeType === 5" size="small" color="#0891b2" style="color:#fff;border:none;">SRT码</el-tag>
                <el-tag v-else-if="row.codeType === 4" size="small" color="#7c3aed" style="color:#fff;border:none;">OTG-{{ row.level || 1 }}</el-tag>
                <el-tag v-else-if="row.codeType === 6" size="small" color="#7c3aed" style="color:#fff;border:none;">升到OTG-{{ row.level || 2 }}</el-tag>
                <el-tag v-else :type="levelTagType(row.level)" size="small">{{ levelName(row.level) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="activationCode" label="激活码" width="200">
              <template #default="{ row }">
                <span v-if="row.activationCode" class="code-text" :title="row.activationCode" @click="copyCode(row.activationCode)">{{ row.activationCode }}</span>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column prop="deviceInfo" label="方式" min-width="150">
              <template #default="{ row }">{{ row.deviceInfo || '-' }}</template>
            </el-table-column>
            <el-table-column label="当前等级" width="95">
              <template #default="{ row }">{{ row.currentLevel != null ? levelName(row.currentLevel) : '-' }}</template>
            </el-table-column>
            <el-table-column label="当前到期" width="125">
              <template #default="{ row }">{{ row.currentExpireAt ? fmtMonthTime(row.currentExpireAt, true) : '-' }}</template>
            </el-table-column>
            <el-table-column prop="status" label="现状" width="110" sortable>
              <template #default="{ row }">
                <el-tag :type="row.status === '有效' ? 'success' : row.status === '已过期' ? 'danger' : row.status === '已移走' ? 'warning' : 'info'" size="small">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <!-- §104.12 已移走的：显示移机链尾（现在在谁手里）+ 那份会员现在的状态，悬停看完整链路 -->
            <el-table-column prop="transferTo" label="移给（链尾）" min-width="200" sortable>
              <template #default="{ row }">
                <template v-if="row.transferred">
                  <el-tooltip placement="top" :content="`${row.transferChain}（${row.transferHops} 跳，最后一次 ${fmtMonthTime(row.transferAt)}）`">
                    <span class="transfer-to">
                      <b>{{ row.transferTo }}</b><span v-if="row.transferToNickname" style="color:#909399;"> ({{ row.transferToNickname }})</span>
                      <span v-if="row.transferHops > 1" class="hops">经 {{ row.transferHops }} 手</span>
                    </span>
                  </el-tooltip>
                  <div class="transfer-to-status">
                    <el-tag :type="row.transferToStatus === '有效' ? 'success' : row.transferToStatus === '已过期' ? 'danger' : 'info'" size="small" effect="plain">{{ row.transferToStatus }}</el-tag>
                    <span v-if="row.transferToLevel != null" style="margin-left:4px;">{{ levelName(row.transferToLevel) }}</span>
                    <span v-if="row.transferToExpireAt" style="margin-left:4px;color:#909399;">至 {{ fmtMonthTime(row.transferToExpireAt, true) }}</span>
                  </div>
                </template>
                <span v-else>-</span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-dialog>

      <!-- 第四行：激活码统计 -->
      <h3 class="section-title">激活码统计</h3>
      <el-row :gutter="20" class="stat-row">
        <el-col :span="8">
          <div class="stat-card" style="background: linear-gradient(135deg, #fa709a 0%, #fee140 100%);">
            <div class="stat-value">{{ stats.unusedCodes || 0 }}</div>
            <div class="stat-label">未使用激活码</div>
          </div>
        </el-col>
        <el-col :span="8">
          <div class="stat-card" style="background: linear-gradient(135deg, #a8edea 0%, #fed6e3 100%); color: #333;">
            <div class="stat-value">{{ stats.usedCodes || 0 }}</div>
            <div class="stat-label">已使用激活码</div>
          </div>
        </el-col>
        <el-col :span="8">
          <div class="stat-card" style="background: linear-gradient(135deg, #d299c2 0%, #fef9d7 100%); color: #333;">
            <div class="stat-value">{{ stats.totalCodes || 0 }}</div>
            <div class="stat-label">激活码总数</div>
          </div>
        </el-col>
      </el-row>
    </template>
    
    <!-- 客户统计 -->
    <template v-else>
      <el-row :gutter="20" class="stat-row">
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #c0c0c0 0%, #808080 100%);">
            <div class="stat-value">{{ profile.quotaSilver || 0 }}</div>
            <div class="stat-label">超清配额</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #ffd700 0%, #ff8c00 100%);">
            <div class="stat-value">{{ profile.quotaGold || 0 }}</div>
            <div class="stat-label">超高帧配额</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);">
            <div class="stat-value">{{ profile.unusedCodes || 0 }}</div>
            <div class="stat-label">未使用激活码</div>
          </div>
        </el-col>
        <el-col :span="6">
          <div class="stat-card" style="background: linear-gradient(135deg, #43e97b 0%, #38f9d7 100%);">
            <div class="stat-value">{{ profile.successActivations || 0 }}</div>
            <div class="stat-label">成功激活</div>
          </div>
        </el-col>
      </el-row>
      
      <!-- 快捷操作 -->
      <el-card class="quick-actions">
        <template #header>
          <span>快捷操作</span>
        </template>
        <el-row :gutter="20">
          <el-col :span="8">
            <el-button 
              type="primary" 
              size="large" 
              class="action-btn"
              @click="$router.push('/codes')"
            >
              <el-icon><Key /></el-icon>
              生成激活码
            </el-button>
          </el-col>
          <el-col :span="8">
            <el-button 
              type="success" 
              size="large" 
              class="action-btn"
              @click="$router.push('/activation-logs')"
            >
              <el-icon><List /></el-icon>
              查看激活记录
            </el-button>
          </el-col>
          <el-col :span="8">
            <el-button 
              type="info" 
              size="large" 
              class="action-btn"
              @click="$router.push('/quota-logs')"
            >
              <el-icon><Document /></el-icon>
              配额变动记录
            </el-button>
          </el-col>
        </el-row>
      </el-card>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useUserStore } from '@/stores/user'
import { getDashboard, getMonthlyActivations } from '@/api/admin'
import { ElMessage } from 'element-plus'
import { getProfile } from '@/api/agent'
import request from '@/api/request'
import { LEVEL_NAMES } from '@/utils/levels'

const userStore = useUserStore()

const stats = ref({})
const profile = ref({})

// 计算激活率
const activationRate = computed(() => {
  const total = stats.value.iosTotal || 0
  const activated = stats.value.iosActivated || 0
  if (total === 0) return 0
  return ((activated / total) * 100).toFixed(1)
})

// ==================== 按月会员统计 ====================
const now = new Date()
const monthPickerValue = ref(`${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`)
const monthlyStats = ref({})
const monthlyLoading = ref(false)

const loadMonthlyStats = async (year, month) => {
  monthlyLoading.value = true
  try {
    const res = await request.get('/admin/dashboard/monthly-stats', {
      params: { year, month }
    })
    monthlyStats.value = res || {}
  } catch (e) {
    console.error('月度统计查询失败:', e)
    monthlyStats.value = {}
  } finally {
    monthlyLoading.value = false
  }
}

const onMonthPicked = (val) => {
  if (val) {
    const [y, m] = val.split('-')
    loadMonthlyStats(parseInt(y), parseInt(m))
  }
}

// ==================== §104.9 当月开通详情弹框（正式 / 升级 / 日试用 分 tab） ====================
const monthDetailVisible = ref(false)
const monthDetailLoading = ref(false)
const monthDetailTab = ref('formal')
const monthDetailPlatform = ref('')
const monthDetail = ref({ items: [] })

const openMonthDetail = async () => {
  monthDetailVisible.value = true
  monthDetailTab.value = 'formal'
  monthDetailPlatform.value = ''
  monthDetailLoading.value = true
  try {
    const [y, m] = (monthPickerValue.value || '').split('-')
    monthDetail.value = await getMonthlyActivations(parseInt(y), parseInt(m)) || { items: [] }
  } catch (e) {
    console.error('开通详情查询失败:', e)
    monthDetail.value = { items: [] }
  } finally {
    monthDetailLoading.value = false
  }
}

// 当前 tab 的行：codeType 2=升级 6=OTG升级（都在「升级」tab） 3=日试用 4=OTG(OTG-1~4) 5=SRT码，其余(1/无码)=正式
const monthDetailTabRows = computed(() => {
  const items = monthDetail.value.items || []
  const t = monthDetailTab.value
  return items.filter(it => t === 'upgrade' ? (it.codeType === 2 || it.codeType === 6)
    : t === 'trial' ? it.codeType === 3
    : t === 'otg' ? it.codeType === 4
    : t === 'srt' ? it.codeType === 5
    : (it.codeType !== 2 && it.codeType !== 3 && it.codeType !== 4 && it.codeType !== 5 && it.codeType !== 6))
})

// 类型筛选按钮（带当前 tab 下各类型条数）
const MONTH_PLATFORMS = ['iOS', 'Android', 'Android-otg', 'Android-srt', 'Android-cs', 'Android-jfq']
const monthDetailPlatformOptions = computed(() => {
  const rows = monthDetailTabRows.value
  return [{ value: '', label: '全部', count: rows.length },
    ...MONTH_PLATFORMS.map(p => ({ value: p, label: p, count: rows.filter(it => it.platform === p).length }))]
})

const monthDetailRows = computed(() => {
  const p = monthDetailPlatform.value
  return p ? monthDetailTabRows.value.filter(it => it.platform === p) : monthDetailTabRows.value
})

// 当前 tab 按代理汇总（多→少）
const monthDetailAgentSummary = computed(() => {
  const map = {}
  for (const it of monthDetailRows.value) {
    const k = it.agentUsername || '-'
    map[k] = (map[k] || 0) + 1
  }
  return Object.entries(map).map(([agent, count]) => ({ agent, count })).sort((a, b) => b.count - a.count)
})

const copyCode = async (code) => {
  try {
    await navigator.clipboard.writeText(code)
    ElMessage.success('激活码已复制')
  } catch (e) {
    ElMessage.warning('复制失败，请手动选择')
  }
}

const levelName = (l) => ({ 0: '试用', 1: '1高清', 2: '2超清', 3: '3超高清', 4: '4超高帧', 5: '5' + LEVEL_NAMES[5] })[l] ?? (l ?? '-')
const levelTagType = (l) => ({ 1: 'info', 2: '', 3: 'success', 4: 'warning', 5: 'danger' })[l] || 'info'
const fmtMonthTime = (s, dateOnly = false) => {
  if (!s) return '-'
  const str = String(s).replace('T', ' ')
  return dateOnly ? str.substring(0, 10) : str.substring(5, 16)   // MM-DD HH:mm
}

onMounted(async () => {
  if (userStore.isAdmin) {
    try {
      stats.value = await getDashboard()
    } catch (e) {
      console.error(e)
    }
    // 加载当月会员统计
    loadMonthlyStats(now.getFullYear(), now.getMonth() + 1)
  } else {
    try {
      profile.value = await getProfile()
    } catch (e) {
      console.error(e)
    }
  }
})
</script>

<style lang="scss" scoped>
// §104.9 当月开通详情弹框（el-dialog 挂到 body，不在 .dashboard 下，故放顶层）
.month-detail-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 0 0 10px;
  .agent-chip {
    background: #f4f4f5;
    border-radius: 4px;
    padding: 2px 10px;
    font-size: 13px;
    color: #606266;
    b { color: #409eff; margin-left: 4px; }
  }
}
.code-text {
  font-family: monospace;
  font-size: 12px;
  color: #409eff;
  cursor: pointer;
  &:hover { text-decoration: underline; }
}
.transfer-to {
  cursor: help;
  .hops {
    margin-left: 6px;
    font-size: 11px;
    color: #e6a23c;
  }
}
.transfer-to-status {
  margin-top: 2px;
  font-size: 12px;
  color: #606266;
}

.dashboard {
  .section-title {
    font-size: 16px;
    font-weight: 600;
    color: #303133;
    margin: 24px 0 16px 0;
    padding-left: 10px;
    border-left: 3px solid #409eff;
  }
  
  .stat-row {
    margin-bottom: 20px;
  }
  
  .stat-card {
    text-align: center;
    padding: 25px;
    border-radius: 12px;
    color: white;
    box-shadow: 0 4px 15px rgba(0, 0, 0, 0.1);
    transition: transform 0.3s;
    position: relative;
    
    &:hover {
      transform: translateY(-5px);
    }
    
    .stat-value {
      font-size: 36px;
      font-weight: bold;
      margin-bottom: 8px;
    }
    
    .stat-label {
      font-size: 14px;
      opacity: 0.9;
    }
    
    &.level-card {
      .level-tag {
        position: absolute;
        top: 8px;
        right: 8px;
        font-size: 11px;
        padding: 2px 8px;
        background: rgba(255, 255, 255, 0.3);
        border-radius: 10px;
      }
    }
  }
  
  .monthly-stats-card {
    margin-bottom: 20px;
    
    .mini-stat {
      padding: 15px 10px;
      
      .stat-value {
        font-size: 28px;
      }
    }
  }
  
  .quick-actions {
    margin-top: 20px;
    
    .action-btn {
      width: 100%;
      height: 60px;
      font-size: 16px;
    }
  }
}
</style>

