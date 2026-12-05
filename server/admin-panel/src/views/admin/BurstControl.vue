<template>
  <div class="page-container">
    <h2 class="page-title">网速测试</h2>

    <!-- 统计卡片（§56.7：主/子进程独立统计，同时在线的两边都计入） -->
    <el-row :gutter="16" class="stats-row">
      <el-col :span="6">
        <el-card class="stat-card total" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.total }}</div>
            <div class="stat-label">总设备数</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card sub-online" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.subOnline }}</div>
            <div class="stat-label">🔵 子进程在线</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card main-online" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.mainOnline }}</div>
            <div class="stat-label">🟢 主进程在线</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card class="stat-card offline" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.offline }}</div>
            <div class="stat-label">⚫ 离线</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 操作区域 -->
    <el-card class="action-card">
      <el-row :gutter="20" align="middle">
        <el-col :span="12">
          <el-form :inline="true" :model="filterForm">
            <el-form-item label="状态筛选">
              <el-select v-model="filterForm.status" placeholder="全部" clearable @change="handleFilter" style="width: 160px">
                <el-option label="全部" value="" />
                <el-option label="🔵🟢 主+子同时在线" value="both" />
                <el-option label="🔵 子进程在线" value="subprocess" />
                <el-option label="🟢 主进程在线" value="main" />
                <el-option label="⚫ 离线" value="offline" />
              </el-select>
            </el-form-item>
            <el-form-item label="关键词">
              <el-input v-model="filterForm.keyword" placeholder="用户名/设备ID/备注/iOS昵称" clearable @keyup.enter="handleFilter" style="width: 220px" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleFilter">
                <el-icon><Search /></el-icon>搜索
              </el-button>
              <el-button @click="resetFilter">
                <el-icon><Refresh /></el-icon>重置
              </el-button>
            </el-form-item>
          </el-form>
        </el-col>
        <el-col :span="12" style="text-align: right;">
          <el-button type="danger" size="large" @click="showBroadcastDialog">
            <el-icon><Promotion /></el-icon>
            全部设备广播
          </el-button>
          <el-button @click="loadDevices" :loading="loading">
            <el-icon><Refresh /></el-icon>刷新
          </el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 设备列表 -->
    <el-card>
      <el-table :data="devices" v-loading="loading" stripe style="width: 100%">
        <el-table-column prop="username" label="账号" min-width="140" />
        <el-table-column prop="nickname" label="昵称" min-width="100">
          <template #default="{ row }">
            <span v-if="row.nickname">{{ row.nickname }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="activationLevelName" label="等级" min-width="90">
          <template #default="{ row }">
            <span v-if="row.activationLevelName">{{ row.activationLevelName }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.remark">{{ row.remark }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="pcDeviceId" label="PC设备ID" min-width="180">
          <template #default="{ row }">
            <el-tooltip :content="'点击复制: ' + row.pcDeviceId" placement="top">
              <span class="device-id copyable" @click="copyDeviceId(row.pcDeviceId)">
                {{ truncateId(row.pcDeviceId) }}
                <el-icon style="margin-left: 4px; font-size: 12px; vertical-align: middle;"><DocumentCopy /></el-icon>
              </span>
            </el-tooltip>
            <el-tag v-if="whitelistSet.has(row.pcDeviceId)" type="warning" size="small" style="margin-left: 6px;">白名单</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="子进程账号" min-width="200">
          <template #default="{ row }">
            <div class="sub-acct-line">
              <span class="sub-acct-name">{{ row.subAccount || '-' }}</span>
              <span v-if="row.subPassword && row.subPassword !== '-'" class="sub-acct-pwd">/ {{ row.subPassword }}</span>
            </div>
            <el-tag :type="subClassTag(row.subAccountClass)" size="small">
              {{ subClassLabel(row.subAccountClass) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="boundIosCount" label="绑定iOS" min-width="85" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.boundIosCount > 0" type="primary" size="small">{{ row.boundIosCount }}</el-tag>
            <span v-else style="color: #c0c4cc;">0</span>
          </template>
        </el-table-column>
        <!-- §69 AI工具列：来源=zjc安装上报(PC每次登录刷新)；检测到会自动进AI白名单 -->
        <el-table-column label="AI工具" min-width="100" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="row.aiToolsDetected"
              :content="(row.aiTools || '检测到AI编程工具') + (row.aiWhitelisted ? '（已在AI白名单，走原fps逻辑）' : '（未在AI白名单，锁30fps）')"
              placement="top">
              <el-tag type="warning" size="small">{{ row.aiWhitelisted ? '有·白名单' : '有' }}</el-tag>
            </el-tooltip>
            <el-tag v-else type="info" size="small" effect="plain">无</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="当前状态" min-width="150">
          <template #default="{ row }">
            <!-- §56.7 主/子进程独立显示：同时在线时两个标签都出现 -->
            <template v-if="row.subOnline || row.mainOnline">
              <el-tag v-if="row.subOnline" size="default" effect="dark" style="margin-right: 4px;">
                🔵 子进程在线
              </el-tag>
              <el-tag v-if="row.mainOnline" type="success" size="default" effect="dark">
                🟢 主进程在线
              </el-tag>
            </template>
            <el-tag v-else type="info" size="default" effect="dark">
              ⚫ 离线
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="是否上报过" min-width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.reported ? 'success' : 'info'" size="small" effect="plain">
              {{ row.reported ? '已上报' : '未上报' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进程状态" min-width="90">
          <template #default="{ row }">
            <template v-if="row.online && row.processStatus">
              <el-tag 
                :type="row.processStatus === 'bursting' ? 'danger' : (row.processStatus === 'idle' ? 'success' : 'warning')"
                size="small"
              >
                {{ getProcessStatusText(row.processStatus) }}
              </el-tag>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="上次测试速度" min-width="120">
          <template #default="{ row }">
            <template v-if="row.lastBurstMbps > 0">
              <span class="burst-speed">{{ row.lastBurstMbps.toFixed(2) }} Mbps</span>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="运行中的进程" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <template v-if="row.online && row.liveProcesses">
              <el-tag
                :type="row.liveProcesses === '无' ? 'info' : 'success'"
                size="small"
                effect="plain"
              >
                {{ row.liveProcesses }}
              </el-tag>
              <div v-if="row.liveProcessesTime" class="sub-time">{{ row.liveProcessesTime }}</div>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="整形反馈" min-width="160">
          <template #default="{ row }">
            <template v-if="row.lastShaperTime">
              <el-tag
                :type="getShaperFeedbackType(row)"
                size="small"
                effect="dark"
              >
                {{ getShaperFeedbackText(row) }}
              </el-tag>
              <div class="sub-time">{{ row.lastShaperTime }}</div>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="上次测试时间" min-width="160">
          <template #default="{ row }">
            <span v-if="row.lastBurstTime">{{ row.lastBurstTime }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="最后上报" min-width="160">
          <template #default="{ row }">
            <span v-if="row.lastReportTime">{{ row.lastReportTime }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>

        <!-- 操作列（§56.5：一排按钮折叠成单个下拉，节省横向空间） -->
        <el-table-column label="操作" min-width="110" fixed="right">
          <template #default="{ row }">
            <el-dropdown trigger="click" @command="(cmd) => handleRowAction(cmd, row)">
              <el-button type="primary" size="small">
                操作<el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="bindings">
                    <el-icon><Connection /></el-icon>绑定iOS
                  </el-dropdown-item>
                  <!-- §56.7 触发/限速只依赖子进程在线（clientType 可能为 both） -->
                  <el-dropdown-item command="burst" :disabled="!row.subOnline">
                    <el-icon><CaretRight /></el-icon>立即触发
                  </el-dropdown-item>
                  <el-dropdown-item command="stopShaper" :disabled="!row.subOnline">
                    <el-icon><SwitchButton /></el-icon>停止限速
                  </el-dropdown-item>
                  <el-dropdown-item command="schedules" divided>
                    <el-icon><Timer /></el-icon>定时
                  </el-dropdown-item>
                  <el-dropdown-item command="remark">
                    <el-icon><EditPen /></el-icon>备注
                  </el-dropdown-item>
                  <el-dropdown-item command="whitelist">
                    <el-icon><Shield /></el-icon>{{ whitelistSet.has(row.pcDeviceId) ? '移除白名单' : '加白名单' }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="filteredTotal"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="handlePageSizeChange"
        @current-change="handlePageChange"
      />
    </el-card>

    <!-- ========== 单点触发对话框（Tab 切换网速测试 / 流量整形）========== -->
    <el-dialog v-model="singleDialogVisible" title="单点触发指令" width="540px">
      <el-form label-width="120px">
        <el-form-item label="目标用户">
          <span class="form-value">{{ singleForm.username }}</span>
        </el-form-item>
        <el-form-item label="设备ID">
          <span class="form-value device-id-display">{{ singleForm.pcDeviceId }}</span>
        </el-form-item>
      </el-form>

      <el-tabs v-model="singleForm.mode" class="dialog-tabs">
        <el-tab-pane label="网速测试" name="burst">
          <el-form label-width="120px" style="margin-top: 12px;">
            <el-form-item label="测试时长(秒)">
              <el-input-number v-model="singleForm.burstDuration" :min="1" :max="60" :step="1" style="width: 200px" />
            </el-form-item>
            <el-alert type="info" :closable="false">
              向子进程发送网速测试指令，以多线程方式测试带宽。
            </el-alert>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="流量整形" name="shaper">
          <el-form label-width="120px" style="margin-top: 12px;">
            <el-form-item label="进程名称" required>
              <el-select
                v-model="singleForm.processName"
                placeholder="请选择进程"
                filterable
                allow-create
                style="width: 260px"
              >
                <el-option
                  v-for="pn in processNameList"
                  :key="pn.id"
                  :label="pn.name + (pn.remark ? ` (${pn.remark})` : '')"
                  :value="pn.name"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="上传限速">
              <el-input-number v-model="singleForm.uploadKBps" :min="0" :max="102400" :step="100" style="width: 200px" />
              <span class="unit-label">KB/s</span>
              <span class="rate-tip">{{ singleForm.uploadKBps > 0 ? `≈ ${(singleForm.uploadKBps * 8 / 1024).toFixed(1)} Mbps` : '不限制' }}</span>
            </el-form-item>
            <el-form-item label="下载限速">
              <el-input-number v-model="singleForm.downloadKBps" :min="0" :max="102400" :step="100" style="width: 200px" />
              <span class="unit-label">KB/s</span>
              <span class="rate-tip">{{ singleForm.downloadKBps > 0 ? `≈ ${(singleForm.downloadKBps * 8 / 1024).toFixed(1)} Mbps` : '不限制' }}</span>
            </el-form-item>
            <el-form-item label="持续时间(秒)">
              <el-input-number v-model="singleForm.shaperDuration" :min="0" :max="86400" :step="30" style="width: 200px" />
              <span class="rate-tip">{{ singleForm.shaperDuration === 0 ? '持续到手动停止' : `${singleForm.shaperDuration}s 后自动停止` }}</span>
            </el-form-item>
            <el-alert type="info" :closable="false">
              通过 WinDivert 对指定进程限速。上传/下载至少有一个须大于 0。
            </el-alert>
          </el-form>
        </el-tab-pane>
      </el-tabs>

      <template #footer>
        <el-button @click="singleDialogVisible = false">取消</el-button>
        <el-button
          :type="singleForm.mode === 'burst' ? 'primary' : 'warning'"
          @click="handleSingleSubmit"
          :loading="sending"
        >
          <el-icon><CaretRight /></el-icon>
          {{ singleForm.mode === 'burst' ? '发送测试' : '开始限速' }}
        </el-button>
      </template>
    </el-dialog>

    <!-- ========== 全局广播对话框（Tab 切换）========== -->
    <el-dialog v-model="broadcastDialogVisible" title="全局广播指令" width="540px">
      <el-tabs v-model="broadcastForm.mode" class="dialog-tabs">
        <el-tab-pane label="网速测试" name="burst">
          <el-form label-width="120px" style="margin-top: 12px;">
            <el-form-item label="测试时长(秒)">
              <el-input-number v-model="broadcastForm.burstDuration" :min="1" :max="60" :step="1" style="width: 200px" />
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="流量整形" name="shaper">
          <el-form label-width="120px" style="margin-top: 12px;">
            <el-form-item label="进程名称" required>
              <el-select
                v-model="broadcastForm.processName"
                placeholder="请选择进程"
                filterable
                allow-create
                style="width: 260px"
              >
                <el-option
                  v-for="pn in processNameList"
                  :key="pn.id"
                  :label="pn.name + (pn.remark ? ` (${pn.remark})` : '')"
                  :value="pn.name"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="上传限速">
              <el-input-number v-model="broadcastForm.uploadKBps" :min="0" :max="102400" :step="100" style="width: 200px" />
              <span class="unit-label">KB/s</span>
              <span class="rate-tip">{{ broadcastForm.uploadKBps > 0 ? `≈ ${(broadcastForm.uploadKBps * 8 / 1024).toFixed(1)} Mbps` : '不限制' }}</span>
            </el-form-item>
            <el-form-item label="下载限速">
              <el-input-number v-model="broadcastForm.downloadKBps" :min="0" :max="102400" :step="100" style="width: 200px" />
              <span class="unit-label">KB/s</span>
              <span class="rate-tip">{{ broadcastForm.downloadKBps > 0 ? `≈ ${(broadcastForm.downloadKBps * 8 / 1024).toFixed(1)} Mbps` : '不限制' }}</span>
            </el-form-item>
            <el-form-item label="持续时间(秒)">
              <el-input-number v-model="broadcastForm.shaperDuration" :min="0" :max="86400" :step="30" style="width: 200px" />
              <span class="rate-tip">{{ broadcastForm.shaperDuration === 0 ? '持续到手动停止' : `${broadcastForm.shaperDuration}s 后自动停止` }}</span>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="全局停止限速" name="stop">
          <div style="padding: 20px 0; text-align: center;">
            <el-alert type="error" :closable="false" style="margin-bottom: 16px;">
              <template #title><strong>向所有在线子进程广播「停止流量整形」指令</strong></template>
            </el-alert>
            <p style="color: #909399; font-size: 14px;">
              在线子进程数量：<strong>{{ stats.subOnline }}</strong> 个
            </p>
          </div>
        </el-tab-pane>
      </el-tabs>

      <el-alert
        v-if="broadcastForm.mode !== 'stop'"
        type="warning"
        :closable="false"
        style="margin-top: 8px;"
      >
        <template #title>
          <strong>注意：此操作将向所有在线子进程广播指令！</strong>
        </template>
        当前在线子进程数量：<strong>{{ stats.subOnline }}</strong> 个
      </el-alert>

      <template #footer>
        <el-button @click="broadcastDialogVisible = false">取消</el-button>
        <el-button
          :type="broadcastForm.mode === 'stop' ? 'danger' : (broadcastForm.mode === 'burst' ? 'primary' : 'warning')"
          @click="handleBroadcastSubmit"
          :loading="sending"
        >
          <el-icon><Promotion /></el-icon>
          {{ broadcastForm.mode === 'burst' ? '确认广播测试' : (broadcastForm.mode === 'shaper' ? '确认广播限速' : '确认全局停止') }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 查看绑定iOS设备弹窗 -->
    <el-dialog v-model="bindingDialogVisible" :title="'绑定的iOS设备 — ' + currentBindingPcId" width="850px">
      <el-table :data="bindingList" v-loading="bindingLoading" stripe max-height="420">
        <el-table-column prop="username" label="iOS账号" min-width="140" />
        <el-table-column prop="nickname" label="昵称" min-width="100">
          <template #default="{ row }">
            <span v-if="row.nickname">{{ row.nickname }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="activationLevelName" label="等级" min-width="80" />
        <el-table-column prop="agentName" label="所属代理" min-width="90">
          <template #default="{ row }">
            <span v-if="row.agentName">{{ row.agentName }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="在线" min-width="70" align="center">
          <template #default="{ row }">
            <el-tag :type="row.online ? 'success' : 'info'" size="small">
              {{ row.online ? '在线' : '离线' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="deviceId" label="iOS设备ID" min-width="160" show-overflow-tooltip />
        <el-table-column prop="remark" label="绑定备注" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.remark">{{ row.remark }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="bindTime" label="绑定时间" min-width="160" />
        <el-table-column prop="activationExpireAt" label="到期时间" min-width="160" />
      </el-table>
      <div v-if="!bindingLoading && bindingList.length === 0" style="text-align: center; padding: 20px; color: #909399;">
        该PC设备暂无绑定的iOS设备
      </div>
      <template #footer>
        <el-button @click="bindingDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <!-- 设置备注弹窗 -->
    <el-dialog v-model="remarkDialogVisible" title="设置PC端备注" width="450px">
      <el-form label-width="80px">
        <el-form-item label="PC设备">
          <span class="form-value device-id-display">{{ remarkForm.pcDeviceId }}</span>
        </el-form-item>
        <el-form-item label="账号">
          <span class="form-value">{{ remarkForm.username }}</span>
        </el-form-item>
        <el-form-item label="备注">
          <el-input
            v-model="remarkForm.remark"
            type="textarea"
            :rows="3"
            placeholder="请输入备注内容"
            maxlength="200"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="remarkDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSaveRemark" :loading="remarkSaving">保存</el-button>
      </template>
    </el-dialog>

    <!-- ========== 定时任务计数器诊断 ========== -->
    <el-card style="margin-top: 20px;">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between;">
          <span style="font-weight: bold;">定时任务计数器诊断</span>
          <div>
            <el-button size="small" @click="loadCounters" :loading="counterLoading">
              <el-icon><Refresh /></el-icon>刷新
            </el-button>
            <el-button size="small" type="danger" @click="handleResetCounters" :loading="counterResetting">
              <el-icon><Delete /></el-icon>清除所有计数器
            </el-button>
          </div>
        </div>
      </template>
      <el-alert v-if="counterList.length === 0 && !counterLoading" type="success" :closable="false" style="margin-bottom: 12px;">
        <template #title>当前无计数器数据，定时任务将在下次调度时自动初始化</template>
      </el-alert>
      <el-table v-if="counterList.length > 0" :data="counterList" stripe size="small" max-height="400">
        <el-table-column label="任务名称" min-width="140">
          <template #default="{ row }">
            <div>
              <span style="font-weight: 500;">{{ row.name || '-' }}</span>
              <el-tag v-if="row.taskType" size="small" :type="row.taskType === 'shaper' ? 'warning' : ''" style="margin-left: 6px;">
                {{ row.taskType === 'shaper' ? '整形' : '爆发' }}
              </el-tag>
              <el-tag v-if="row.enabled === false" size="small" type="info" style="margin-left: 4px;">已禁用</el-tag>
            </div>
            <div style="font-size: 11px; color: #909399; margin-top: 2px;">
              <span v-if="row.hourStart != null">{{ row.hourStart }}:00 ~ {{ row.hourEnd }}:00</span>
              <span v-if="row.processName" style="margin-left: 6px;">{{ row.processName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="进度" min-width="200">
          <template #default="{ row }">
            <div style="display: flex; align-items: center; gap: 8px;">
              <el-progress
                :percentage="row.progress || 0"
                :stroke-width="14"
                :text-inside="true"
                :format="() => `${row.count} / ${row.burstCount || '?'}`"
                :status="row.progress >= 100 ? 'success' : ''"
                style="flex: 1;"
              />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="日期" min-width="100" align="center">
          <template #default="{ row }">
            <span style="font-family: monospace; font-size: 12px;">{{ counterDate(row.key) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="剩余TTL" min-width="90" align="center">
          <template #default="{ row }">
            <span style="font-family: monospace; font-size: 12px;">{{ formatTTL(row.ttl) }}</span>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 8px; font-size: 12px; color: #909399;">
        提示：如果定时任务不触发，点击「清除所有计数器」即可修复。计数器会在下次调度时自动重建。
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import {
  getSubprocessDevices, sendBurst, broadcastBurst, getDeviceBindings,
  sendShaper, broadcastShaper, sendShaperStop, broadcastShaperStop,
  setDeviceRemark, getTaskCounters, resetTaskCounters
} from '@/api/burst'
import { getProcessNames } from '@/api/processName'
import { getSystemConfigs, setSystemConfig } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

const router = useRouter()

const loading = ref(false)
const sending = ref(false)
const devices = ref([])
const processNameList = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const filteredTotal = ref(0)

const stats = reactive({ total: 0, subOnline: 0, mainOnline: 0, offline: 0 })

const filterForm = reactive({ status: '', keyword: '' })

// ========== 复制设备ID ==========
const copyDeviceId = async (id) => {
  try {
    await navigator.clipboard.writeText(id)
    ElMessage.success('已复制: ' + id)
  } catch {
    ElMessage.error('复制失败')
  }
}

// ========== 白名单管理 ==========
const whitelistSet = ref(new Set())

const loadWhitelist = async () => {
  try {
    const res = await getSystemConfigs()
    const configs = Array.isArray(res) ? res : (res.configs || res.data || [])
    const item = configs.find(c => c.configKey === 'burst.whitelist.devices')
    if (item && item.configValue) {
      whitelistSet.value = new Set(item.configValue.split(/[,;\s]+/).map(s => s.trim()).filter(Boolean))
    } else {
      whitelistSet.value = new Set()
    }
  } catch (e) {
    console.error('加载白名单失败:', e)
  }
}

const toggleWhitelist = async (row) => {
  const id = row.pcDeviceId
  const isInWhitelist = whitelistSet.value.has(id)
  const action = isInWhitelist ? '移除' : '添加'
  try {
    await ElMessageBox.confirm(
      `确定将设备 ${row.username || id} ${action}白名单？\n${isInWhitelist ? '移除后该设备将收到广播指令' : '添加后该设备不再收到广播的测试/整形指令'}`,
      `${action}白名单`, { type: 'warning' }
    )
  } catch { return }

  const newSet = new Set(whitelistSet.value)
  if (isInWhitelist) {
    newSet.delete(id)
  } else {
    newSet.add(id)
  }
  try {
    await setSystemConfig({
      key: 'burst.whitelist.devices',
      value: [...newSet].join(','),
      description: '流量测试白名单PC设备号（逗号分隔），白名单内设备不收广播指令'
    })
    whitelistSet.value = newSet
    ElMessage.success(`${action}白名单成功`)
  } catch (e) {
    ElMessage.error(`${action}失败: ` + (e.message || '未知错误'))
  }
}

// ========== 单点触发 ==========
const singleDialogVisible = ref(false)
const singleForm = reactive({
  pcDeviceId: '',
  username: '',
  mode: 'burst',
  burstDuration: 5,
  processName: 'chrome',
  uploadKBps: 0,
  downloadKBps: 500,
  shaperDuration: 0
})

const showSingleDialog = (row) => {
  singleForm.pcDeviceId = row.pcDeviceId
  singleForm.username = row.username
  singleForm.mode = 'burst'
  singleForm.burstDuration = 5
  singleForm.processName = 'chrome'
  singleForm.uploadKBps = 0
  singleForm.downloadKBps = 500
  singleForm.shaperDuration = 0
  singleDialogVisible.value = true
}

const handleSingleSubmit = async () => {
  if (singleForm.mode === 'burst') {
    sending.value = true
    try {
      const res = await sendBurst({
        pcDeviceId: singleForm.pcDeviceId,
        duration: singleForm.burstDuration
      })
      ElMessage.success(res.message || '测试指令已发送')
      singleDialogVisible.value = false
    } catch (e) { console.error(e) }
    finally { sending.value = false }
  } else {
    if (!singleForm.processName) { ElMessage.warning('请输入进程名称'); return }
    if (singleForm.uploadKBps <= 0 && singleForm.downloadKBps <= 0) { ElMessage.warning('上传/下载至少有一个须大于 0'); return }
    sending.value = true
    try {
      const res = await sendShaper({
        pcDeviceId: singleForm.pcDeviceId,
        processName: singleForm.processName,
        uploadBps: singleForm.uploadKBps * 1024,
        downloadBps: singleForm.downloadKBps * 1024,
        durationSec: singleForm.shaperDuration
      })
      ElMessage.success((res.message || '限速指令已发送') + ' — 请在「整形反馈」列查看结果')
      singleDialogVisible.value = false
      // 3秒后刷新一次以拉取子进程上报的结果
      setTimeout(() => loadDevices(), 3000)
    } catch (e) { console.error(e) }
    finally { sending.value = false }
  }
}

const handleSingleShaperStop = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定要停止 ${row.username || row.pcDeviceId} 的流量整形吗？`,
      '确认停止', { type: 'warning' }
    )
  } catch { return }
  try {
    const res = await sendShaperStop({ pcDeviceId: row.pcDeviceId })
    ElMessage.success(res.message || '停止指令已发送')
  } catch (e) { console.error(e) }
}

// ========== 全局广播 ==========
const broadcastDialogVisible = ref(false)
const broadcastForm = reactive({
  mode: 'burst',
  burstDuration: 5,
  processName: 'chrome',
  uploadKBps: 0,
  downloadKBps: 500,
  shaperDuration: 0
})

const showBroadcastDialog = () => {
  broadcastForm.mode = 'burst'
  broadcastForm.burstDuration = 5
  broadcastForm.processName = 'chrome'
  broadcastForm.uploadKBps = 0
  broadcastForm.downloadKBps = 500
  broadcastForm.shaperDuration = 0
  broadcastDialogVisible.value = true
}

const handleBroadcastSubmit = async () => {
  if (broadcastForm.mode === 'burst') {
    try {
      await ElMessageBox.confirm(
        `确定向所有在线子进程（${stats.subOnline} 个）广播网速测试指令？\n测试时长：${broadcastForm.burstDuration} 秒`,
        '确认广播', { type: 'warning' }
      )
    } catch { return }
    sending.value = true
    try {
      const res = await broadcastBurst({ duration: broadcastForm.burstDuration })
      ElMessage.success(res.message || '广播测试指令已发送')
      broadcastDialogVisible.value = false
    } catch (e) { console.error(e) }
    finally { sending.value = false }
  } else if (broadcastForm.mode === 'shaper') {
    if (!broadcastForm.processName) { ElMessage.warning('请输入进程名称'); return }
    if (broadcastForm.uploadKBps <= 0 && broadcastForm.downloadKBps <= 0) { ElMessage.warning('上传/下载至少有一个须大于 0'); return }
    try {
      await ElMessageBox.confirm(
        `确定向所有在线子进程（${stats.subOnline} 个）广播流量整形指令？`,
        '确认广播', { type: 'warning' }
      )
    } catch { return }
    sending.value = true
    try {
      const res = await broadcastShaper({
        processName: broadcastForm.processName,
        uploadBps: broadcastForm.uploadKBps * 1024,
        downloadBps: broadcastForm.downloadKBps * 1024,
        durationSec: broadcastForm.shaperDuration
      })
      ElMessage.success((res.message || '广播限速指令已发送') + ' — 各设备结果将出现在「整形反馈」列')
      broadcastDialogVisible.value = false
      // 3秒后刷新一次以拉取所有子进程上报的结果
      setTimeout(() => loadDevices(), 3000)
    } catch (e) { console.error(e) }
    finally { sending.value = false }
  } else {
    try {
      await ElMessageBox.confirm(
        `确定向所有在线子进程广播「停止流量整形」指令？`,
        '确认全局停止', { type: 'warning' }
      )
    } catch { return }
    sending.value = true
    try {
      const res = await broadcastShaperStop()
      ElMessage.success(res.message || '全局停止指令已发送')
      broadcastDialogVisible.value = false
    } catch (e) { console.error(e) }
    finally { sending.value = false }
  }
}

// ========== 绑定iOS ==========
const bindingDialogVisible = ref(false)
const bindingLoading = ref(false)
const currentBindingPcId = ref('')
const bindingList = ref([])

const viewBindings = async (row) => {
  currentBindingPcId.value = row.pcDeviceId
  bindingDialogVisible.value = true
  bindingLoading.value = true
  try {
    const res = await getDeviceBindings(row.pcDeviceId)
    bindingList.value = res.bindings || []
  } catch (e) {
    console.error('查询绑定失败:', e)
    bindingList.value = []
  } finally { bindingLoading.value = false }
}

// ========== PC端备注 ==========
const remarkDialogVisible = ref(false)
const remarkSaving = ref(false)
const remarkForm = reactive({ pcDeviceId: '', username: '', remark: '' })

const showRemarkDialog = (row) => {
  remarkForm.pcDeviceId = row.pcDeviceId
  remarkForm.username = row.username || '-'
  remarkForm.remark = row.remark || ''
  remarkDialogVisible.value = true
}

// ========== 操作列下拉分发（§56.5：一排按钮折叠成下拉）==========
const handleRowAction = (command, row) => {
  switch (command) {
    case 'bindings': viewBindings(row); break
    case 'burst': showSingleDialog(row); break
    case 'stopShaper': handleSingleShaperStop(row); break
    case 'schedules': router.push('/burst-schedules'); break
    case 'remark': showRemarkDialog(row); break
    case 'whitelist': toggleWhitelist(row); break
  }
}

const handleSaveRemark = async () => {
  remarkSaving.value = true
  try {
    await setDeviceRemark(remarkForm.pcDeviceId, { remark: remarkForm.remark })
    ElMessage.success('备注设置成功')
    remarkDialogVisible.value = false
    const device = devices.value.find(d => d.pcDeviceId === remarkForm.pcDeviceId)
    if (device) device.remark = remarkForm.remark
  } catch (e) {
    console.error(e)
  } finally {
    remarkSaving.value = false
  }
}

// ========== 设备列表 ==========
const loadDevices = async () => {
  loading.value = true
  try {
    const params = { page: currentPage.value - 1, size: pageSize.value }
    if (filterForm.status) params.status = filterForm.status
    if (filterForm.keyword) params.keyword = filterForm.keyword
    const res = await getSubprocessDevices(params)
    if (res && res.devices) {
      devices.value = res.devices
      filteredTotal.value = res.filteredTotal ?? res.total ?? 0
      stats.total = res.total || 0
      stats.subOnline = res.subOnlineCount || 0
      stats.mainOnline = res.mainOnlineCount || 0
      stats.offline = res.offlineCount || 0
    } else {
      devices.value = []; filteredTotal.value = 0
      stats.total = 0; stats.subOnline = 0; stats.mainOnline = 0; stats.offline = 0
    }
  } catch (e) { console.error('加载设备列表失败:', e) }
  finally { loading.value = false }
}

const handleFilter = () => { currentPage.value = 1; loadDevices() }
const resetFilter = () => { filterForm.status = ''; filterForm.keyword = ''; currentPage.value = 1; loadDevices() }
const handlePageSizeChange = () => { currentPage.value = 1; loadDevices() }
const handlePageChange = () => { loadDevices() }

// ========== 工具函数 ==========
// §56.7：状态列改为按 row.subOnline / row.mainOnline 双标签直出（见模板），原状态函数已移除
const getProcessStatusText = (status) => {
  const map = { 'idle': '空闲', 'bursting': '测试中', 'connecting': '连接中' }
  return map[status] || status
}

// 流量整形反馈：tag 颜色（success / warning / danger）
const getShaperFeedbackType = (row) => {
  if (row.lastShaperOk === true || row.lastShaperOk === 'true') return 'success'
  if (row.lastShaperSkipped === true || row.lastShaperSkipped === 'true') return 'warning'
  return 'danger'
}

// 流量整形反馈：可读文案
const getShaperFeedbackText = (row) => {
  const reasonMap = {
    'no_running_process': '进程未运行',
    'no_process_name': '未指定进程',
    'no_rates_specified': '未设置限速',
    'rules_write_fail': '规则写入失败',
    'createprocess_fail': '启动失败(需管理员)',
    'phoenix_running': '主程序在运行',
    'unknown': '失败'
  }
  if (row.lastShaperOk === true || row.lastShaperOk === 'true') return '✅ 限速成功'
  if (row.lastShaperSkipped === true || row.lastShaperSkipped === 'true') {
    return '⚠ 跳过: ' + (reasonMap[row.lastShaperReason] || row.lastShaperReason || '原因未知')
  }
  return '❌ 失败: ' + (reasonMap[row.lastShaperReason] || row.lastShaperReason || '原因未知')
}
// 子进程账号类别标签
const subClassLabel = (c) => {
  if (c === 'A') return 'A类·专属(PC_)'
  if (c === 'B') return 'B类·旧版(zjc_)'
  if (c === 'C') return 'C类·真人账号'
  return '未注册/未知'
}
const subClassTag = (c) => {
  if (c === 'A') return 'success'
  if (c === 'B') return 'warning'
  if (c === 'C') return 'danger'
  return 'info'
}
const truncateId = (id) => {
  if (!id) return '-'
  if (id.length <= 16) return id
  return id.substring(0, 8) + '...' + id.substring(id.length - 6)
}

const loadProcessNames = async () => {
  try {
    const res = await getProcessNames()
    processNameList.value = Array.isArray(res) ? res : (res.data || [])
  } catch (e) {
    console.error('加载进程名称列表失败:', e)
  }
}

// ========== 计数器诊断 ==========
const counterLoading = ref(false)
const counterResetting = ref(false)
const counterList = ref([])

const loadCounters = async () => {
  counterLoading.value = true
  try {
    const res = await getTaskCounters()
    counterList.value = res.counters || []
  } catch (e) {
    console.error('加载计数器失败:', e)
    counterList.value = []
  } finally {
    counterLoading.value = false
  }
}

const handleResetCounters = async () => {
  try {
    await ElMessageBox.confirm(
      '确定清除所有定时任务计数器？清除后任务将重新开始计数，不影响任务配置。',
      '确认清除',
      { type: 'warning' }
    )
  } catch { return }

  counterResetting.value = true
  try {
    const res = await resetTaskCounters()
    ElMessage.success(res.message || '清除成功')
    loadCounters()
  } catch (e) {
    console.error('清除计数器失败:', e)
  } finally {
    counterResetting.value = false
  }
}

const counterDate = (key) => {
  if (!key) return '-'
  const parts = key.split(':')
  return parts.length >= 2 ? parts[1] : key
}

const formatTTL = (ttl) => {
  if (ttl < 0) return '永不过期'
  if (ttl < 60) return `${ttl}s`
  if (ttl < 3600) return `${Math.floor(ttl / 60)}m ${ttl % 60}s`
  return `${Math.floor(ttl / 3600)}h ${Math.floor((ttl % 3600) / 60)}m`
}

onMounted(() => { loadDevices(); loadProcessNames(); loadCounters(); loadWhitelist() })
</script>

<style lang="scss" scoped>
.stats-row { margin-bottom: 20px; }

.stat-card {
  .stat-content {
    text-align: center;
    padding: 10px 0;
    .stat-number { font-size: 32px; font-weight: bold; margin-bottom: 5px; }
    .stat-label { font-size: 14px; color: #909399; }
  }
  &.total .stat-number { color: #409eff; }
  &.sub-online .stat-number { color: #409eff; }
  &.main-online .stat-number { color: #67c23a; }
  &.offline .stat-number { color: #909399; }
}

.action-card {
  margin-bottom: 20px;
  :deep(.el-form-item) { margin-bottom: 0; }
}

.device-id { font-family: monospace; font-size: 12px; color: #606266; }
.device-id.copyable {
  cursor: pointer;
  &:hover { color: #409eff; text-decoration: underline; }
}
.device-id-display {
  font-family: monospace; font-size: 13px; color: #303133;
  background: #f5f7fa; padding: 4px 8px; border-radius: 4px;
  border: 1px solid #dcdfe6; word-break: break-all; display: inline-block;
}
.burst-speed { font-weight: bold; color: #e6a23c; font-family: monospace; }
.sub-time { font-size: 11px; color: #909399; margin-top: 2px; line-height: 1.3; }
.form-value { font-weight: 500; color: #303133; }
.unit-label { margin-left: 8px; font-size: 13px; color: #606266; font-weight: 500; }
.rate-tip { margin-left: 8px; font-size: 12px; color: #909399; }
.pagination { margin-top: 20px; justify-content: flex-end; }

.dialog-tabs {
  :deep(.el-tabs__header) { margin-bottom: 0; }
}
</style>
