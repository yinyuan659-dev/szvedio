<template>
  <div class="security-page">
    <!-- 安全概览卡片 -->
    <el-row :gutter="20" class="overview-cards">
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-icon" style="background: #f56c6c;">
            <el-icon size="28"><Warning /></el-icon>
          </div>
          <div class="stat-content">
            <div class="stat-value">{{ overview.blacklistCount || 0 }}</div>
            <div class="stat-label">黑名单IP数</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-icon" style="background: #e6a23c;">
            <el-icon size="28"><View /></el-icon>
          </div>
          <div class="stat-content">
            <div class="stat-value">{{ overview.suspiciousIpCount || 0 }}</div>
            <div class="stat-label">可疑IP数</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-icon" style="background: #409eff;">
            <el-icon size="28"><Connection /></el-icon>
          </div>
          <div class="stat-content">
            <div class="stat-value">{{ overview.uniqueIpsLastHour || 0 }}</div>
            <div class="stat-label">近1小时独立IP</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-icon" style="background: #67c23a;">
            <el-icon size="28"><Histogram /></el-icon>
          </div>
          <div class="stat-content">
            <div class="stat-value">{{ overview.totalRequestsLastHour || 0 }}</div>
            <div class="stat-label">近1小时请求数</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 限流配置信息 -->
    <el-row :gutter="20">
      <el-col :span="12">
        <el-card class="config-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span><el-icon><Setting /></el-icon> 当前限流配置</span>
              <el-tag type="success">Nginx层生效</el-tag>
            </div>
          </template>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="WebSocket">50次/秒/IP</el-descriptions-item>
            <el-descriptions-item label="API接口">20次/秒/IP</el-descriptions-item>
            <el-descriptions-item label="管理后台">30次/秒/IP</el-descriptions-item>
            <el-descriptions-item label="文件下载">5次/秒/IP</el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>
      
      <el-col :span="12">
        <el-card class="config-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span><el-icon><Timer /></el-icon> 自动封禁配置</span>
              <el-switch 
                v-model="autoBlockConfig.enabled" 
                @change="saveAutoBlockConfig"
                active-text="已启用"
                inactive-text="已禁用"
              />
            </div>
          </template>
          <el-form inline size="small">
            <el-form-item label="阈值">
              <el-input-number 
                v-model="autoBlockConfig.threshold" 
                :min="10" 
                :max="10000" 
                :step="50"
                style="width: 120px;"
              />
              <span class="form-tip">次请求</span>
            </el-form-item>
            <el-form-item label="时间">
              <el-input-number 
                v-model="autoBlockConfig.minutes" 
                :min="1" 
                :max="60"
                style="width: 80px;"
              />
              <span class="form-tip">分钟内</span>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveAutoBlockConfig">
                <el-icon><Check /></el-icon> 保存
              </el-button>
              <el-button type="warning" @click="triggerAutoBlockNow">
                <el-icon><VideoPlay /></el-icon> 立即检测
              </el-button>
            </el-form-item>
          </el-form>
          <div class="auto-block-desc">
            <el-text type="info" size="small">
              每5分钟自动检测，{{ autoBlockConfig.minutes }}分钟内超过{{ autoBlockConfig.threshold }}次请求的IP将被自动封禁
            </el-text>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 服务器 SSH 防爆破（fail2ban） -->
    <el-card class="config-card" shadow="never" v-loading="sshGuard.loading">
      <template #header>
        <div class="card-header">
          <span><el-icon><Lock /></el-icon> 服务器 SSH 防爆破（fail2ban）</span>
          <div>
            <el-switch v-model="sshGuard.form.enabled" active-text="已启用" inactive-text="已停用" style="margin-right: 12px;" />
            <el-button size="small" @click="loadSshGuard"><el-icon><Refresh /></el-icon> 刷新</el-button>
          </div>
        </div>
      </template>
      <el-form inline size="small">
        <el-form-item label="计数窗口">
          <el-input-number v-model="sshGuard.form.findtimeMinutes" :min="1" :max="1440" style="width: 110px;" />
          <span class="form-tip">分钟内</span>
        </el-form-item>
        <el-form-item label="密码错">
          <el-input-number v-model="sshGuard.form.maxretry" :min="3" :max="20" style="width: 100px;" />
          <span class="form-tip">次</span>
        </el-form-item>
        <el-form-item label="封">
          <el-input-number v-model="sshGuard.form.bantimeMinutes" :min="1" :max="43200" style="width: 120px;" />
          <span class="form-tip">分钟</span>
        </el-form-item>
        <el-form-item label="反复被封加重">
          <el-switch v-model="sshGuard.form.recidiveEnabled" />
        </el-form-item>
        <el-form-item label="一天内被封">
          <el-input-number v-model="sshGuard.form.recidiveTimes" :min="2" :max="20" :disabled="!sshGuard.form.recidiveEnabled" style="width: 100px;" />
          <span class="form-tip">次 → 封</span>
          <el-input-number v-model="sshGuard.form.recidiveBantimeDays" :min="1" :max="90" :disabled="!sshGuard.form.recidiveEnabled" style="width: 100px;" />
          <span class="form-tip">天</span>
        </el-form-item>
      </el-form>
      <el-form size="small" label-width="90px">
        <el-form-item label="白名单">
          <el-input v-model="sshGuard.ignoreText" type="textarea" :rows="2"
            placeholder="每行或逗号分隔一个 IP / 网段，如 171.217.75.84。服务器自己的 IP 自动加入，不用填" />
          <div class="form-tip">实际生效：{{ sshGuard.ignoreip.join('、') }}</div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveSshGuard"><el-icon><Check /></el-icon> 保存（各服务器 2 分钟内生效）</el-button>
          <el-text type="warning" size="small" style="margin-left: 12px;">
            你自己的出口 IP 变了要加进白名单，否则连续输错密码也会被封
          </el-text>
        </el-form-item>
      </el-form>
      <el-table :data="sshGuard.servers" size="small" stripe>
        <el-table-column prop="server" label="服务器" width="140" />
        <el-table-column label="同步" width="150">
          <template #default="{ row }">
            <el-tag v-if="row.ageSeconds == null" type="info" size="small">未上报</el-tag>
            <el-tag v-else :type="row.ageSeconds < 300 ? 'success' : 'danger'" size="small">
              {{ row.ageSeconds < 60 ? row.ageSeconds + ' 秒前' : Math.round(row.ageSeconds / 60) + ' 分钟前' }}
            </el-tag>
            <el-tag v-if="row.ageSeconds != null && !row.upToDate" type="warning" size="small" style="margin-left: 4px;">配置待生效</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="累计失败" width="90">
          <template #default="{ row }">{{ row.sshd?.totalFailed ?? '-' }}</template>
        </el-table-column>
        <el-table-column label="封禁中（sshd / 加重）">
          <template #default="{ row }">
            <template v-for="j in ['sshd', 'recidive']" :key="j">
              <el-tag v-for="ip in (row[j]?.bannedIps || [])" :key="j + ip" :type="j === 'recidive' ? 'danger' : 'warning'"
                size="small" closable style="margin: 2px;" @close="unbanSsh(row.server, ip)">
                {{ ip }}
              </el-tag>
            </template>
            <el-tag v-for="ip in row.pendingUnban" :key="'p' + ip" type="info" size="small" style="margin: 2px;">{{ ip }} 解封中</el-tag>
            <span v-if="row.pullError" class="form-tip">拉配置失败：{{ row.pullError }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 注册频率限制 -->
    <el-card class="config-card" shadow="never">
      <template #header>
        <div class="card-header">
          <span><el-icon><UserFilled /></el-icon> 注册频率限制</span>
          <el-text type="info" size="small">同一 IP 在某个注册接口建号后，多少分钟内不能再用它建新号；0 = 不限。已有账号的请求不受限</el-text>
        </div>
      </template>
      <el-form inline size="small">
        <el-form-item v-for="k in registerKinds" :key="k.key" :label="k.label">
          <el-input-number v-model="registerLimit[k.key]" :min="0" :max="10080" style="width: 110px;" />
          <span class="form-tip">分钟</span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveRegisterLimit"><el-icon><Check /></el-icon> 保存</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 标签页 -->
    <el-card class="main-card" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- 可疑IP -->
        <el-tab-pane label="可疑IP" name="suspicious">
          <div class="tab-toolbar">
            <el-form inline>
              <el-form-item label="阈值">
                <el-input-number v-model="suspiciousParams.threshold" :min="10" :max="10000" />
              </el-form-item>
              <el-form-item label="时间范围">
                <el-select v-model="suspiciousParams.minutes" style="width: 120px;">
                  <el-option label="5分钟" :value="5" />
                  <el-option label="10分钟" :value="10" />
                  <el-option label="30分钟" :value="30" />
                  <el-option label="60分钟" :value="60" />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-button type="primary" @click="loadSuspiciousIps">
                  <el-icon><Search /></el-icon> 查询
                </el-button>
                <el-button 
                  type="danger" 
                  :disabled="selectedIps.length === 0"
                  @click="batchBlockIps"
                >
                  <el-icon><CircleClose /></el-icon> 批量封禁 ({{ selectedIps.length }})
                </el-button>
              </el-form-item>
            </el-form>
          </div>
          
          <el-table 
            :data="suspiciousIps" 
            v-loading="loading.suspicious"
            @selection-change="handleSelectionChange"
            stripe
          >
            <el-table-column type="selection" width="50" />
            <el-table-column prop="ip" label="IP地址" width="150" />
            <el-table-column prop="requestCount" label="请求次数" width="120">
              <template #default="{ row }">
                <span :class="getCountClass(row.requestCount)">
                  {{ row.requestCount }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="dangerLevel" label="危险等级" width="100">
              <template #default="{ row }">
                <el-tag :type="getDangerType(row.dangerLevel)">
                  {{ getDangerText(row.dangerLevel) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="blocked" label="状态" width="100">
              <template #default="{ row }">
                <el-tag v-if="row.blocked" type="danger">已封禁</el-tag>
                <el-tag v-else type="success">正常</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200">
              <template #default="{ row }">
                <el-button 
                  v-if="!row.blocked"
                  type="danger" 
                  size="small" 
                  @click="blockIp(row.ip)"
                >
                  封禁
                </el-button>
                <el-button 
                  v-else
                  type="success" 
                  size="small" 
                  @click="unblockIp(row.ip)"
                >
                  解封
                </el-button>
                <el-button size="small" @click="showIpDetail(row.ip)">
                  详情
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 黑名单管理 -->
        <el-tab-pane label="黑名单" name="blacklist">
          <div class="tab-toolbar">
            <el-button type="primary" @click="showAddBlacklistDialog">
              <el-icon><Plus /></el-icon> 添加IP
            </el-button>
            <el-button type="danger" @click="handleClearBlacklist">
              <el-icon><Delete /></el-icon> 清空黑名单
            </el-button>
            <el-button @click="loadBlacklist">
              <el-icon><Refresh /></el-icon> 刷新
            </el-button>
          </div>
          
          <el-table :data="blacklist" v-loading="loading.blacklist" stripe>
            <el-table-column prop="ip" label="IP地址" width="180" />
            <el-table-column prop="reason" label="封禁原因" />
            <el-table-column prop="addedAt" label="封禁时间" width="200" />
            <el-table-column label="操作" width="120">
              <template #default="{ row }">
                <el-button type="success" size="small" @click="unblockIp(row.ip)">
                  解封
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- IP访问统计 -->
        <el-tab-pane label="访问统计" name="stats">
          <div class="tab-toolbar">
            <el-form inline>
              <el-form-item label="Top">
                <el-input-number v-model="statsParams.limit" :min="10" :max="200" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" @click="loadIpStats">
                  <el-icon><Search /></el-icon> 查询
                </el-button>
              </el-form-item>
            </el-form>
          </div>
          
          <el-table :data="ipStats" v-loading="loading.stats" stripe>
            <el-table-column type="index" label="#" width="60" />
            <el-table-column prop="ip" label="IP地址" width="180" />
            <el-table-column prop="requestCount" label="请求次数" width="150">
              <template #default="{ row }">
                <el-progress 
                  :percentage="getProgressPercent(row.requestCount)" 
                  :color="getProgressColor(row.requestCount)"
                  :stroke-width="12"
                  :format="() => row.requestCount"
                />
              </template>
            </el-table-column>
            <el-table-column prop="blocked" label="状态" width="100">
              <template #default="{ row }">
                <el-tag v-if="row.blocked" type="danger">已封禁</el-tag>
                <el-tag v-else type="success">正常</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200">
              <template #default="{ row }">
                <el-button 
                  v-if="!row.blocked"
                  type="danger" 
                  size="small" 
                  @click="blockIp(row.ip)"
                >
                  封禁
                </el-button>
                <el-button 
                  v-else
                  type="success" 
                  size="small" 
                  @click="unblockIp(row.ip)"
                >
                  解封
                </el-button>
                <el-button size="small" @click="showIpDetail(row.ip)">
                  详情
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 访问日志 -->
        <el-tab-pane label="访问日志" name="logs">
          <div class="tab-toolbar">
            <el-form inline>
              <el-form-item label="条数">
                <el-input-number v-model="logsParams.limit" :min="50" :max="500" :step="50" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" @click="loadAccessLogs">
                  <el-icon><Refresh /></el-icon> 刷新
                </el-button>
              </el-form-item>
            </el-form>
          </div>
          
          <el-table :data="accessLogs" v-loading="loading.logs" stripe max-height="500">
            <el-table-column prop="time" label="时间" width="200" />
            <el-table-column prop="ip" label="IP地址" width="150">
              <template #default="{ row }">
                <span :class="{ 'blocked-ip': row.blocked }">{{ row.ip }}</span>
                <el-tag v-if="row.blocked" type="danger" size="small" style="margin-left: 5px;">
                  已封禁
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="method" label="方法" width="80" />
            <el-table-column prop="path" label="路径" />
            <el-table-column label="操作" width="120">
              <template #default="{ row }">
                <el-button 
                  v-if="!row.blocked"
                  type="danger" 
                  size="small" 
                  @click="blockIp(row.ip)"
                >
                  封禁
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 白名单管理 -->
        <el-tab-pane label="白名单" name="whitelist">
          <div class="tab-toolbar">
            <el-button type="success" @click="showAddWhitelistDialog">
              <el-icon><Plus /></el-icon> 添加IP
            </el-button>
            <el-button type="warning" @click="showBatchWhitelistDialog">
              <el-icon><DocumentAdd /></el-icon> 批量添加
            </el-button>
            <el-button type="danger" @click="handleClearWhitelist">
              <el-icon><Delete /></el-icon> 清空白名单
            </el-button>
            <el-button @click="loadWhitelist">
              <el-icon><Refresh /></el-icon> 刷新
            </el-button>
            <el-tag type="success" style="margin-left: 12px;">共 {{ whitelist_data.length }} 条，无上限</el-tag>
          </div>
          <el-alert
            title="白名单中的IP永远不会被自动封禁检测命中，数量无上限"
            type="info"
            :closable="false"
            show-icon
            style="margin-bottom: 12px;"
          />
          <el-table :data="whitelist_data" v-loading="loading.whitelist" stripe>
            <el-table-column type="index" label="#" width="60" />
            <el-table-column prop="ip" label="IP地址" />
            <el-table-column label="操作" width="120">
              <template #default="{ row }">
                <el-button type="danger" size="small" @click="removeWhitelistIp(row.ip)">
                  <el-icon><Remove /></el-icon> 移除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 添加黑名单对话框 -->
    <el-dialog v-model="addDialogVisible" title="添加IP到黑名单" width="500px">
      <el-form :model="addForm" label-width="80px">
        <el-form-item label="IP地址">
          <el-input v-model="addForm.ip" placeholder="输入IP地址，如：1.2.3.4" />
        </el-form-item>
        <el-form-item label="封禁原因">
          <el-input v-model="addForm.reason" placeholder="输入封禁原因" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addDialogVisible = false">取消</el-button>
        <el-button type="danger" @click="confirmAddBlacklist">确认封禁</el-button>
      </template>
    </el-dialog>

    <!-- 添加白名单对话框 -->
    <el-dialog v-model="whitelistAddDialogVisible" title="添加IP到白名单" width="480px">
      <el-form :model="whitelistAddForm" label-width="80px">
        <el-form-item label="IP地址">
          <el-input v-model="whitelistAddForm.ip" placeholder="如：1.2.3.4 或 192.168.1.0/24" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="whitelistAddDialogVisible = false">取消</el-button>
        <el-button type="success" @click="confirmAddWhitelist">确认添加</el-button>
      </template>
    </el-dialog>

    <!-- 批量添加白名单对话框 -->
    <el-dialog v-model="whitelistBatchDialogVisible" title="批量添加IP到白名单" width="520px">
      <el-alert title="每行一个IP，无数量上限" type="info" :closable="false" show-icon style="margin-bottom: 12px;" />
      <el-input
        v-model="whitelistBatchText"
        type="textarea"
        :rows="10"
        placeholder="每行输入一个IP，例：&#10;1.2.3.4&#10;5.6.7.8&#10;192.168.1.0"
      />
      <template #footer>
        <el-button @click="whitelistBatchDialogVisible = false">取消</el-button>
        <el-button type="success" @click="confirmBatchWhitelist">批量添加</el-button>
      </template>
    </el-dialog>

    <!-- IP详情对话框 -->
    <el-dialog v-model="detailDialogVisible" :title="`IP详情: ${ipDetail.ip}`" width="700px">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="IP地址">{{ ipDetail.ip }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="ipDetail.blocked ? 'danger' : 'success'">
            {{ ipDetail.blocked ? '已封禁' : '正常' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="总请求数">{{ ipDetail.requestCount }}</el-descriptions-item>
        <el-descriptions-item label="日志条数">{{ ipDetail.logCount }}</el-descriptions-item>
      </el-descriptions>
      
      <h4 style="margin: 15px 0;">最近访问记录</h4>
      <el-table :data="ipDetail.recentLogs" max-height="300" stripe>
        <el-table-column prop="time" label="时间" width="180" />
        <el-table-column prop="method" label="方法" width="80" />
        <el-table-column prop="path" label="路径" />
      </el-table>
      
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
        <el-button 
          v-if="!ipDetail.blocked"
          type="danger" 
          @click="blockIp(ipDetail.ip); detailDialogVisible = false"
        >
          封禁此IP
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getSecurityOverview,
  getIpStats,
  getSuspiciousIps,
  getBlacklist,
  addToBlacklist,
  batchAddToBlacklist,
  removeFromBlacklist,
  clearBlacklist,
  getAccessLogs,
  getIpDetail,
  getAutoBlockConfig,
  setAutoBlockConfig,
  triggerAutoBlock,
  getWhitelist,
  addToWhitelist,
  removeFromWhitelist,
  clearWhitelist,
  getSshGuard,
  saveSshGuardConfig,
  unbanSshGuard,
  getRegisterLimit,
  setRegisterLimit
} from '@/api/admin'

// 注册频率限制
const registerKinds = [
  { key: 'register_device', label: 'iOS 注册' },
  { key: 'register_android', label: '安卓注册' },
  { key: 'register_device_simple', label: 'iOS 简化注册' },
  { key: 'register_control', label: 'PC 注册' },
  { key: 'register', label: '旧版注册' }
]
const registerLimit = reactive({})

const loadRegisterLimit = async () => {
  try {
    const res = await getRegisterLimit()
    if (res.success) Object.assign(registerLimit, res.data)
  } catch (e) {
    console.error('加载注册频率限制失败', e)
  }
}

const saveRegisterLimit = async () => {
  try {
    const res = await setRegisterLimit({ ...registerLimit })
    if (res.success) {
      Object.assign(registerLimit, res.data)
      ElMessage.success('注册频率限制已保存，立即生效')
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || '保存失败')
  }
}

// 服务器 SSH 防爆破
const sshGuard = reactive({
  loading: false,
  form: { enabled: true, maxretry: 5, findtimeMinutes: 10, bantimeMinutes: 60, recidiveEnabled: true, recidiveTimes: 3, recidiveBantimeDays: 7 },
  ignoreText: '',
  ignoreip: [],
  servers: []
})

const applySshGuard = (d) => {
  const { extraIgnoreIps, ...rest } = d.config
  Object.assign(sshGuard.form, rest)
  sshGuard.ignoreText = (extraIgnoreIps || []).join('\n')
  sshGuard.ignoreip = d.ignoreip || []
  sshGuard.servers = d.servers || []
}

const loadSshGuard = async () => {
  sshGuard.loading = true
  try {
    const res = await getSshGuard()
    if (res.success) applySshGuard(res.data)
  } catch (e) {
    console.error('加载 SSH 防爆破失败', e)
  } finally {
    sshGuard.loading = false
  }
}

const saveSshGuard = async () => {
  try {
    const extraIgnoreIps = sshGuard.ignoreText.split(/[\s,，]+/).map(s => s.trim()).filter(Boolean)
    const res = await saveSshGuardConfig({ ...sshGuard.form, extraIgnoreIps })
    if (res.success) {
      ElMessage.success(res.message)
      applySshGuard(res.data)
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.error || e.message || '保存失败')
  }
}

const unbanSsh = async (server, ip) => {
  try {
    await ElMessageBox.confirm(`解封 ${ip}？\n只解这一台（${server}），要所有服务器一起解请点「全部服务器」`, '解封确认', {
      distinguishCancelAndClose: true, confirmButtonText: '只解这一台', cancelButtonText: '全部服务器'
    }).then(() => 'one').catch((a) => { if (a === 'cancel') return 'all'; throw a })
      .then(async (scope) => {
        const res = await unbanSshGuard({ ip, server: scope === 'all' ? 'all' : server })
        if (res.success) ElMessage.success(res.message)
        loadSshGuard()
      })
  } catch (e) {
    if (e !== 'close' && e !== 'cancel') ElMessage.error('解封失败')
  }
}

// 概览数据
const overview = ref({})

// 加载状态
const loading = reactive({
  overview: false,
  suspicious: false,
  blacklist: false,
  stats: false,
  logs: false,
  whitelist: false
})

// 当前标签页
const activeTab = ref('suspicious')

// 可疑IP
const suspiciousIps = ref([])
const suspiciousParams = reactive({ threshold: 100, minutes: 5 })
const selectedIps = ref([])

// 黑名单
const blacklist = ref([])

// IP统计
const ipStats = ref([])
const statsParams = reactive({ minutes: 60, limit: 50 })
const maxRequestCount = ref(1)

// 访问日志
const accessLogs = ref([])
const logsParams = reactive({ limit: 100 })

// 白名单
const whitelist_data = ref([])
const whitelistAddDialogVisible = ref(false)
const whitelistAddForm = reactive({ ip: '' })
const whitelistBatchDialogVisible = ref(false)
const whitelistBatchText = ref('')

// 对话框
const addDialogVisible = ref(false)
const addForm = reactive({ ip: '', reason: '' })
const detailDialogVisible = ref(false)
const ipDetail = ref({})

// 自动封禁配置
const autoBlockConfig = reactive({
  enabled: true,
  threshold: 500,
  minutes: 5,
  whitelist: ''
})

// 加载概览数据
const loadOverview = async () => {
  loading.overview = true
  try {
    const res = await getSecurityOverview()
    if (res.success) {
      overview.value = res.data
    }
  } catch (e) {
    console.error('加载概览失败', e)
  } finally {
    loading.overview = false
  }
}

// 加载可疑IP
const loadSuspiciousIps = async () => {
  loading.suspicious = true
  try {
    const res = await getSuspiciousIps(suspiciousParams)
    if (res.success) {
      suspiciousIps.value = res.data
    }
  } catch (e) {
    console.error('加载可疑IP失败', e)
  } finally {
    loading.suspicious = false
  }
}

// 加载黑名单
const loadBlacklist = async () => {
  loading.blacklist = true
  try {
    const res = await getBlacklist()
    if (res.success) {
      blacklist.value = res.data
    }
  } catch (e) {
    console.error('加载黑名单失败', e)
  } finally {
    loading.blacklist = false
  }
}

// 加载IP统计
const loadIpStats = async () => {
  loading.stats = true
  try {
    const res = await getIpStats(statsParams)
    if (res.success) {
      ipStats.value = res.data
      // 计算最大值用于进度条
      maxRequestCount.value = Math.max(...res.data.map(i => i.requestCount), 1)
    }
  } catch (e) {
    console.error('加载IP统计失败', e)
  } finally {
    loading.stats = false
  }
}

// 加载访问日志
const loadAccessLogs = async () => {
  loading.logs = true
  try {
    const res = await getAccessLogs(logsParams)
    if (res.success) {
      accessLogs.value = res.data
    }
  } catch (e) {
    console.error('加载访问日志失败', e)
  } finally {
    loading.logs = false
  }
}

// 封禁IP
const blockIp = async (ip) => {
  try {
    await ElMessageBox.prompt(`确定要封禁IP: ${ip}？`, '封禁确认', {
      confirmButtonText: '确认封禁',
      cancelButtonText: '取消',
      inputPlaceholder: '请输入封禁原因',
      inputValue: '手动封禁'
    }).then(async ({ value }) => {
      const res = await addToBlacklist({ ip, reason: value })
      if (res.success) {
        ElMessage.success(res.message)
        refreshCurrentTab()
        loadOverview()
      }
    })
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('封禁失败')
    }
  }
}

// 批量封禁
const batchBlockIps = async () => {
  if (selectedIps.value.length === 0) return
  
  const ips = selectedIps.value.map(i => i.ip)
  
  try {
    await ElMessageBox.confirm(
      `确定要封禁选中的 ${ips.length} 个IP吗？`,
      '批量封禁确认',
      { confirmButtonText: '确认封禁', cancelButtonText: '取消', type: 'warning' }
    )
    
    const res = await batchAddToBlacklist({ ips, reason: '批量封禁可疑IP' })
    if (res.success) {
      ElMessage.success(res.message)
      refreshCurrentTab()
      loadOverview()
    }
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('批量封禁失败')
    }
  }
}

// 解封IP
const unblockIp = async (ip) => {
  try {
    await ElMessageBox.confirm(`确定要解封IP: ${ip}？`, '解封确认')
    const res = await removeFromBlacklist(ip)
    if (res.success) {
      ElMessage.success(res.message)
      refreshCurrentTab()
      loadOverview()
    }
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('解封失败')
    }
  }
}

// 清空黑名单
const handleClearBlacklist = async () => {
  try {
    await ElMessageBox.confirm('确定要清空整个黑名单吗？此操作不可恢复！', '危险操作', {
      confirmButtonText: '确认清空',
      cancelButtonText: '取消',
      type: 'error'
    })
    
    const res = await clearBlacklist()
    if (res.success) {
      ElMessage.success(res.message)
      loadBlacklist()
      loadOverview()
    }
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('清空失败')
    }
  }
}

// 显示添加黑名单对话框
const showAddBlacklistDialog = () => {
  addForm.ip = ''
  addForm.reason = '手动封禁'
  addDialogVisible.value = true
}

// 确认添加黑名单
const confirmAddBlacklist = async () => {
  if (!addForm.ip) {
    ElMessage.warning('请输入IP地址')
    return
  }
  
  try {
    const res = await addToBlacklist(addForm)
    if (res.success) {
      ElMessage.success(res.message)
      addDialogVisible.value = false
      loadBlacklist()
      loadOverview()
    }
  } catch (e) {
    ElMessage.error('添加失败')
  }
}

// 显示IP详情
const showIpDetail = async (ip) => {
  try {
    const res = await getIpDetail(ip, { limit: 50 })
    if (res.success) {
      ipDetail.value = res.data
      detailDialogVisible.value = true
    }
  } catch (e) {
    ElMessage.error('获取详情失败')
  }
}

// 选择变化
const handleSelectionChange = (selection) => {
  selectedIps.value = selection
}

// 标签页切换
const handleTabChange = (tab) => {
  refreshCurrentTab()
}

// 刷新当前标签页
const refreshCurrentTab = () => {
  switch (activeTab.value) {
    case 'suspicious':
      loadSuspiciousIps()
      break
    case 'blacklist':
      loadBlacklist()
      break
    case 'stats':
      loadIpStats()
      break
    case 'logs':
      loadAccessLogs()
      break
    case 'whitelist':
      loadWhitelist()
      break
  }
}

// 加载白名单
const loadWhitelist = async () => {
  loading.whitelist = true
  try {
    const res = await getWhitelist()
    if (res.success) {
      whitelist_data.value = res.data.map(ip => ({ ip }))
    }
  } catch (e) {
    console.error('加载白名单失败', e)
  } finally {
    loading.whitelist = false
  }
}

// 显示单条添加对话框
const showAddWhitelistDialog = () => {
  whitelistAddForm.ip = ''
  whitelistAddDialogVisible.value = true
}

// 确认单条添加
const confirmAddWhitelist = async () => {
  if (!whitelistAddForm.ip.trim()) {
    ElMessage.warning('请输入IP地址')
    return
  }
  try {
    const res = await addToWhitelist({ ip: whitelistAddForm.ip.trim() })
    if (res.success) {
      ElMessage.success(res.message)
      whitelistAddDialogVisible.value = false
      loadWhitelist()
    }
  } catch (e) {
    ElMessage.error('添加失败')
  }
}

// 显示批量添加对话框
const showBatchWhitelistDialog = () => {
  whitelistBatchText.value = ''
  whitelistBatchDialogVisible.value = true
}

// 确认批量添加
const confirmBatchWhitelist = async () => {
  const ips = whitelistBatchText.value.split('\n')
    .map(s => s.trim())
    .filter(s => s.length > 0)
  if (ips.length === 0) {
    ElMessage.warning('请输入至少一个IP地址')
    return
  }
  try {
    const res = await addToWhitelist({ ips })
    if (res.success) {
      ElMessage.success(res.message)
      whitelistBatchDialogVisible.value = false
      loadWhitelist()
    }
  } catch (e) {
    ElMessage.error('批量添加失败')
  }
}

// 移除白名单单条IP
const removeWhitelistIp = async (ip) => {
  try {
    await ElMessageBox.confirm(`确定要从白名单移除 ${ip}？`, '移除确认')
    const res = await removeFromWhitelist(ip)
    if (res.success) {
      ElMessage.success(res.message)
      loadWhitelist()
    }
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('移除失败')
  }
}

// 清空白名单
const handleClearWhitelist = async () => {
  try {
    await ElMessageBox.confirm('确定要清空整个白名单吗？', '清空确认', {
      confirmButtonText: '确认清空',
      cancelButtonText: '取消',
      type: 'warning'
    })
    const res = await clearWhitelist()
    if (res.success) {
      ElMessage.success(res.message)
      loadWhitelist()
    }
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('清空失败')
  }
}

// 辅助函数
const getCountClass = (count) => {
  if (count > 1000) return 'count-danger'
  if (count > 500) return 'count-warning'
  return ''
}

const getDangerType = (level) => {
  switch (level) {
    case 'high': return 'danger'
    case 'medium': return 'warning'
    default: return 'info'
  }
}

const getDangerText = (level) => {
  switch (level) {
    case 'high': return '高危'
    case 'medium': return '中危'
    default: return '低危'
  }
}

const getProgressPercent = (count) => {
  return Math.min((count / maxRequestCount.value) * 100, 100)
}

const getProgressColor = (count) => {
  if (count > 1000) return '#f56c6c'
  if (count > 500) return '#e6a23c'
  return '#409eff'
}

// 加载自动封禁配置
const loadAutoBlockConfig = async () => {
  try {
    const res = await getAutoBlockConfig()
    if (res.success) {
      Object.assign(autoBlockConfig, res.data)
    }
  } catch (e) {
    console.error('加载自动封禁配置失败', e)
  }
}

// 保存自动封禁配置
const saveAutoBlockConfig = async () => {
  try {
    const res = await setAutoBlockConfig({
      enabled: autoBlockConfig.enabled,
      threshold: autoBlockConfig.threshold,
      minutes: autoBlockConfig.minutes
    })
    if (res.success) {
      ElMessage.success('自动封禁配置已保存')
    }
  } catch (e) {
    ElMessage.error('保存配置失败')
  }
}

// 立即触发自动封禁检测
const triggerAutoBlockNow = async () => {
  try {
    await ElMessageBox.confirm(
      `确定要立即检测吗？\n将封禁${autoBlockConfig.minutes}分钟内超过${autoBlockConfig.threshold}次请求的IP`,
      '立即检测',
      { confirmButtonText: '确认检测', cancelButtonText: '取消', type: 'warning' }
    )
    
    const res = await triggerAutoBlock({
      threshold: autoBlockConfig.threshold,
      minutes: autoBlockConfig.minutes
    })
    
    if (res.success) {
      ElMessage.success(res.message)
      if (res.blockedCount > 0) {
        loadOverview()
        refreshCurrentTab()
      }
    }
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.error('检测失败')
    }
  }
}

// 初始化
onMounted(() => {
  loadOverview()
  loadSuspiciousIps()
  loadAutoBlockConfig()
  loadSshGuard()
  loadRegisterLimit()
})
</script>

<style lang="scss" scoped>
.security-page {
  .overview-cards {
    margin-bottom: 20px;
    
    .stat-card {
      display: flex;
      align-items: center;
      padding: 10px;
      
      .stat-icon {
        width: 60px;
        height: 60px;
        border-radius: 8px;
        display: flex;
        align-items: center;
        justify-content: center;
        color: #fff;
        margin-right: 15px;
      }
      
      .stat-content {
        .stat-value {
          font-size: 28px;
          font-weight: bold;
          color: #303133;
        }
        
        .stat-label {
          font-size: 14px;
          color: #909399;
          margin-top: 5px;
        }
      }
    }
  }
  
  .config-card {
    margin-bottom: 20px;
    
    .card-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      
      span {
        display: flex;
        align-items: center;
        gap: 8px;
        font-weight: bold;
      }
    }
  }
  
  .main-card {
    .tab-toolbar {
      margin-bottom: 15px;
      padding-bottom: 15px;
      border-bottom: 1px solid #ebeef5;
    }
  }
  
  .count-danger {
    color: #f56c6c;
    font-weight: bold;
  }
  
  .count-warning {
    color: #e6a23c;
    font-weight: bold;
  }
  
  .blocked-ip {
    color: #f56c6c;
    text-decoration: line-through;
  }
  
  .form-tip {
    margin-left: 5px;
    color: #909399;
    font-size: 12px;
  }
  
  .auto-block-desc {
    margin-top: 10px;
    padding-top: 10px;
    border-top: 1px dashed #ebeef5;
  }
}
</style>
