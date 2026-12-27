<template>
  <div class="page-container">
    <h2 class="page-title">用户管理</h2>
    
    <!-- 统计卡片 -->
    <el-row :gutter="16" class="stats-row">
      <el-col :span="5">
        <el-card class="stat-card total" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.total }}</div>
            <div class="stat-label">总用户数</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="5">
        <el-card class="stat-card ios" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.ios }}</div>
            <div class="stat-label">iOS设备端</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="5">
        <el-card class="stat-card android" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.android }}</div>
            <div class="stat-label">Android设备端</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="5">
        <el-card class="stat-card control" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.control }}</div>
            <div class="stat-label">控制端</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="4">
        <el-card class="stat-card banned" shadow="hover">
          <div class="stat-content">
            <div class="stat-number">{{ stats.banned }}</div>
            <div class="stat-label">已封禁</div>
          </div>
        </el-card>
      </el-col>
    </el-row>
    
    <!-- 筛选区域 -->
    <el-card class="filter-card">
      <el-form :inline="true" :model="filterForm">
        <el-form-item label="所属代理">
          <el-select v-model="filterForm.agentId" placeholder="全部代理" clearable @change="handleFilter" style="width: 160px">
            <el-option label="全部代理" value="" />
            <el-option label="A（无代理）" value="TYPE_A" />
            <el-option v-for="agent in agentList" :key="agent.id" :label="agent.nickname || agent.username" :value="agent.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="代理类型">
          <el-select v-model="filterForm.agentType" placeholder="全部类型" clearable @change="handleFilter" style="width: 120px">
            <el-option label="全部类型" value="" />
            <el-option label="A（无代理）" value="A" />
            <el-option v-for="agent in uniqueAgentTypes" :key="agent.type" :label="agent.type" :value="agent.type" />
          </el-select>
        </el-form-item>
        <el-form-item label="用户类型">
          <el-select v-model="filterForm.userType" placeholder="全部" clearable @change="handleTypeChange" style="width: 160px">
            <el-option label="全部" value="" />
            <el-option label="iOS设备端" value="VIP_VIEW" />
            <el-option label="Android设备端" value="ANDROID_VIEW" />
            <!-- §57.6 OTG 专版（设备号 android 前缀 + otg 后缀） -->
            <el-option label="Android-OTG" value="ANDROID_OTG_VIEW" />
            <!-- srtapp（健康养生）：设备号 androidsrt 前缀 -->
            <el-option label="Android-SRT" value="ANDROID_SRT_VIEW" />
            <!-- jfhcs（金凤凰 cs 版）：设备号 androidcs 前缀 -->
            <el-option label="Android-cs" value="ANDROID_CS_VIEW" />
            <el-option label="Android-jfq" value="ANDROID_JFQ_VIEW" />
            <el-option label="控制端" value="VIP_CONTROL" />
          </el-select>
        </el-form-item>
        <el-form-item label="设备端筛选">
          <el-select v-model="filterForm.filter" placeholder="全部" clearable :disabled="isDeviceFilterDisabled" @change="handleFilter" style="width: 160px">
            <el-option label="全部" value="" />
            <el-option label="已激活（所有等级）" value="ios_activated" />
            <el-option label="未激活" value="ios_inactive" />
            <el-option label="高清会员（等级1）" value="ios_level_1" />
            <el-option label="超清会员（等级2）" value="ios_level_2" />
            <el-option label="超高清会员（等级3）" value="ios_level_3" />
            <el-option label="超高帧会员（等级4）" value="ios_level_4" />
            <el-option :label="LEVEL_NAMES[5] + '会员（等级5）'" value="ios_level_5" />
          </el-select>
        </el-form-item>
        <el-form-item label="在线状态">
          <el-select v-model="filterForm.onlineStatus" placeholder="全部" clearable :disabled="isDeviceFilterDisabled" @change="handleFilter" style="width: 100px">
            <el-option label="全部" value="" />
            <el-option label="在线" value="online" />
            <el-option label="离线" value="offline" />
          </el-select>
        </el-form-item>
        <el-form-item label="SRS节点">
          <el-select v-model="filterForm.streamIpId" placeholder="全部" clearable @change="handleFilter" style="width: 210px">
            <el-option label="全部" value="" />
            <el-option
              v-for="item in streamIpList"
              :key="item.id"
              :value="item.id"
              :label="`${item.ipAddress}${item.remark ? ' (' + item.remark + ')' : ''}`"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="账号状态">
          <el-select v-model="filterForm.banned" placeholder="全部" clearable @change="handleFilter" style="width: 100px">
            <el-option label="全部" value="" />
            <el-option label="正常" :value="0" />
            <el-option label="已封禁" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词">
          <el-input v-model="filterForm.keyword" placeholder="账号/昵称/设备号/备注/所属人" clearable @keyup.enter="handleFilter" style="width: 190px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleFilter">
            <el-icon><Search /></el-icon>
            搜索
          </el-button>
          <el-button @click="resetFilter">
            <el-icon><Refresh /></el-icon>
            重置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <el-card>
      <el-table :data="users" v-loading="loading" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="账号" width="120" />
        <el-table-column prop="nickname" label="昵称" width="100">
          <template #default="{ row }">
            {{ row.nickname || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="在线" width="70">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <el-tag :type="row.online ? 'success' : 'info'" size="small">
                {{ row.online ? '在线' : '离线' }}
              </el-tag>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="登录密码" width="90">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType) || row.userType === 'VIP_CONTROL'">
              <span class="password-text">{{ row.passwordPlain || '-' }}</span>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="管理密码" width="90">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <span class="password-text">{{ row.secondaryPasswordPlain || '-' }}</span>
            </template>
            <!-- PC 账号：这一列显示 PC 二级密码（开着才显示；关掉后库里留着的旧密码不显示）。重置 / 关闭在「操作 → PC设备」 -->
            <template v-else-if="row.userType === 'VIP_CONTROL'">
              <span v-if="row.pcSecondaryEnabled" class="password-text">{{ row.secondaryPasswordPlain || '-' }}</span>
              <span v-else-if="row.pcSecondaryEnabled === false" style="font-size: 12px; color: #909399">未开启</span>
              <span v-else>-</span>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="userType" label="类型" width="110">
          <template #default="{ row }">
            <!-- §56.9 设备端 Android/iOS 按 deviceId 前缀分类（后端 platform 字段），与「未激活清理」同口径 -->
            <!-- §57.6 OTG 专版（android 前缀 + otg 后缀）紫标，与 OTG 码配色一致 -->
            <el-tag v-if="row.platform === 'android_otg'" size="small" color="#7c3aed"
                    style="color: #fff; border: none;">Android-OTG</el-tag>
            <el-tag v-else-if="row.platform === 'android_srt'" size="small" color="#0891b2"
                    style="color: #fff; border: none;">Android-SRT</el-tag>
            <el-tag v-else-if="row.platform === 'android_cs'" size="small" color="#d97706"
                    style="color: #fff; border: none;">Android-cs</el-tag>
            <el-tag v-else-if="row.platform === 'android_jfq'" size="small" color="#0f766e"
                    style="color: #fff; border: none;">Android-jfq</el-tag>
            <el-tag v-else size="small" :type="getUserTypeTagType(row)">
              {{ getUserTypeName(row) }}
            </el-tag>
            <el-tooltip v-if="row.userType === 'VIP_CONTROL' && row.pcOriginalActive"
                        :content="'PC原画质到期 ' + pcOriginalExpireText(row)" placement="top">
              <el-tag size="small" type="danger" effect="plain" style="margin-top: 2px">PC原画质</el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="所属代理" width="100">
          <template #default="{ row }">
            <span v-if="row.agentName" class="agent-name">{{ row.agentName }}</span>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <!-- §138 推流节点分两套：SRS（WebRTC：iOS 老版 / Android 回退）与 SRT（SRT直推：金凤凰 Android / srtapp / iOS 新版，MediaMTX） -->
        <el-table-column label="推流节点" width="175">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <div>
                <span style="color: #909399; font-size: 11px; margin-right: 4px;">SRS</span>
                <el-tag v-if="row.assignedStreamIpId" type="warning" size="small">{{ streamIpLabel(row.assignedStreamIpId) }}</el-tag>
                <span v-else style="color: #909399;">自动</span>
                <span v-if="row.assignedStreamIpId && row.assignedStreamIpExpireAt" class="node-exp" :title="'到期 ' + String(row.assignedStreamIpExpireAt).replace('T', ' ').slice(0, 16)">限时</span>
              </div>
              <div v-if="isSrtDirectUser(row)">
                <span style="color: #909399; font-size: 11px; margin-right: 4px;">SRT</span>
                <el-tag v-if="srtAssignMap[row.username]" type="success" size="small">{{ srtAssignMap[row.username].nodeHost || srtAssignMap[row.username].nodeName }}</el-tag>
                <span v-else style="color: #909399;">自动</span>
                <span v-if="srtAssignMap[row.username]?.expireAt" class="node-exp" :title="expireLabel(srtAssignMap[row.username].expireAt, srtAssignMap[row.username].expired, srtAssignMap[row.username].remainingHours)">限时</span>
              </div>
            </template>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="banned" label="状态" width="70">
          <template #default="{ row }">
            <el-tag :type="row.banned ? 'danger' : 'success'" size="small">
              {{ row.banned ? '封禁' : '正常' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="等级" width="100">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <el-tag :type="getLevelType(row.activationLevel)" size="small">
                {{ getLevelName(row.activationLevel) }}
              </el-tag>
              <!-- §57.4 OTG 开通状态（OTG码开通，与画质等级正交）：有效=紫标，开过但到期=灰标 -->
              <el-tooltip v-if="row.otgActivationExpireAt"
                          :content="'OTG到期: ' + formatDate(row.otgActivationExpireAt)" placement="top">
                <el-tag v-if="row.otgValid" size="small" color="#7c3aed"
                        style="margin-left: 2px; color: #fff; border: none;">OTG</el-tag>
                <el-tag v-else type="info" size="small" style="margin-left: 2px;">OTG过期</el-tag>
              </el-tooltip>
            </template>
            <template v-else-if="row.userType === 'VIP_CONTROL'">
              <el-tag :type="getPcLevelType(row.pcActivationLevel)" size="small">
                {{ row.pcActivationLevelName || '未激活' }}
              </el-tag>
              <el-tag v-if="row.pcActivationExpireAt && !row.pcActivationValid" type="danger" size="small" style="margin-left: 2px;">
                过期
              </el-tag>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="155">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="激活时间" width="155">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              {{ row.activationTime ? formatDate(row.activationTime) : '-' }}
            </template>
            <template v-else-if="row.userType === 'VIP_CONTROL'">
              {{ row.pcActivationTime ? formatDate(row.pcActivationTime) : '-' }}
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="已用时长" width="90">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              {{ calcUsedDays(row) }}
            </template>
            <template v-else-if="row.userType === 'VIP_CONTROL'">
              {{ calcPcUsedDays(row) }}
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="到期时间" width="155">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <span :class="{ 'expired': isExpired(row.activationExpireAt) }">
                {{ row.activationExpireAt ? formatDate(row.activationExpireAt) : '-' }}
              </span>
            </template>
            <template v-else-if="row.userType === 'VIP_CONTROL'">
              <span :class="{ 'expired': isExpired(row.pcActivationExpireAt) }">
                {{ row.pcActivationExpireAt ? formatDate(row.pcActivationExpireAt) : '-' }}
              </span>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="deviceId" label="设备ID" width="120">
          <template #default="{ row }">
            <el-tooltip :content="row.deviceId" placement="top" v-if="row.deviceId">
              <span class="device-id">{{ truncateId(row.deviceId) }}</span>
            </el-tooltip>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="PC设备ID" width="160">
          <template #default="{ row }">
            <template v-if="row.userType === 'VIP_CONTROL'">
              <el-tooltip :content="row.lastPcDeviceId" placement="top" v-if="row.lastPcDeviceId">
                <span class="device-id">{{ truncateId(row.lastPcDeviceId) }}</span>
              </el-tooltip>
              <span v-else>-</span>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <!-- ⭐ §75 芯片密钥：手机端私钥是否真落在硬件安全区（TEE/StrongBox/Secure Enclave）。
             绿色=用上芯片；橙色=降级成软件密钥（防克隆强度不足）；灰色=还没注册/老版本没上报 -->
        <el-table-column label="芯片密钥" width="130" align="center">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <el-tooltip :content="hwKeyTip(row.hwKeyLevel)" placement="top">
                <el-tag :type="hwKeyTagType(row.hwKeyLevel)" size="small">
                  {{ hwKeyLabel(row.hwKeyLevel) }}
                </el-tag>
              </el-tooltip>
              <div v-if="row.hwkeyMode && row.hwkeyMode !== 'follow'" style="margin-top: 2px;">
                <el-tooltip :content="hwkeyModeTip(row)" placement="top">
                  <el-tag :type="hwkeyModeTagType(row)" size="small" effect="dark">{{ hwkeyModeLabel(row) }}</el-tag>
                </el-tooltip>
              </div>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="是否覆盖" width="90">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType)">
              <el-tag :type="row.deviceOverride === 1 ? 'warning' : 'info'" size="small">
                {{ row.deviceOverride === 1 ? '是' : '否' }}
              </el-tag>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="覆盖时间" width="155">
          <template #default="{ row }">
            <template v-if="isDeviceUser(row.userType) && row.deviceOverrideTime">
              {{ formatDate(row.deviceOverrideTime) }}
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginIp" label="最后登录IP" width="230">
          <template #default="{ row }">
            <div v-if="row.lastLoginIp" class="ip-cell">
              <span class="ip-text">{{ row.lastLoginIp }}</span>
              <el-tag 
                v-if="row.ipCarrier" 
                :type="getCarrierTagType(row.ipCarrier)"
                size="small"
                style="margin-left: 5px;"
              >
                {{ row.ipCarrier }}
              </el-tag>
              <!-- §104 手动查询归属地（离线 ip2region，不自动查，点了才查） -->
              <el-button
                v-if="!ipLocations[row.lastLoginIp]"
                link type="primary" size="small"
                :loading="ipLocating[row.lastLoginIp]"
                style="margin-left: 5px;"
                @click="lookupIpLocation(row.lastLoginIp)"
              >查询</el-button>
              <div v-else class="ip-location">{{ ipLocations[row.lastLoginIp] }}</div>
            </div>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginAt" label="最后登录" width="155">
          <template #default="{ row }">
            {{ formatDate(row.lastLoginAt) }}
          </template>
        </el-table-column>
        <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
        </el-table-column>
        <el-table-column label="备注" width="150">
          <template #default="{ row }">
            <el-tooltip :content="row.remark" placement="top" v-if="row.remark">
              <span class="remark-text">{{ row.remark.length > 10 ? row.remark.substring(0, 10) + '...' : row.remark }}</span>
            </el-tooltip>
            <span v-else style="color: #c0c4cc;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right" align="center">
          <template #default="{ row }">
            <el-button size="small" type="primary" @click="openActions(row)">操作</el-button>
          </template>
        </el-table-column>
      </el-table>
      
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="loadUsers"
        @current-change="loadUsers"
      />
    </el-card>

    <!-- §59 移机记录（账本）对话框 -->
    <el-dialog v-model="transferChainVisible" title="移机记录 · 追踪账本" width="720px">
      <div v-loading="transferChainLoading">
        <template v-if="transferChain">
          <!-- 链条起点：谁最初开通 -->
          <el-alert type="success" :closable="false" class="chain-origin">
            <div class="origin-title">链条起点：<b>{{ transferChain.origin?.name || '-' }}</b></div>
            <div class="origin-line">
              开通方式：
              <el-tag v-if="transferChain.origin?.openedByType === 'AGENT'" type="warning" size="small">
                代理开通 · {{ transferChain.origin?.openedByName }}
              </el-tag>
              <el-tag v-else type="info" size="small">总后台开通</el-tag>
              <span class="origin-level" v-if="transferChain.origin?.level != null">
                等级：{{ getLevelName(transferChain.origin.level) }}
              </span>
            </div>
            <div class="origin-line">开通时间：{{ transferChain.origin?.openedAt ? formatDate(transferChain.origin.openedAt) : '（无激活记录）' }}</div>
            <div class="origin-line" v-if="transferChain.origin?.activationCode">激活码：{{ transferChain.origin.activationCode }}</div>
          </el-alert>

          <!-- 移机链条 timeline -->
          <el-empty v-if="!transferChain.hops || transferChain.hops.length === 0" description="该账号暂无移机记录（未参与过任何移机）" />
          <el-timeline v-else class="chain-timeline">
            <el-timeline-item
              v-for="hop in transferChain.hops"
              :key="hop.seq"
              :timestamp="formatDate(hop.createdAt)"
              placement="top"
              :type="hop.isTarget ? 'primary' : 'info'"
            >
              <div class="hop-main">
                <span class="hop-from">{{ hop.fromName }}</span>
                <el-icon class="hop-arrow"><Right /></el-icon>
                <span class="hop-to">{{ hop.toName }}</span>
              </div>
              <div class="hop-sub">
                操作人：
                <el-tag :type="hop.operatorType === 'ADMIN' ? 'info' : 'warning'" size="small">
                  {{ hop.operatorType === 'ADMIN' ? '总后台' : '代理' }}
                </el-tag>
                {{ hop.operatorName || '-' }}
                <span class="hop-fromagent">｜转出方所属代理：{{ hop.fromAgentName }}</span>
              </div>
              <div class="hop-sub" v-if="hop.ownerRemark">账号所属人：{{ hop.ownerRemark }}</div>
              <div class="hop-sub" v-if="hop.transferCode">移机码：{{ hop.transferCode }}<span v-if="hop.ipAddress">｜IP：{{ hop.ipAddress }}</span></div>
            </el-timeline-item>
          </el-timeline>
        </template>
      </div>
      <template #footer>
        <el-button @click="transferChainVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 12-06 用户归属转让对话框（只有总后台有）-->
    <el-dialog v-model="transferAgentVisible" title="转让归属代理" width="480px">
      <div v-loading="transferAgentLoading">
        <el-form label-width="90px">
          <el-form-item label="用户">
            <span>{{ transferAgentRow?.username }}<span v-if="transferAgentRow?.nickname">（{{ transferAgentRow.nickname }}）</span></span>
          </el-form-item>
          <el-form-item label="当前归属">
            <el-tag :type="transferAgentCurrent?.agentId ? 'warning' : 'info'" size="small">
              {{ transferAgentCurrent?.agentName || '-' }}
            </el-tag>
            <span v-if="transferAgentCurrent?.overridden" class="form-tip" style="margin-left:8px;color:#909399;font-size:12px;">（已转让过）</span>
          </el-form-item>
          <el-form-item label="转让给">
            <el-select v-model="transferAgentForm.targetAgentId" filterable placeholder="选择目标代理" style="width:100%">
              <el-option
                v-for="a in transferTargetAgents"
                :key="a.id"
                :label="`${a.nickname || a.username}（${a.username}${a.type ? ' · ' + a.type : ''}）`"
                :value="a.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="transferAgentForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="选填，记入转让历史" />
          </el-form-item>
        </el-form>
        <el-alert type="info" :closable="false" show-icon>
          只改归属代理（名下归属、流量/原画质的「名下」统计跟着走），不动设备、等级、到期、流量余额。转让后该用户出现在新代理名下。
        </el-alert>
      </div>
      <template #footer>
        <el-button @click="transferAgentVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferAgentSubmitting" @click="submitTransferAgent">确定转让</el-button>
      </template>
    </el-dialog>

    <!-- 12-06 转让历史对话框 -->
    <el-dialog v-model="transferHistVisible" :title="`转让历史 · ${transferHistUser}`" width="680px">
      <div v-loading="transferHistLoading">
        <el-empty v-if="!transferHistList.length" description="该用户暂无转让记录" />
        <el-timeline v-else>
          <el-timeline-item
            v-for="h in transferHistList"
            :key="h.id"
            :timestamp="formatDate(h.createdAt)"
            placement="top"
            type="primary"
          >
            <div class="hop-main">
              <span class="hop-from">{{ h.fromAgentName }}</span>
              <el-icon class="hop-arrow"><Right /></el-icon>
              <span class="hop-to">{{ h.toAgentName }}</span>
            </div>
            <div class="hop-sub">
              操作人：<el-tag type="info" size="small">总后台</el-tag> {{ h.adminName || '-' }}
              <span v-if="h.ipAddress">｜IP：{{ h.ipAddress }}</span>
            </div>
            <div class="hop-sub" v-if="h.remark">备注：{{ h.remark }}</div>
          </el-timeline-item>
        </el-timeline>
      </div>
      <template #footer>
        <el-button @click="transferHistVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 12-06 操作大弹框：操作项太多，下拉放不下，改成分组平铺的大弹框 -->
    <el-dialog v-model="actionsVisible" :title="actionsTitle" width="620px" class="actions-dialog" append-to-body>
      <div v-if="actionsRow" class="act-wrap">
        <!-- 会员 / 设备（设备端账号）-->
        <template v-if="isDeviceUser(actionsRow.userType)">
          <div class="act-group-title">会员 / 设备</div>
          <div class="act-grid">
            <el-button v-if="['android','android_otg','android_srt','android_cs','android_jfq'].includes(actionsRow.platform)" @click="runAction('viewModel')"><el-icon><Cellphone /></el-icon>查看机型</el-button>
            <el-button @click="runAction('changeLevel')"><el-icon><Trophy /></el-icon>改等级</el-button>
            <el-button @click="runAction('changeExpire')"><el-icon><Timer /></el-icon>改到期</el-button>
            <el-button @click="runAction('transferChain')"><el-icon><Sort /></el-icon>移机记录</el-button>
            <el-button @click="runAction('streamIp')"><el-icon><Position /></el-icon>推流节点</el-button>
            <el-button v-if="actionsRow.platform !== 'android_otg' && actionsRow.platform !== 'android_srt'" @click="runAction('publishMode')"><el-icon><Switch /></el-icon>推流方式</el-button>
            <el-button @click="runAction('videoCodec')"><el-icon><VideoCamera /></el-icon>设置默认格式</el-button>
            <el-button @click="runAction('resetDeviceOverride')"><el-icon><Refresh /></el-icon>重置设备覆盖</el-button>
            <el-button @click="runAction('hwkeyMode')"><el-icon><Key /></el-icon>芯片验证</el-button>
            <el-button @click="runAction('resetHwkey')"><el-icon><RefreshLeft /></el-icon>重置芯片</el-button>
            <el-button @click="runAction('exitApp')"><el-icon><SwitchButton /></el-icon>退出程序</el-button>
          </div>
        </template>

        <!-- PC 控制端 -->
        <template v-else-if="actionsRow.userType === 'VIP_CONTROL'">
          <div class="act-group-title">PC 控制端</div>
          <div class="act-grid">
            <el-button @click="runAction('pcDevices')"><el-icon><Monitor /></el-icon>PC设备</el-button>
            <el-button v-if="!/^(pc_|zjc_)/i.test(actionsRow.username || '')" @click="runAction('pcRename')"><el-icon><EditPen /></el-icon>修改账号 / 昵称</el-button>
            <el-button @click="runAction('changePcLevel')"><el-icon><Trophy /></el-icon>改PC等级</el-button>
            <el-button @click="runAction('changePcExpire')"><el-icon><Timer /></el-icon>改PC到期</el-button>
            <el-button @click="runAction('pcOriginalOpen')"><el-icon><Trophy /></el-icon>{{ actionsRow.pcOriginalActive ? '续期 PC原画质' : '开通 PC原画质' }}</el-button>
            <el-button v-if="actionsRow.pcOriginalActive" @click="runAction('pcOriginalCancel')"><el-icon><Timer /></el-icon>取消 PC原画质</el-button>
          </div>
        </template>

        <!-- 通用 -->
        <div class="act-group-title">通用</div>
        <div class="act-grid">
          <el-button @click="runAction('binding')"><el-icon><Connection /></el-icon>绑定</el-button>
          <el-button @click="runAction('transferAgent')"><el-icon><Switch /></el-icon>转让</el-button>
          <el-button @click="runAction('transferAgentHistory')"><el-icon><Tickets /></el-icon>转让历史</el-button>
          <el-button @click="runAction('resetPassword')"><el-icon><Key /></el-icon>重置密码</el-button>
          <el-button @click="runAction('unlockLogin')"><el-icon><Unlock /></el-icon>解除锁定</el-button>
          <el-button @click="runAction('remark')"><el-icon><EditPen /></el-icon>备注</el-button>
        </div>

        <!-- 危险操作 -->
        <div class="act-group-title act-danger-title">危险操作</div>
        <div class="act-grid">
          <el-button :type="actionsRow.banned ? 'warning' : 'default'" @click="runAction(actionsRow.banned ? 'unban' : 'ban')"><el-icon><Lock /></el-icon>{{ actionsRow.banned ? '解封' : '封禁' }}</el-button>
          <el-button type="danger" plain v-if="isDeviceUser(actionsRow.userType)" @click="runAction('delete')"><el-icon><Delete /></el-icon>删除</el-button>
          <el-button type="danger" plain v-else-if="actionsRow.userType === 'VIP_CONTROL'" @click="runAction('deletePc')"><el-icon><Delete /></el-icon>删除</el-button>
        </div>
      </div>
      <template #footer>
        <el-button @click="actionsVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改等级对话框 -->
    <el-dialog v-model="changeLevelVisible" title="修改会员等级" width="400px">
      <el-form :model="changeLevelForm" label-width="80px">
        <el-form-item label="当前用户">
          <span>{{ currentUser?.username }}</span>
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="getLevelType(currentUser?.activationLevel)">
            {{ getLevelName(currentUser?.activationLevel) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="新等级">
          <el-select v-model="changeLevelForm.level" style="width: 100%">
            <el-option :value="0" label="试用会员" />
            <el-option :value="1" label="高清会员" />
            <el-option :value="2" label="超清会员" />
            <el-option :value="3" label="超高清会员" />
            <el-option :value="4" label="超高帧会员" />
            <el-option :value="5" :label="LEVEL_NAMES[5] + '会员'" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changeLevelForm.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="success" :closable="false">
          管理员修改等级<strong>不需要</strong>激活码
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="changeLevelVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangeLevel" :loading="changing">确认修改</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改到期时间对话框 -->
    <el-dialog v-model="changeExpireVisible" title="修改到期时间" width="400px">
      <el-form :model="changeExpireForm" label-width="100px">
        <el-form-item label="当前用户">
          <span>{{ currentUser?.username }}</span>
        </el-form-item>
        <el-form-item label="当前到期时间">
          <span>{{ formatDate(currentUser?.activationExpireAt) }}</span>
        </el-form-item>
        <el-form-item label="新到期时间">
          <el-date-picker
            v-model="changeExpireForm.expireAt"
            type="datetime"
            placeholder="选择日期时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changeExpireForm.remark" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="changeExpireVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangeExpire" :loading="changing">确认修改</el-button>
      </template>
    </el-dialog>
    
    <!-- 封禁对话框 -->
    <el-dialog v-model="banDialogVisible" title="封禁用户" width="400px">
      <el-form :model="banForm" label-width="80px">
        <el-form-item label="用户名">
          <span>{{ currentUser?.username }}</span>
        </el-form-item>
        <el-form-item label="封禁原因">
          <el-input 
            v-model="banForm.reason" 
            type="textarea" 
            :rows="3"
            placeholder="请输入封禁原因（可选）" 
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="banDialogVisible = false">取消</el-button>
        <el-button type="danger" @click="confirmBan" :loading="banning">确认封禁</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改PC账号等级对话框（按账号管理） -->
    <el-dialog v-model="changePcLevelVisible" title="修改PC账号等级" width="450px">
      <el-form :model="changePcLevelForm" label-width="110px">
        <el-form-item label="PC账号">
          <span>{{ changePcLevelForm.username }}</span>
        </el-form-item>
        <el-form-item label="新等级">
          <el-select v-model="changePcLevelForm.level" style="width: 100%">
            <el-option :value="1" label="豪华版（永久有效）" />
            <el-option :value="2" label="至尊版（有到期时间）" />
          </el-select>
        </el-form-item>
        <el-form-item label="时长(月)" v-if="changePcLevelForm.level === 2">
          <el-input-number v-model="changePcLevelForm.durationMonths" :min="1" :max="120" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changePcLevelForm.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="info" :closable="false">
          <p>PC端等级按<strong>账号</strong>管理，同一账号在任意设备登录都享受该等级</p>
          <p>豪华版（1）永久有效；至尊版（2）有到期时间，到期后自动降为豪华版</p>
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="changePcLevelVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangePcLevel" :loading="changingPc">确认修改</el-button>
      </template>
    </el-dialog>

    <!-- 修改PC账号到期时间对话框（按账号管理） -->
    <el-dialog v-model="changePcExpireVisible" title="修改PC账号到期时间" width="450px">
      <el-form :model="changePcExpireForm" label-width="110px">
        <el-form-item label="PC账号">
          <span>{{ changePcExpireForm.username }}</span>
        </el-form-item>
        <el-form-item label="新到期时间">
          <el-date-picker
            v-model="changePcExpireForm.expireAt"
            type="datetime"
            placeholder="选择日期时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="changePcExpireForm.remark" placeholder="可选" />
        </el-form-item>
        <el-alert type="info" :closable="false">
          修改到期时间会自动将账号等级设为至尊版
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="changePcExpireVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangePcExpire" :loading="changingPc">确认修改</el-button>
      </template>
    </el-dialog>
    
    <PcRenameDialog ref="pcRenameRef" :submit-fn="renamePcAccount" @done="loadUsers" />

    <!-- 账号单独的芯片验证开关（优先于系统配置的总开关 device.hwkey.required） -->
    <el-dialog v-model="hwkeyDialogVisible" title="芯片验证" width="460px">
      <el-form label-width="80px">
        <el-form-item label="用户">
          <span>{{ currentUser?.username }} {{ currentUser?.nickname ? '(' + currentUser.nickname + ')' : '' }}</span>
        </el-form-item>
        <el-form-item label="芯片密钥">
          <el-tag :type="hwKeyTagType(currentUser?.hwKeyLevel)" size="small">{{ hwKeyLabel(currentUser?.hwKeyLevel) }}</el-tag>
        </el-form-item>
        <el-form-item label="设置">
          <el-radio-group v-model="hwkeyForm.mode">
            <el-radio label="follow">跟随总开关</el-radio>
            <el-radio label="on">强制开启</el-radio>
            <el-radio label="off">强制关闭</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-alert v-if="hwkeyForm.mode === 'on' && (!currentUser?.hwKeyLevel || currentUser?.hwKeyLevel === 'none')"
                  type="warning" :closable="false" show-icon
                  title="这个号还没登记芯片公钥：开启后下一次带芯片签名的登录会被认领为本机，请确认是客户本人先登录" />
        <el-alert v-else-if="hwkeyForm.mode === 'on'" type="info" :closable="false" show-icon
                  title="开启后：没有芯片签名、或签名对不上已登记公钥的登录一律拒绝（换机 / 重装需先「重置芯片密钥」）" />
        <el-alert v-else-if="hwkeyForm.mode === 'off'" type="info" :closable="false" show-icon
                  title="强制关闭：即使总开关开启，这个号也不校验芯片签名" />
      </el-form>
      <template #footer>
        <el-button @click="hwkeyDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSetHwkeyMode" :loading="settingHwkey">保存</el-button>
      </template>
    </el-dialog>

    <!-- 备注对话框 -->
    <el-dialog v-model="remarkDialogVisible" title="设置备注" width="460px">
      <el-form :model="remarkForm" label-width="90px">
        <el-form-item label="用户">
          <span>{{ currentUser?.username }} {{ currentUser?.nickname ? '(' + currentUser.nickname + ')' : '' }}</span>
        </el-form-item>
        <el-form-item label="所属人备注" v-if="currentUser?.platform !== 'pc'">
          <el-input v-model="remarkForm.ownerRemark" maxlength="200" show-word-limit placeholder="会员是谁的，例如：张三" />
          <div class="form-tip">账号所属人备注：记会员归谁，移机时跟着会员走。下面的「备注」记账号现在谁在用，不跟着走。</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input 
            v-model="remarkForm.remark" 
            type="textarea" 
            :rows="4"
            placeholder="请输入备注内容（最多500字）"
            maxlength="500"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="remarkDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSetRemark" :loading="settingRemark">保存</el-button>
      </template>
    </el-dialog>
    
    <!-- 绑定关系对话框 -->
    <el-dialog v-model="bindingDialogVisible" :title="bindingDialogTitle" width="850px">
      <el-table :data="bindingList" v-loading="bindingLoading" stripe max-height="420">
        <template v-if="bindingDirection === 'pc_to_ios'">
          <el-table-column prop="username" label="iOS/Android账号" min-width="130" />
          <el-table-column prop="nickname" label="昵称" min-width="90">
            <template #default="{ row }">{{ row.nickname || '-' }}</template>
          </el-table-column>
          <el-table-column label="在线" min-width="70" align="center">
            <template #default="{ row }">
              <el-tag :type="row.online ? 'success' : 'info'" size="small">{{ row.online ? '在线' : '离线' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="deviceId" label="设备ID" min-width="150" show-overflow-tooltip />
          <el-table-column label="等级" min-width="80">
            <template #default="{ row }">
              <el-tag :type="getLevelType(row.activationLevel)" size="small">{{ row.activationLevelName || '试用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="绑定备注" min-width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ row.remark || '-' }}</template>
          </el-table-column>
          <el-table-column prop="bindTime" label="绑定时间" min-width="155">
            <template #default="{ row }">{{ formatDate(row.bindTime) }}</template>
          </el-table-column>
        </template>
        <template v-else>
          <el-table-column prop="username" label="PC账号" min-width="130" />
          <el-table-column prop="deviceId" label="PC设备ID" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.deviceId" class="device-id">{{ row.deviceId }}</span>
              <span v-else style="color: #c0c4cc;">-</span>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="110" show-overflow-tooltip>
            <template #default="{ row }">{{ row.remark || '-' }}</template>
          </el-table-column>
          <el-table-column label="PC等级" min-width="90">
            <template #default="{ row }">
              <el-tag :type="getPcLevelType(row.pcActivationLevel)" size="small">{{ row.pcActivationLevelName || '未激活' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="bindTime" label="绑定时间" min-width="155">
            <template #default="{ row }">{{ formatDate(row.bindTime) }}</template>
          </el-table-column>
        </template>
      </el-table>
      <el-empty
        v-if="!bindingLoading && bindingList.length === 0"
        :description="bindingDirection === 'pc_to_ios'
          ? '该 PC 账号暂未绑定任何 iOS / 安卓设备'
          : '该账号暂未绑定任何 PC 控制端（此账号从未与 PC 建立过绑定关系）'"
        :image-size="80"
      />

      <template #footer>
        <el-button @click="bindingDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 切换推流IP对话框 -->
    <el-dialog v-model="streamIpDialogVisible" title="设置推流节点" width="560px">
      <el-form :model="streamIpForm" label-width="110px">
        <el-form-item label="用户名">
          <span>{{ currentUser?.username }}</span>
        </el-form-item>
        <el-divider content-position="left">SRS 节点（WebRTC：iOS / Android 老链路·回退）</el-divider>
        <el-form-item label="当前状态">
          <el-tag v-if="streamIpForm.currentMatchType === 'ASSIGNED'" type="warning">
            指定: {{ streamIpForm.currentIp }}
          </el-tag>
          <el-tag v-else type="info">自动匹配</el-tag>
        </el-form-item>
        <el-form-item label="SRS节点">
          <el-select v-model="streamIpForm.streamIpId" style="width: 100%" placeholder="选择 SRS 节点" clearable>
            <el-option :value="null" label="🔄 自动（沿用上次节点，否则按优先级 + 未满）" />
            <el-option 
              v-for="item in streamIpList" 
              :key="item.id" 
              :value="item.id"
              :label="`${item.ipAddress} - ${getCarrierLabel(item.carrierType)}${item.remark ? ' (' + item.remark + ')' : ''}`"
              :disabled="!item.enabled"
            />
          </el-select>
        </el-form-item>
        <el-form-item v-if="streamIpForm.streamIpId" label="SRS到期">
          <NodeExpireInput v-model="streamIpForm.srsHours" :member-hours="streamIpForm.memberHours" />
        </el-form-item>
        <el-alert type="info" :closable="false" style="margin-top: 4px;">
          <div>指定：节点启用且未满就用它，满了转自动。</div>
          <div>自动：先沿用该账号上次分到的节点（仍启用），否则按优先级（数字小优先）选未满的；全满用默认节点。节点列表在「SRS节点管理」。</div>
        </el-alert>
        <template v-if="currentUser && isSrtDirectUser(currentUser)">
          <el-divider content-position="left">SRT 节点（SRT直推：金凤凰 Android / srtapp / iOS 新版，MediaMTX）</el-divider>
          <el-form-item label="SRT节点">
            <el-select v-model="streamIpForm.srtNodeId" style="width: 100%" placeholder="自动（按优先级）" clearable>
              <el-option :value="null" label="🔄 自动（按优先级 + 未满）" />
              <el-option
                v-for="n in srtNodeList"
                :key="n.id"
                :value="n.id"
                :label="`${n.name}（${n.host}:${n.port}）${n.enabled ? '' : ' [已停用]'}`"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="streamIpForm.srtNodeId" label="SRT到期">
            <NodeExpireInput v-model="streamIpForm.srtHours" :member-hours="streamIpForm.memberHours" />
          </el-form-item>
          <el-alert type="success" :closable="false">
            <div>两套节点互相独立：SRT 节点只要装 MediaMTX，SRS 节点只要装 SRS，不需要每台都装两样。</div>
            <div>SRT 节点在「SRT管理 → 节点管理」维护；指定后该账号<b>下次登录</b>生效。</div>
            <div>SRS / SRT 分开到期，按小时（0 = 不到期），到期后回到自动分配；「按会员到期」= 账号当前等级到期时间换算成小时。</div>
          </el-alert>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="streamIpDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSetStreamIp" :loading="settingStreamIp">确定</el-button>
      </template>
    </el-dialog>

    <!-- §56.27 设置默认格式（单独设备视频编码覆盖，登录时下发） -->
    <el-dialog v-model="videoCodecDialogVisible" title="设置默认格式（视频编码）" width="480px">
      <el-form label-width="100px" v-loading="videoCodecLoading">
        <el-form-item label="设备账号">
          <span>{{ videoCodecForm.username }}</span>
        </el-form-item>
        <el-form-item label="视频编码">
          <el-radio-group v-model="videoCodecForm.codec">
            <el-radio-button label="">跟随系统默认（{{ videoCodecForm.systemDefault.toUpperCase() }}）</el-radio-button>
            <el-radio-button label="h264">H264</el-radio-button>
            <el-radio-button label="h265">H265</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-alert type="info" :closable="false">
          <div>单独设置优先于系统默认（系统默认在「系统配置」页维护）；该设备下次登录时生效。设备无 H265 硬编时客户端自动回退 H264。</div>
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="videoCodecDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveVideoCodecForUser" :loading="videoCodecSaving">保存</el-button>
      </template>
    </el-dialog>

    <!-- PC 账号登录过的电脑：增删 / 备注 / 在线 / 正在看 / 屏蔽（PC 端列表不显示）/ 禁止登录 + 二级密码 -->
    <el-dialog v-model="pcDev.visible" :title="`PC设备 — ${pcDev.nickname || pcDev.username}`" width="1080px">
      <div v-loading="pcDev.loading">
        <div class="pcdev-bar">
          <span>
            {{ pcDev.secondaryName }}：
            <el-tag v-if="pcDev.secondaryEnabled" type="success" size="small">已开启</el-tag>
            <el-tag v-else type="info" size="small">未开启</el-tag>
            <span v-if="pcDev.secondaryEnabled" class="pcdev-pw">当前：{{ pcDev.secondaryPlain || '-' }}</span>
          </span>
          <span>
            <el-button v-if="pcDev.secondaryEnabled" size="small" @click="pcSecondary('reset')">重置为 {{ pcDev.secondaryDefault }}</el-button>
            <el-button v-if="pcDev.secondaryEnabled" size="small" type="warning" @click="pcSecondary('disable')">关闭{{ pcDev.secondaryName }}</el-button>
          </span>
          <span class="pcdev-count">电脑 {{ pcDev.devices.length }} / {{ pcDev.maxDevices }} 台</span>
          <el-button size="small" @click="loadPcDevices">刷新</el-button>
        </div>
        <div class="pcdev-add">
          <el-input v-model="pcDev.addId" placeholder="PC 设备号，如 PC_B4CCFEAA25BE2674" style="width: 300px" clearable />
          <el-input v-model="pcDev.addRemark" placeholder="备注（可空）" style="width: 220px" clearable />
          <el-button type="primary" size="default" @click="pcAddDevice">添加电脑</el-button>
          <span class="form-tip">总后台添加的电脑算已登录过，开了{{ pcDev.secondaryName }}也不用输</span>
        </div>
        <el-table :data="pcDev.devices" size="small" stripe max-height="460">
          <el-table-column prop="pcDeviceId" label="PC 设备号" min-width="190" />
          <el-table-column label="备注" min-width="140">
            <template #default="{ row }">
              <span>{{ row.remark || '-' }}</span>
              <el-button link type="primary" size="small" @click="pcEditRemark(row)">改</el-button>
            </template>
          </el-table-column>
          <el-table-column label="在线" width="70">
            <template #default="{ row }">
              <el-tag :type="row.online ? 'success' : 'info'" size="small">{{ row.online ? '在线' : '离线' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="正在看" min-width="150">
            <template #default="{ row }">
              <span v-if="row.online && row.watchingUsername">{{ row.watchingNickname || row.watchingUsername }}<span class="pcdev-sub"> ({{ row.watchingUsername }})</span></span>
              <span v-else class="pcdev-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="最后登录" width="150">
            <template #default="{ row }">{{ fmtPcTime(row.lastLoginAt) }}<div class="pcdev-sub">{{ row.lastIp || '' }}</div></template>
          </el-table-column>
          <el-table-column label="来源" width="80">
            <template #default="{ row }">{{ ({ login: '登录', admin: '后台添加', migrate: '原有' })[row.source] || row.source || '-' }}</template>
          </el-table-column>
          <el-table-column label="屏蔽" width="70">
            <template #default="{ row }">
              <el-switch :model-value="row.hidden" size="small" @change="v => pcToggle(row, 'hidden', v)" />
            </template>
          </el-table-column>
          <el-table-column label="禁止登录" width="85">
            <template #default="{ row }">
              <el-switch :model-value="row.banned" size="small" active-color="#f56c6c" @change="v => pcToggle(row, 'banned', v)" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="70" fixed="right">
            <template #default="{ row }">
              <el-button link type="danger" size="small" @click="pcRemoveDevice(row)">移除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="form-tip" style="margin-top: 8px">屏蔽 = PC 端「设备列表」里不显示这台电脑（照常能登录）；禁止登录 = 这台电脑不能再登录这个账号；移除 = 这台电脑下次登录按新电脑处理（占名额、开了{{ pcDev.secondaryName }}要输）。</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import NodeExpireInput from '@/components/NodeExpireInput.vue'
import { expireLabel, initHours } from '@/utils/nodeExpire'
import { ref, reactive, computed, onMounted } from 'vue'
import { getUsers, getAgents, toggleBan, changeMemberLevel, changeMemberExpire, resetMemberPassword, setHwkeyMode, clearDeviceKey, unlockLogin, exitDeviceApp, getStreamIpList, getUserStreamIp, setUserStreamIp, deleteIosUser, changePcUserLevel, changePcUserExpire, deletePcUser, setUserOwnerRemark, setUserRemark, getUserBindings, resetDeviceOverride, getSystemConfigs, setSystemConfig, setUserOtg, getUserTransferChain, queryIpLocation, getPcCodeConfig, getSrtNodes, getSrtAssignments, setSrtAssignment, openPcOriginal, cancelPcOriginal, getPcOriginalConfig, getPcAccountDevices, addPcDevice, updatePcDevice, removePcDevice, pcSecondaryAction, pushPublishMode, renamePcAccount, getMemberOwnerAgent, transferMemberAgent, getMemberAgentTransferHistory } from '@/api/admin'
import PcRenameDialog from '@/components/PcRenameDialog.vue'
import { ElMessage, ElMessageBox } from 'element-plus'

const loading = ref(false)
const users = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

// 统计数据
const stats = reactive({
  total: 0,
  ios: 0,
  android: 0,
  control: 0,
  banned: 0
})

// 代理列表
const agentList = ref([])

// 筛选条件
const filterForm = reactive({
  agentId: '',   // 所属代理
  agentType: '', // 代理类型
  userType: '',
  filter: '',  // iOS筛选
  onlineStatus: '',  // 在线状态筛选
  streamIpId: '',    // 链路节点（指定推流节点 id）
  banned: '',
  keyword: ''
})

const changeLevelVisible = ref(false)
const changeExpireVisible = ref(false)
const banDialogVisible = ref(false)
const changing = ref(false)
const banning = ref(false)
const currentUser = ref(null)

const changeLevelForm = reactive({ level: 0, remark: '' })
const changeExpireForm = reactive({ expireAt: null, remark: '' })
const banForm = reactive({ reason: '' })

// PC设备等级修改相关（新逻辑：按设备管理）
const changePcLevelVisible = ref(false)
const changePcExpireVisible = ref(false)
const changingPc = ref(false)
const changePcLevelForm = reactive({ userId: null, username: '', level: 1, durationMonths: 12, remark: '' })
const changePcExpireForm = reactive({ userId: null, username: '', expireAt: null, remark: '' })

// 推流IP相关
const streamIpDialogVisible = ref(false)
const settingStreamIp = ref(false)
const streamIpList = ref([])
// §138 SRT直推节点（与 SRS 节点是两套池子，互不影响）
const srtNodeList = ref([])
const srtAssignMap = reactive({})   // username → { nodeId, nodeName, nodeHost, nodeEnabled }
const streamIpForm = reactive({
  srtNodeId: null,
  srtNodeIdOrig: null,
  // 到期小时（0 = 不到期）；*Orig = 打开时的值，节点没换、小时没改就不传，后端保持原到期
  srsHours: 0,
  srsHoursOrig: 0,
  streamIpIdOrig: null,
  srtHours: 0,
  srtHoursOrig: 0,
  memberHours: 0,
  streamIpId: null,
  currentMatchType: 'AUTO',
  currentIp: ''
})

// 备注相关
const remarkDialogVisible = ref(false)
const settingRemark = ref(false)
const remarkForm = reactive({
  ownerRemark: '',
  remark: ''
})

// 绑定关系相关
const bindingDialogVisible = ref(false)
const bindingLoading = ref(false)
const bindingDirection = ref('pc_to_ios')
const bindingDialogTitle = ref('绑定关系')
const bindingList = ref([])

// ========== §59 移机记录（账本）==========
const transferChainVisible = ref(false)
const transferChainLoading = ref(false)
const transferChain = ref(null)

const showTransferChainDialog = async (row) => {
  transferChain.value = null
  transferChainVisible.value = true
  transferChainLoading.value = true
  try {
    transferChain.value = await getUserTransferChain(row.id)
  } catch (e) {
    console.error(e)
    ElMessage.error(e.message || '加载移机记录失败')
    transferChainVisible.value = false
  } finally {
    transferChainLoading.value = false
  }
}

// ========== 12-06 用户归属转让（只有总后台有）==========
const transferAgentVisible = ref(false)
const transferAgentLoading = ref(false)
const transferAgentSubmitting = ref(false)
const transferAgentRow = ref(null)
const transferAgentCurrent = ref(null)   // { agentId, agentName, overridden }
const transferAgentForm = reactive({ targetAgentId: null, remark: '' })

const showTransferAgentDialog = async (row) => {
  transferAgentRow.value = row
  transferAgentCurrent.value = null
  transferAgentForm.targetAgentId = null
  transferAgentForm.remark = ''
  transferAgentVisible.value = true
  transferAgentLoading.value = true
  try {
    if (!agentList.value.length) await loadAgentList()
    transferAgentCurrent.value = await getMemberOwnerAgent(row.id)
  } catch (e) {
    ElMessage.error(e.message || '加载当前归属失败')
    transferAgentVisible.value = false
  } finally {
    transferAgentLoading.value = false
  }
}

// 可选的目标代理：排除当前归属代理
const transferTargetAgents = computed(() => {
  const curId = transferAgentCurrent.value?.agentId
  return agentList.value.filter(a => a.id !== curId)
})

const submitTransferAgent = async () => {
  if (!transferAgentForm.targetAgentId) {
    ElMessage.warning('请选择目标代理')
    return
  }
  transferAgentSubmitting.value = true
  try {
    const res = await transferMemberAgent(transferAgentRow.value.id, {
      targetAgentId: transferAgentForm.targetAgentId,
      remark: transferAgentForm.remark?.trim() || ''
    })
    ElMessage.success(res.message || '转让成功')
    transferAgentVisible.value = false
    loadUsers()
  } catch (e) {
    ElMessage.error(e.message || '转让失败')
  } finally {
    transferAgentSubmitting.value = false
  }
}

// 转让历史
const transferHistVisible = ref(false)
const transferHistLoading = ref(false)
const transferHistList = ref([])
const transferHistUser = ref('')

const showTransferAgentHistoryDialog = async (row) => {
  transferHistUser.value = row.username
  transferHistList.value = []
  transferHistVisible.value = true
  transferHistLoading.value = true
  try {
    transferHistList.value = await getMemberAgentTransferHistory(row.id)
  } catch (e) {
    ElMessage.error(e.message || '加载转让历史失败')
    transferHistVisible.value = false
  } finally {
    transferHistLoading.value = false
  }
}

// dangerouslyUseHTMLString 里拼用户输入前必须转义（攻击者建过 PC_<script>… 这种用户名）
const escapeHtml = (s) => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))

// 下发推流方式（一次性）：手机退回登录页，按所选方式自动重新登录；以后手动登录按哪个按钮走哪种
const handlePublishMode = async (row) => {
  let mode
  try {
    await ElMessageBox.confirm(
      `下发后「${escapeHtml(row.username)}」的手机会退回登录页，按所选方式自动重新登录（一次性；手机要在线、新版 App）。<br>` +
      'SRT：画质好，要求网络好；省流模式(SRS)：画质稳定，网络要求极低。',
      '下发推流方式',
      { distinguishCancelAndClose: true, dangerouslyUseHTMLString: true, confirmButtonText: 'SRT', cancelButtonText: '省流模式(SRS)' })
    mode = 'srt'
  } catch (action) {
    if (action !== 'cancel') return
    mode = 'srs'
  }
  const res = await pushPublishMode(row.username, mode)
  ElMessage.success(res.message || '已下发')
}

// 操作大弹框：操作项太多，下拉放不下，点「操作」弹大弹框分组平铺
const actionsVisible = ref(false)
const actionsRow = ref(null)
const actionsTitle = computed(() => {
  const r = actionsRow.value
  if (!r) return '操作'
  return `操作 · ${r.username || ''}${r.nickname ? '（' + r.nickname + '）' : ''}`
})
const openActions = (row) => {
  actionsRow.value = row
  actionsVisible.value = true
}
// 点弹框里的按钮：先关弹框再执行原命令（复用 handleCommand）
const runAction = (command) => {
  const row = actionsRow.value
  actionsVisible.value = false
  handleCommand(command, row)
}

const handleCommand = (command, row) => {
  switch (command) {
    case 'binding': showBindingDialog(row); break
    case 'viewModel': showDeviceModel(row); break
    case 'otg': handleOtg(row); break
    case 'changeLevel': showChangeLevelDialog(row); break
    case 'changeExpire': showChangeExpireDialog(row); break
    case 'transferChain': showTransferChainDialog(row); break
    case 'streamIp': showStreamIpDialog(row); break
    case 'publishMode': handlePublishMode(row); break
    case 'videoCodec': showVideoCodecDialog(row); break
    case 'resetDeviceOverride': handleResetDeviceOverride(row); break
    case 'hwkeyMode': showHwkeyDialog(row); break
    case 'resetHwkey': handleResetHwkey(row); break
    case 'exitApp': handleExitApp(row); break
    case 'changePcLevel': showChangePcLevelDialog(row); break
    case 'changePcExpire': showChangePcExpireDialog(row); break
    case 'pcDevices': openPcDevices(row); break
    case 'pcRename': pcRenameRef.value?.open(row); break
    case 'pcOriginalOpen': handlePcOriginalOpen(row); break
    case 'pcOriginalCancel': handlePcOriginalCancel(row); break
    case 'transferAgent': showTransferAgentDialog(row); break
    case 'transferAgentHistory': showTransferAgentHistoryDialog(row); break
    case 'resetPassword': handleResetPassword(row); break
    case 'unlockLogin': handleUnlockLogin(row); break
    case 'remark': showRemarkDialog(row); break
    case 'ban': handleToggleBan(row); break
    case 'unban': handleToggleBan(row); break
    case 'delete': handleDeleteUser(row); break
    case 'deletePc': handleDeletePcUser(row); break
  }
}

// ========== PC设备（PC 账号登录过的电脑 + 二级密码）==========
const pcDev = reactive({
  visible: false, loading: false, userId: null, username: '', nickname: '',
  secondaryEnabled: false, secondaryPlain: '', secondaryName: '二级密码', secondaryDefault: '888888',
  maxDevices: 10, devices: [], addId: '', addRemark: ''
})
const fmtPcTime = (t) => t ? String(t).replace('T', ' ').slice(0, 16) : '-'

const loadPcDevices = async () => {
  pcDev.loading = true
  try {
    const res = await getPcAccountDevices(pcDev.userId)
    pcDev.secondaryEnabled = !!res.secondaryEnabled
    pcDev.secondaryPlain = res.secondaryPlain || ''
    pcDev.secondaryName = res.secondaryName || '二级密码'
    pcDev.secondaryDefault = res.secondaryDefault || '888888'
    pcDev.maxDevices = res.maxDevices || 10
    pcDev.devices = res.devices || []
  } catch (e) {
    ElMessage.error(e.message || '加载失败')
  } finally {
    pcDev.loading = false
  }
}

const openPcDevices = (row) => {
  Object.assign(pcDev, { visible: true, userId: row.id, username: row.username, nickname: row.nickname, devices: [], addId: '', addRemark: '' })
  loadPcDevices()
}

const pcAddDevice = async () => {
  if (!pcDev.addId.trim()) { ElMessage.warning('请输入 PC 设备号'); return }
  try {
    await addPcDevice(pcDev.userId, pcDev.addId.trim(), pcDev.addRemark.trim())
    ElMessage.success('已添加')
    pcDev.addId = ''
    pcDev.addRemark = ''
    loadPcDevices()
  } catch (e) {
    ElMessage.error(e.message || '添加失败')
  }
}

const pcEditRemark = async (row) => {
  try {
    const { value } = await ElMessageBox.prompt(`电脑 ${row.pcDeviceId} 的备注`, '修改备注',
      { inputValue: row.remark || '', inputPattern: /^.{0,100}$/, inputErrorMessage: '最多 100 个字' })
    await updatePcDevice(pcDev.userId, { pcDeviceId: row.pcDeviceId, remark: value || '' })
    ElMessage.success('已保存')
    loadPcDevices()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '保存失败')
  }
}

const pcToggle = async (row, field, v) => {
  try {
    await updatePcDevice(pcDev.userId, { pcDeviceId: row.pcDeviceId, [field]: v })
    row[field] = v
    ElMessage.success(field === 'banned' ? (v ? '已禁止这台电脑登录' : '已允许登录') : (v ? '已屏蔽' : '已取消屏蔽'))
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  }
}

const pcRemoveDevice = async (row) => {
  try {
    await ElMessageBox.confirm(`移除电脑 ${row.pcDeviceId}${row.remark ? '（' + row.remark + '）' : ''}？下次登录按新电脑处理。`, '移除电脑', { type: 'warning' })
    await removePcDevice(pcDev.userId, row.pcDeviceId)
    ElMessage.success('已移除')
    loadPcDevices()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '移除失败')
  }
}

const pcSecondary = async (action) => {
  const label = action === 'reset' ? `重置为 ${pcDev.secondaryDefault}` : `关闭${pcDev.secondaryName}`
  try {
    await ElMessageBox.confirm(`${pcDev.nickname || pcDev.username}：${label}？`, pcDev.secondaryName, { type: 'warning' })
    const res = await pcSecondaryAction(pcDev.userId, action)
    ElMessage.success(res.message || '已完成')
    loadPcDevices()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '操作失败')
  }
}

// ========== PC原画质（PC 账号；P键弹框开关设成「要原画质」时，PC原画质 + 手机原画质 才能开 P 键）==========
const pcOriginalExpireText = (row) => row.pcOriginalExpireAt ? String(row.pcOriginalExpireAt).replace('T', ' ').slice(0, 16) : '-'

const handlePcOriginalOpen = async (row) => {
  let def = 12
  try { def = (await getPcOriginalConfig()).defaultMonths || 12 } catch (e) { /* 用 12 */ }
  try {
    const { value } = await ElMessageBox.prompt(
      `${row.nickname || row.username}：${row.pcOriginalActive ? '当前到期 ' + pcOriginalExpireText(row) + '，从到期日往后加' : '从现在起算'}`,
      row.pcOriginalActive ? '续期 PC原画质（月）' : '开通 PC原画质（月）',
      { inputValue: String(def), inputPattern: /^([1-9]\d?|1[01]\d|120)$/, inputErrorMessage: '填 1~120 的整数月数' })
    const res = await openPcOriginal(row.id, Number(value))
    ElMessage.success(`PC原画质已开通，到期 ${String(res.pcOriginalExpireAt || '').replace('T', ' ').slice(0, 16)}`)
    loadUsers()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '开通失败')
  }
}

const handlePcOriginalCancel = async (row) => {
  try {
    await ElMessageBox.confirm(`取消 ${row.nickname || row.username} 的 PC原画质（到期 ${pcOriginalExpireText(row)}）？`, '取消 PC原画质', { type: 'warning' })
    await cancelPcOriginal(row.id)
    ElMessage.success('已取消 PC原画质')
    loadUsers()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '取消失败')
  }
}

// ========== §56.27 设置默认格式（单独设备视频编码覆盖）==========
// 存 system_config 的 video.codec.config JSON {"default":"h264","devices":{"账号":"h265"}}；
// 登录时后端按设备账号解析：devices 命中优先 → default → 兜底 h264
const videoCodecDialogVisible = ref(false)
const videoCodecLoading = ref(false)
const videoCodecSaving = ref(false)
const videoCodecForm = reactive({ username: '', codec: '', systemDefault: 'h264' })
let videoCodecCfgCache = { default: 'h264', devices: {} }

const showVideoCodecDialog = async (row) => {
  videoCodecForm.username = row.username
  videoCodecForm.codec = ''
  videoCodecForm.systemDefault = 'h264'
  videoCodecCfgCache = { default: 'h264', devices: {} }
  videoCodecDialogVisible.value = true
  videoCodecLoading.value = true
  try {
    const res = await getSystemConfigs()
    const configs = res.data || res.configs || []
    const item = configs.find(c => c.configKey === 'video.codec.config')
    if (item && item.configValue) {
      const c = JSON.parse(item.configValue)
      videoCodecCfgCache = {
        default: c.default === 'h265' ? 'h265' : 'h264',
        devices: (c.devices && typeof c.devices === 'object') ? c.devices : {}
      }
    }
    videoCodecForm.systemDefault = videoCodecCfgCache.default
    const cur = videoCodecCfgCache.devices[row.username]
    videoCodecForm.codec = (cur === 'h264' || cur === 'h265') ? cur : ''
  } catch (e) {
    console.error('加载编码配置失败', e)
    ElMessage.error('加载编码配置失败')
  } finally {
    videoCodecLoading.value = false
  }
}

const saveVideoCodecForUser = async () => {
  videoCodecSaving.value = true
  try {
    const devices = { ...videoCodecCfgCache.devices }
    if (videoCodecForm.codec === 'h264' || videoCodecForm.codec === 'h265') {
      devices[videoCodecForm.username] = videoCodecForm.codec
    } else {
      delete devices[videoCodecForm.username]   // 跟随系统默认 = 清掉覆盖
    }
    await setSystemConfig({
      key: 'video.codec.config',
      value: JSON.stringify({ default: videoCodecCfgCache.default, devices }),
      description: '视频编码：系统默认 + 单独设备覆盖（单独优先，双默认h264），登录时按设备账号下发'
    })
    ElMessage.success(videoCodecForm.codec
      ? `已设为 ${videoCodecForm.codec.toUpperCase()}（该设备下次登录生效）`
      : '已恢复跟随系统默认（该设备下次登录生效）')
    videoCodecDialogVisible.value = false
  } catch (e) {
    ElMessage.error('保存失败')
  } finally {
    videoCodecSaving.value = false
  }
}

const showBindingDialog = async (row) => {
  const isPc = row.userType === 'VIP_CONTROL'
  bindingDirection.value = isPc ? 'pc_to_ios' : 'ios_to_pc'
  bindingDialogTitle.value = isPc
    ? `绑定的iOS/Android设备 — ${row.username}`
    : `绑定的PC控制端 — ${row.username}`
  bindingDialogVisible.value = true
  bindingLoading.value = true
  bindingList.value = []
  try {
    const res = await getUserBindings(row.id)
    bindingList.value = res.bindings || []
  } catch (e) {
    console.error('查询绑定失败:', e)
    bindingList.value = []
  } finally {
    bindingLoading.value = false
  }
}

const loadUsers = async () => {
  loading.value = true
  try {
    const params = {
      page: currentPage.value - 1,
      size: pageSize.value
    }
    
    // 所有筛选条件独立传递，后端统一 AND 处理
    // 如果选择了"A（无代理）"，使用agentType参数；否则使用agentId参数
    if (filterForm.agentId === 'TYPE_A') {
      params.agentType = 'A'
      // 如果同时选择了代理类型，优先使用所属代理的选择（A）
      // 不传递filterForm.agentType，避免冲突
    } else if (filterForm.agentId) {
      params.agentId = filterForm.agentId
      // 如果选择了具体代理，还可以同时按代理类型筛选（该代理的类型）
      if (filterForm.agentType) params.agentType = filterForm.agentType
    } else {
      // 没有选择具体代理，可以按代理类型筛选
      if (filterForm.agentType) params.agentType = filterForm.agentType
    }
    if (filterForm.userType) params.userType = filterForm.userType
    if (filterForm.filter) params.filter = filterForm.filter
    if (filterForm.banned !== '' && filterForm.banned !== null) params.banned = filterForm.banned
    if (filterForm.keyword) params.keyword = filterForm.keyword
    if (filterForm.onlineStatus) params.onlineStatus = filterForm.onlineStatus
    if (filterForm.streamIpId !== '' && filterForm.streamIpId !== null) params.streamIpId = filterForm.streamIpId
    
    const res = await getUsers(params)
    users.value = res.content || []
    total.value = res.totalElements || 0
    
    // 更新统计（从响应中获取，如果后端提供的话）
    if (res.stats) {
      stats.total = res.stats.total || 0
      stats.ios = res.stats.ios || 0
      stats.control = res.stats.control || 0
      stats.banned = res.stats.banned || 0
    }
    
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载统计数据
const loadStats = async () => {
  try {
    // 分别获取各类型的数量
    const [allRes, iosRes, androidRes, controlRes, bannedRes] = await Promise.all([
      getUsers({ page: 0, size: 1 }),
      getUsers({ page: 0, size: 1, userType: 'VIP_VIEW' }),
      getUsers({ page: 0, size: 1, userType: 'ANDROID_VIEW' }),
      getUsers({ page: 0, size: 1, userType: 'VIP_CONTROL' }),
      getUsers({ page: 0, size: 1, banned: 1 })
    ])
    
    stats.total = allRes.totalElements || 0
    stats.ios = iosRes.totalElements || 0
    stats.android = androidRes.totalElements || 0
    stats.control = controlRes.totalElements || 0
    stats.banned = bannedRes.totalElements || 0
  } catch (e) {
    console.error('加载统计失败:', e)
  }
}

const handleFilter = () => {
  currentPage.value = 1
  loadUsers()
}

// ========== 筛选条件联动 ==========

// 控制端 → 设备端筛选和在线状态不可用
const isDeviceFilterDisabled = computed(() => filterForm.userType === 'VIP_CONTROL')

// 切换用户类型时的联动
const handleTypeChange = () => {
  if (filterForm.userType === 'VIP_CONTROL') {
    // 控制端不支持设备端筛选和在线状态
    filterForm.filter = ''
    filterForm.onlineStatus = ''
  }
  currentPage.value = 1
  loadUsers()
}

const resetFilter = () => {
  filterForm.agentId = ''
  filterForm.agentType = ''
  filterForm.userType = ''
  filterForm.filter = ''
  filterForm.onlineStatus = ''
  filterForm.streamIpId = ''
  filterForm.banned = ''
  filterForm.keyword = ''
  currentPage.value = 1
  loadUsers()
}

// 加载代理列表
const loadAgentList = async () => {
  try {
    const res = await getAgents()
    agentList.value = res || []
  } catch (e) {
    console.error('加载代理列表失败:', e)
  }
}

// 获取唯一的代理类型列表（用于代理类型筛选下拉框）
const uniqueAgentTypes = computed(() => {
  const types = new Set()
  const typeList = []
  agentList.value.forEach(agent => {
    if (agent.type && !types.has(agent.type)) {
      types.add(agent.type)
      typeList.push({ type: agent.type })
    }
  })
  return typeList.sort((a, b) => a.type.localeCompare(b.type))
})

const showChangeLevelDialog = (user) => {
  currentUser.value = user
  changeLevelForm.level = user.activationLevel || 0
  changeLevelForm.remark = ''
  changeLevelVisible.value = true
}

const showChangeExpireDialog = (user) => {
  currentUser.value = user
  changeExpireForm.expireAt = user.activationExpireAt ? new Date(user.activationExpireAt) : null
  changeExpireForm.remark = ''
  changeExpireVisible.value = true
}

const handleChangeLevel = async () => {
  try {
    await ElMessageBox.confirm(
      `确定要将用户 ${currentUser.value.username} 的等级修改为 ${getLevelName(changeLevelForm.level)} 吗？`,
      '确认修改',
      { type: 'warning' }
    )
  } catch { return }
  
  changing.value = true
  try {
    const res = await changeMemberLevel(currentUser.value.id, {
      level: changeLevelForm.level,
      remark: changeLevelForm.remark || undefined
    })
    ElMessage.success(res.message || '修改成功')
    changeLevelVisible.value = false
    loadUsers()
    loadStats()
  } catch (e) {
    console.error(e)
  } finally {
    changing.value = false
  }
}

const handleChangeExpire = async () => {
  if (!changeExpireForm.expireAt) {
    ElMessage.error('请选择到期时间')
    return
  }
  
  changing.value = true
  try {
    const expireAt = new Date(changeExpireForm.expireAt).toISOString().slice(0, 19)
    const res = await changeMemberExpire(currentUser.value.id, {
      expireAt,
      remark: changeExpireForm.remark || undefined
    })
    ElMessage.success(res.message || '修改成功')
    changeExpireVisible.value = false
    loadUsers()
  } catch (e) {
    console.error(e)
  } finally {
    changing.value = false
  }
}

const handleResetDeviceOverride = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定重置用户 ${row.username} 的设备覆盖吗？重置后下次登录将绑定新设备。`,
      '重置设备覆盖',
      { type: 'warning' }
    )
    const res = await resetDeviceOverride(row.id)
    ElMessage.success(res.message || '已重置')
    loadUsers()
  } catch (e) {
    if (e !== 'cancel') console.error(e)
  }
}

// 客户卸载重装 / 换机后提示「该设备号已绑定其他手机的安全密钥」：清掉这个设备号登记的芯片公钥，下次登录重新认领
const handleResetHwkey = async (row) => {
  if (!row.deviceId) {
    ElMessage.warning('这个账号还没有设备号，不用重置')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定重置用户 ${row.username} 的芯片吗？\n设备号：${row.deviceId}\n当前：${hwKeyLabel(row.hwKeyLevel)}\n\n重置后客户重新登录时会登记手机新的芯片密钥（用于卸载重装 / 换机后登录不上）。请先确认是客户本人。`,
      '重置芯片',
      { type: 'warning', confirmButtonText: '重置', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res = await clearDeviceKey({ deviceId: row.deviceId })
    ElMessage.success(res.hadKey ? '已重置，客户重新登录即可' : '这个设备号本来就没有登记芯片，不用重置')
    loadUsers()
  } catch (e) {
    ElMessage.error('重置失败: ' + (e.message || '未知错误'))
  }
}

// 让手机 App 停推流并直接结束进程（手机上不提示）
const handleExitApp = async (row) => {
  if (!row.deviceId) {
    ElMessage.warning('这个账号还没有设备号（没登录过手机）')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确定让用户 ${row.username} 的手机退出程序吗？\n设备号：${row.deviceId}\n\n手机会停止推流并直接关闭 App（不提示），客户需要自己重新打开。App 没开着就收不到。`,
      '退出程序',
      { type: 'warning', confirmButtonText: '退出程序', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res = await exitDeviceApp(row.id)
    if (res.online) ElMessage.success(res.message || '已发送退出指令')
    else ElMessage.warning(res.message || '已发送退出指令（手机当前没在推流）')
  } catch (e) {
    ElMessage.error('发送失败: ' + (e.message || '未知错误'))
  }
}

const handleToggleBan = async (user) => {
  currentUser.value = user
  
  if (user.banned) {
    // 解封
    try {
      await ElMessageBox.confirm(
        `确定要解封用户 ${user.username} 吗？`,
        '确认解封',
        { type: 'warning' }
      )
      
      banning.value = true
      const res = await toggleBan(user.id, { ban: false })
      ElMessage.success(res.message || '解封成功')
      loadUsers()
      loadStats()
    } catch (e) {
      if (e !== 'cancel') console.error(e)
    } finally {
      banning.value = false
    }
  } else {
    // 封禁 - 显示对话框
    banForm.reason = ''
    banDialogVisible.value = true
  }
}

const confirmBan = async () => {
  banning.value = true
  try {
    const res = await toggleBan(currentUser.value.id, {
      ban: true,
      reason: banForm.reason || undefined
    })
    ElMessage.success(res.message || '封禁成功')
    banDialogVisible.value = false
    loadUsers()
    loadStats()
  } catch (e) {
    console.error(e)
  } finally {
    banning.value = false
  }
}

// 和后端 PasswordPolicy 一致：必须输入，6-20 位，不能同一字符重复 / 常见弱密码 / 和账号相同
const WEAK_PASSWORDS = ['123456', '654321', '1234567', '12345678', '123456789', '1234567890', '87654321',
  '123123', '112233', '121212', '123321', '520520', '521521', '5201314', '1314520',
  'abc123', 'abcdef', 'qwerty', 'qwe123', 'password', 'a123456', '123456a', 'aa123456']
const checkNewPassword = (v, username) => {
  const s = (v || '').trim()
  if (!s) return '请输入新密码'
  if (s.length < 6 || s.length > 20) return '新密码长度需 6-20 位'
  if (new Set(s).size === 1) return '新密码不能是同一个字符重复（如 888888）'
  if (WEAK_PASSWORDS.includes(s.toLowerCase())) return '新密码太简单，请换一个'
  if (username && s.toLowerCase() === String(username).trim().toLowerCase()) return '新密码不能和账号相同'
  return true
}

// 重置密码：必须手动输入新密码（不再默认 888888）
const handleResetPassword = async (user) => {
  try {
    const { value } = await ElMessageBox.prompt(
      `重置用户 "${user.username}" 的密码（一级/二级密码都会改成下面这个）`,
      '重置密码',
      {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        inputPlaceholder: '新密码 6-20 位，不能是 888888 这类',
        inputValidator: (v) => checkNewPassword(v, user.username)
      }
    )
    const newPassword = (value || '').trim()
    const res = await resetMemberPassword(user.id, { newPassword })
    ElMessage.success(res.message || `密码已重置为 ${newPassword}`)
  } catch (e) {
    if (e !== 'cancel') {
      console.error(e)
      ElMessage.error(e.message || '重置失败')
    }
  }
}

// 解除登录锁定：只清这个账号的失败次数和锁定，IP 封禁不动（重置密码时后端也会顺带解锁）
const handleUnlockLogin = async (user) => {
  try {
    await ElMessageBox.confirm(
      `解除 ${user.username} 的登录锁定？请先确认是客户本人在登录（解锁后对方继续输错，满次数还会再锁）。`,
      '解除锁定',
      { type: 'warning' }
    )
    const res = await unlockLogin(user.id)
    ElMessage.success(res.message || '已解除')
  } catch (e) {
    if (e !== 'cancel') console.error(e)
  }
}

// 删除设备端用户（iOS/Android）
const handleDeleteUser = async (user) => {
  // §56.9 平台名按 deviceId 前缀口径（platform 字段）；§57.6 加 OTG 专版
  const typeName = user.platform === 'android_otg' ? 'Android-OTG'
                 : user.platform === 'android_srt' ? 'Android-SRT'
                 : user.platform === 'android_cs' ? 'Android-cs'
                 : user.platform === 'android_jfq' ? 'Android-jfq'
                 : (user.platform === 'android' ? 'Android' : 'iOS')
  try {
    await ElMessageBox.confirm(
      `确定要删除${typeName}用户 "${user.username}" 吗？\n\n⚠️ 此操作不可恢复！\n• 将解绑所有关联的PC端\n• 将删除该用户所有数据\n• 关联的PC端将收到解绑通知`,
      '删除用户',
      {
        type: 'error',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger'
      }
    )

    await deleteIosUser(user.id)
    ElMessage.success('用户删除成功')
    loadUsers()
  } catch (e) {
    if (e !== 'cancel') {
      console.error(e)
      ElMessage.error(e.message || '删除失败')
    }
  }
}

// 删除PC端账号
const handleDeletePcUser = async (user) => {
  try {
    await ElMessageBox.confirm(
      `确定要删除PC端账号 "${user.username}" 吗？\n\n⚠️ 此操作不可恢复！\n• 将解绑该账号与所有iOS/Android设备的绑定关系\n• 将删除该账号的激活日志和激活码关联\n• iOS/Android设备账号本身不受影响`,
      '删除PC端账号',
      {
        type: 'error',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger'
      }
    )

    await deletePcUser(user.id)
    ElMessage.success('PC端账号删除成功')
    loadUsers()
    loadStats()
  } catch (e) {
    if (e !== 'cancel') {
      console.error(e)
      ElMessage.error(e.message || '删除失败')
    }
  }
}

// §56.9 类型展示改按后端 platform 字段（deviceId 前缀判定，与「未激活清理」同口径）；
//   历史 Android 账号可能注册成 VIP_VIEW 枚举，按枚举显示会错标成 iOS
const getUserTypeName = (row) => {
  if (row.userType === 'VIP_CONTROL') return '控制端'
  if (isDeviceUser(row.userType)) {
    if (row.platform === 'android_otg') return 'Android-OTG'  // §57.6
    if (row.platform === 'android_srt') return 'Android-SRT'
    if (row.platform === 'android_cs') return 'Android-cs'
    if (row.platform === 'android_jfq') return 'Android-jfq'
    return row.platform === 'android' ? 'Android设备端' : 'iOS设备端'
  }
  return row.userType
}

// §57.6 总后台直开/续期/取消 OTG（不走 OTG 码、不扣代理配额；到期叠加规则与 OTG 码一致）
const handleOtg = async (row) => {
  const valid = !!row.otgValid
  const expireText = row.otgActivationExpireAt ? formatDate(row.otgActivationExpireAt) : ''
  const status = valid ? `已开通，到期：${expireText}`
                       : (row.otgActivationExpireAt ? `已过期（原到期：${expireText}）` : '未开通')
  let action
  try {
    await ElMessageBox.confirm(
      `账号：${row.username}\n当前OTG状态：${status}\n\n「开通/续期一年」在现有到期时间基础上叠加365天；\n${valid ? '「取消开通」立即关闭该账号的OTG专版使用权（OTG App 拒登）。' : ''}`,
      '开通OTG',
      {
        distinguishCancelAndClose: true,
        confirmButtonText: '开通/续期一年',
        cancelButtonText: valid ? '取消开通' : '关闭',
        type: 'warning'
      }
    )
    action = 'activate'
  } catch (e) {
    if (e === 'cancel' && valid) action = 'cancel'
    else return  // 点 X 关闭 / 未开通状态点「关闭」
  }
  try {
    const res = await setUserOtg(row.id, { action })
    ElMessage.success(res.message || (action === 'activate' ? 'OTG开通成功' : '已取消OTG开通'))
    loadUsers()
  } catch (e) {
    console.error(e)
    ElMessage.error(e.message || '操作失败')
  }
}

// 判断是否是设备端用户（iOS或Android）
const isDeviceUser = (userType) => {
  return userType === 'VIP_VIEW' || userType === 'ANDROID_VIEW'
}

// 获取用户类型标签颜色（§56.9 同样按 platform）
const getUserTypeTagType = (row) => {
  if (row.userType === 'VIP_CONTROL') return 'success'  // 控制端 - 绿色
  if (isDeviceUser(row.userType)) {
    // §57.6 android_otg 走模板里的紫色自定义标签，不经过这里
    return row.platform === 'android' ? 'warning' : 'primary'  // Android橙 / iOS蓝
  }
  return 'info'
}

// §56.9 查看机型（Android 端注册/登录时上报，老账号需升级 App 后登录一次才有）
const showDeviceModel = (row) => {
  ElMessageBox.alert(
    row.deviceModel ? row.deviceModel : '暂无机型信息（该账号还没用新版 App 登录过）',
    `机型 — ${row.username}`,
    { confirmButtonText: '知道了' }
  )
}

const getLevelType = (level) => {
  const types = { 0: 'info', 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  if (level === null || level === undefined) return '试用'
  const names = { 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '试用'
}

// PC等级相关
const getPcLevelType = (level) => {
  if (level === 2) return 'warning'  // 至尊版 - 橙色
  if (level === 1) return ''         // 豪华版 - 默认
  return 'info'                      // 未激活
}

const getPcLevelName = (level) => {
  if (level === 2) return '至尊版'
  if (level === 1) return '豪华版'
  return '未激活'
}

// 计算PC端已用天数
const calcPcUsedDays = (row) => {
  if (!row.pcActivationTime) return '0天'
  const start = new Date(row.pcActivationTime)
  const now = new Date()
  const diffMs = now - start
  const diffDays = diffMs / (1000 * 60 * 60 * 24)
  const days = Math.max(1, Math.ceil(diffDays))
  return `${days}天`
}

// 显示修改PC账号等级对话框（按账号管理）
const showChangePcLevelDialog = (user) => {
  currentUser.value = user
  changePcLevelForm.userId = user.id
  changePcLevelForm.username = user.username
  changePcLevelForm.level = 2  // 默认至尊版
  changePcLevelForm.durationMonths = pcSupremeDefaultMonths.value   // §104.10 由系统配置决定（默认 12）
  changePcLevelForm.remark = ''
  changePcLevelVisible.value = true
  // 拉一次最新默认值（总后台刚改过也能拿到），拿到后若用户还没动过就刷上去
  getPcCodeConfig().then(cfg => {
    const v = parseInt(cfg?.supremeDefaultMonths)
    if (v > 0) {
      const untouched = changePcLevelForm.durationMonths === pcSupremeDefaultMonths.value
      pcSupremeDefaultMonths.value = v
      if (untouched) changePcLevelForm.durationMonths = v
    }
  }).catch(() => {})
}
// §104.10 PC 至尊版默认时长（来自 /admin/pc-codes/config，读的是 system_config），兜底 12
const pcSupremeDefaultMonths = ref(12)

// 显示修改PC账号到期时间对话框（按账号管理）
const showChangePcExpireDialog = (user) => {
  currentUser.value = user
  changePcExpireForm.userId = user.id
  changePcExpireForm.username = user.username
  changePcExpireForm.expireAt = null
  changePcExpireForm.remark = ''
  changePcExpireVisible.value = true
}

// 确认修改PC账号等级（按账号管理）
const handleChangePcLevel = async () => {
  if (!changePcLevelForm.userId) {
    ElMessage.error('缺少PC账号')
    return
  }
  
  const levelName = changePcLevelForm.level === 2 ? '至尊版' : '豪华版'
  const durationMsg = changePcLevelForm.level === 2 ? `，时长 ${changePcLevelForm.durationMonths} 个月` : '（永久有效）'
  
  try {
    await ElMessageBox.confirm(
      `确定要将PC账号 ${changePcLevelForm.username} 的等级修改为 ${levelName}${durationMsg}吗？`,
      '确认修改',
      { type: 'warning' }
    )
  } catch { return }
  
  changingPc.value = true
  try {
    const res = await changePcUserLevel({
      userId: changePcLevelForm.userId,
      level: changePcLevelForm.level,
      durationMonths: changePcLevelForm.level === 2 ? changePcLevelForm.durationMonths : undefined,
      remark: changePcLevelForm.remark || undefined
    })
    ElMessage.success(res.message || '账号等级修改成功')
    changePcLevelVisible.value = false
    loadUsers()
  } catch (e) {
    console.error(e)
  } finally {
    changingPc.value = false
  }
}

// 确认修改PC账号到期时间（按账号管理）
const handleChangePcExpire = async () => {
  if (!changePcExpireForm.userId) {
    ElMessage.error('缺少PC账号')
    return
  }
  if (!changePcExpireForm.expireAt) {
    ElMessage.error('请选择到期时间')
    return
  }
  
  changingPc.value = true
  try {
    const expireAt = new Date(changePcExpireForm.expireAt).toISOString().slice(0, 19)
    const res = await changePcUserExpire({
      userId: changePcExpireForm.userId,
      expireAt,
      remark: changePcExpireForm.remark || undefined
    })
    ElMessage.success(res.message || '账号到期时间修改成功')
    changePcExpireVisible.value = false
    loadUsers()
  } catch (e) {
    console.error(e)
  } finally {
    changingPc.value = false
  }
}

const isExpired = (dateStr) => {
  if (!dateStr) return false
  return new Date(dateStr) < new Date()
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

// 计算已用天数（从激活时间算起，没激活则为0天，不足一天算1天）
const calcUsedDays = (row) => {
  // 没有激活时间说明未激活，返回0天
  if (!row.activationTime) return '0天'
  
  const start = new Date(row.activationTime)
  const now = new Date()
  const diffMs = now - start
  const diffDays = diffMs / (1000 * 60 * 60 * 24)
  
  // 不足一天也算1天
  const days = Math.max(1, Math.ceil(diffDays))
  return `${days}天`
}

const truncateId = (id) => {
  if (!id) return '-'
  if (id.length <= 12) return id
  return id.substring(0, 6) + '...' + id.substring(id.length - 4)
}

// ⭐ §75 芯片密钥（反克隆方案三）：客户端登录时自报私钥实际存放位置
const hwKeyLabel = (level) => {
  switch (level) {
    case 'strongbox': return '芯片(StrongBox)'
    case 'tee': return '芯片(TEE)'
    case 'se': return '芯片(SE)'
    case 'software': return '软件密钥'
    case 'registered': return '已注册'
    default: return '未注册'
  }
}

const hwKeyTagType = (level) => {
  if (level === 'strongbox' || level === 'tee' || level === 'se') return 'success'
  if (level === 'software') return 'warning'
  return 'info'
}

const hwKeyTip = (level) => {
  switch (level) {
    case 'strongbox': return '私钥在独立安全芯片（StrongBox）里，最高强度，整机克隆抄不走'
    case 'tee': return '私钥在 Android 硬件安全区（TEE）里，root/整机克隆抄不走'
    case 'se': return '私钥在 iOS Secure Enclave 里，越狱/整机克隆抄不走'
    case 'software': return '该机没有可用安全芯片，已降级为软件密钥——防克隆强度不足，开启「强制硬件密钥」后仍可登录但保护弱'
    case 'registered': return '已注册硬件公钥，但客户端版本较旧没上报存放位置，无法判断是否用上芯片'
    default: return '还没注册硬件密钥：用户尚未用新版 App 登录过，或已被总后台重置'
  }
}

// §104 IP 归属地：手动点「查询」才查（离线 ip2region），结果按 IP 缓存在页面内，翻页同 IP 不重复查
const ipLocations = reactive({})
const ipLocating = reactive({})
const lookupIpLocation = async (ip) => {
  if (!ip || ipLocating[ip]) return
  ipLocating[ip] = true
  try {
    const res = await queryIpLocation(ip)
    if (res && res.initialized === false) {
      ElMessage.warning('服务器未加载 IP 离线库（ip2region.xdb），无法查询归属地')
      return
    }
    ipLocations[ip] = (res && res.location) || '未知'
  } catch (e) {
    ElMessage.error('归属地查询失败: ' + (e?.response?.data?.error || e.message || e))
  } finally {
    ipLocating[ip] = false
  }
}

// 获取运营商标签类型
const getCarrierTagType = (carrier) => {
  const types = {
    '电信': 'primary',
    '移动': 'success',
    '联通': 'warning',
    '广电': 'info',
    '内网': '',
    '其他': 'info'
  }
  return types[carrier] || 'info'
}

// ==================== 推流IP相关 ====================

// 加载推流IP列表
const loadStreamIpList = async () => {
  try {
    const res = await getStreamIpList()
    streamIpList.value = res.data || []
  } catch (e) {
    console.error('加载推流IP列表失败:', e)
  }
}

// §138 只有 Android 主版走 SRT直推（OTG 专版仍是 WebRTC，iOS 不涉及）
// SRT直推账号 = 设备端（金凤凰 Android / srtapp / iOS 新版），OTG 专版不走 SRT直推。
//   线上多数 Android 账号是 VIP_VIEW（一机一码），不能只认 ANDROID_VIEW（与后端 SrtDirectService.isSrtDirectDevice 同口径）
const isSrtDirectUser = (row) => row && isDeviceUser(row.userType) && row.platform !== 'android_otg'

const loadSrtNodes = async () => {
  try {
    const res = await getSrtNodes()
    srtNodeList.value = res.nodes || []
  } catch (e) {
    console.error('加载 SRT 节点失败:', e)
  }
}

const loadSrtAssignments = async () => {
  try {
    const res = await getSrtAssignments()
    Object.keys(srtAssignMap).forEach(k => delete srtAssignMap[k])
    for (const a of (res.assignments || [])) srtAssignMap[a.username] = a
  } catch (e) {
    console.error('加载 SRT 节点指定失败:', e)
  }
}

// 列表「推流节点」列（SRS 行）：assignedStreamIpId → 节点 IP（节点已删则回退显示 #id）
const streamIpLabel = (id) => {
  const item = streamIpList.value.find(s => s.id === id)
  return item ? item.ipAddress : `#${id}`
}

// 获取运营商标签
const getCarrierLabel = (type) => {
  const labels = {
    'ALL': '三网通用',
    'TELECOM': '电信',
    'MOBILE': '移动',
    'UNICOM': '联通',
    'BROADCAST': '广电',
    'OTHER': '其他'
  }
  return labels[type] || type
}

// 显示推流IP对话框
const showStreamIpDialog = async (user) => {
  currentUser.value = user
  streamIpForm.streamIpId = null
  streamIpForm.currentMatchType = 'AUTO'
  streamIpForm.currentIp = ''
  
  // 加载推流IP列表
  if (streamIpList.value.length === 0) {
    await loadStreamIpList()
  }
  
  // 获取当前用户的推流IP配置
  try {
    const res = await getUserStreamIp(user.id)
    streamIpForm.streamIpId = res.assignedStreamIpId || null
    streamIpForm.currentMatchType = res.matchType || 'AUTO'
    streamIpForm.currentIp = res.streamIp || ''
    streamIpForm.srsHours = initHours(res.expireAt, res.expired, res.remainingHours)
    streamIpForm.memberHours = res.memberHours || 0
  } catch (e) {
    console.error('获取用户推流IP失败:', e)
  }
  streamIpForm.streamIpIdOrig = streamIpForm.streamIpId
  streamIpForm.srsHoursOrig = streamIpForm.srsHours

  // §138 SRT 节点（仅 Android 主版）
  streamIpForm.srtNodeId = null
  streamIpForm.srtNodeIdOrig = null
  streamIpForm.srtHours = 0
  if (isSrtDirectUser(user)) {
    await Promise.all([loadSrtNodes(), loadSrtAssignments()])
    const a = srtAssignMap[user.username]
    streamIpForm.srtNodeId = a && a.nodeId ? a.nodeId : null
    streamIpForm.srtNodeIdOrig = streamIpForm.srtNodeId
    if (a) streamIpForm.srtHours = initHours(a.expireAt, a.expired, a.remainingHours)
  }
  streamIpForm.srtHoursOrig = streamIpForm.srtHours
  
  streamIpDialogVisible.value = true
}

// ==================== 备注相关 ====================

// ========== 账号单独的芯片验证开关 ==========
const pcRenameRef = ref(null)
const hwkeyDialogVisible = ref(false)
const settingHwkey = ref(false)
const hwkeyForm = reactive({ mode: 'follow' })

const showHwkeyDialog = (user) => {
  currentUser.value = user
  hwkeyForm.mode = user.hwkeyMode || 'follow'
  hwkeyDialogVisible.value = true
}

const handleSetHwkeyMode = async () => {
  settingHwkey.value = true
  try {
    await setHwkeyMode(currentUser.value.id, hwkeyForm.mode)
    ElMessage.success('芯片验证已设置')
    hwkeyDialogVisible.value = false
    const user = users.value.find(u => u.id === currentUser.value.id)
    if (user) user.hwkeyMode = hwkeyForm.mode
  } catch (e) {
    console.error(e)
  } finally {
    settingHwkey.value = false
  }
}

const hwkeyNoKey = (row) => !row.hwKeyLevel || row.hwKeyLevel === 'none'
const hwkeyModeLabel = (row) => row.hwkeyMode === 'on' ? (hwkeyNoKey(row) ? '强制开·未登记' : '强制开') : '强制关'
const hwkeyModeTagType = (row) => row.hwkeyMode === 'on' ? (hwkeyNoKey(row) ? 'warning' : 'success') : 'info'
const hwkeyModeTip = (row) => row.hwkeyMode === 'on'
  ? (hwkeyNoKey(row) ? '单独强制开启芯片验证，但还没登记公钥：下一次带芯片签名的登录会被认领' : '单独强制开启芯片验证：没有芯片签名或签名对不上的登录一律拒绝')
  : '单独强制关闭芯片验证：总开关开启也不校验'

// 显示备注对话框
const showRemarkDialog = (user) => {
  currentUser.value = user
  remarkForm.ownerRemark = user.ownerRemark || ''
  remarkForm.remark = user.remark || ''
  remarkDialogVisible.value = true
}

// 保存备注
const handleSetRemark = async () => {
  settingRemark.value = true
  try {
    // 账号所属人备注是单独的接口，改过才存
    const owner = remarkForm.ownerRemark.trim()
    if (owner !== (currentUser.value.ownerRemark || '')) {
      await setUserOwnerRemark(currentUser.value.id, { ownerRemark: owner })
      currentUser.value.ownerRemark = owner
    }
    const res = await setUserRemark(currentUser.value.id, {
      remark: remarkForm.remark || ''
    })
    ElMessage.success(res.message || '备注设置成功')
    remarkDialogVisible.value = false
    // 更新本地数据
    const user = users.value.find(u => u.id === currentUser.value.id)
    if (user) {
      user.remark = remarkForm.remark || ''
      user.ownerRemark = owner
    }
  } catch (e) {
    console.error(e)
  } finally {
    settingRemark.value = false
  }
}

// 设置推流IP
const handleSetStreamIp = async () => {
  settingStreamIp.value = true
  try {
    const srsChanged = streamIpForm.streamIpId !== streamIpForm.streamIpIdOrig || streamIpForm.srsHours !== streamIpForm.srsHoursOrig
    const res = await setUserStreamIp(currentUser.value.id, {
      streamIpId: streamIpForm.streamIpId,
      expireHours: srsChanged ? (streamIpForm.srsHours || 0) : undefined
    })
    // §138 SRT 节点 / 到期变了才提交（SRS / SRT 两套分开存，互不覆盖）
    let srtMsg = ''
    const srtChanged = streamIpForm.srtNodeId !== streamIpForm.srtNodeIdOrig || streamIpForm.srtHours !== streamIpForm.srtHoursOrig
    if (isSrtDirectUser(currentUser.value) && srtChanged) {
      const r2 = await setSrtAssignment(currentUser.value.username, streamIpForm.srtNodeId || null, streamIpForm.srtHours || 0)
      srtMsg = '；SRT：' + (r2.message || '已保存')
      await loadSrtAssignments()
    }
    ElMessage.success((res.message || '设置成功') + srtMsg)
    // 列表「推流节点」列同步（SRS）
    const u = users.value.find(x => x.id === currentUser.value.id)
    if (u) {
      u.assignedStreamIpId = streamIpForm.streamIpId || null
      u.assignedStreamIpExpireAt = res.assignedStreamIpExpireAt || null
    }
    streamIpDialogVisible.value = false
  } catch (e) {
    console.error(e)
  } finally {
    settingStreamIp.value = false
  }
}

onMounted(() => {
  loadUsers()
  loadStats()
  loadStreamIpList()
  loadAgentList()
  loadSrtAssignments()   // §138 列表「推流节点」列的 SRT 行
})
</script>

<style lang="scss" scoped>
.node-exp {
  margin-left: 4px;
  font-size: 11px;
  color: #e6a23c;
  cursor: help;
}

.stats-row {
  margin-bottom: 20px;
}

.stat-card {
  .stat-content {
    text-align: center;
    padding: 10px 0;
    
    .stat-number {
      font-size: 32px;
      font-weight: bold;
      margin-bottom: 5px;
    }
    
    .stat-label {
      font-size: 14px;
      color: #909399;
    }
  }
  
  &.total {
    .stat-number { color: #409eff; }
  }
  
  &.ios {
    .stat-number { color: #67c23a; }
  }
  
  &.android {
    .stat-number { color: #a4c639; }  // Android绿色
  }
  
  &.control {
    .stat-number { color: #e6a23c; }
  }
  
  &.banned {
    .stat-number { color: #f56c6c; }
  }
}

.filter-card {
  margin-bottom: 20px;
  
  :deep(.el-form-item) {
    margin-bottom: 0;
  }
}

.level-silver {
  color: #909399;
  font-weight: bold;
}

.level-gold {
  color: #e6a23c;
  font-weight: bold;
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.device-id {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
}

.ip-text {
  font-family: monospace;
  font-size: 12px;
  color: #606266;
}

.ip-cell {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
}

/* §104 归属地查询结果（独占一行，放在 IP 下面） */
.ip-location {
  flex-basis: 100%;
  font-size: 12px;
  color: #909399;
  line-height: 1.3;
}

.expired {
  color: #f56c6c;
}

.no-action {
  color: #c0c4cc;
}

.agent-name {
  color: #409eff;
  font-size: 13px;
  font-weight: 500;
}

.password-text {
  font-family: monospace;
  font-size: 13px;
  color: #e6a23c;
  font-weight: 500;
}

.remark-text {
  font-size: 12px;
  color: #606266;
  cursor: pointer;
}

.device-id-display {
  font-family: monospace;
  font-size: 13px;
  color: #303133;
  background: #f5f7fa;
  padding: 4px 8px;
  border-radius: 4px;
  border: 1px solid #dcdfe6;
  word-break: break-all;
}

/* §59 移机记录账本 */
.chain-origin {
  margin-bottom: 16px;
  .origin-title { font-size: 14px; margin-bottom: 4px; }
  .origin-line { font-size: 13px; color: #606266; margin-top: 3px; }
  .origin-level { margin-left: 10px; }
}
.chain-timeline {
  padding-left: 4px;
  .hop-main {
    display: flex;
    align-items: center;
    font-size: 14px;
    font-weight: 600;
    .hop-arrow { margin: 0 8px; color: #409eff; }
    .hop-to { color: #409eff; }
  }
  .hop-sub {
    font-size: 12px;
    color: #909399;
    margin-top: 3px;
    .hop-fromagent { margin-left: 6px; }
  }
}

.pcdev-bar {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 10px;
  .pcdev-pw { margin-left: 8px; color: #606266; }
  .pcdev-count { margin-left: auto; color: #606266; }
}
.pcdev-add {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.pcdev-sub { font-size: 12px; color: #909399; }
.form-tip { margin-left: 8px; font-size: 12px; color: #909399; }

/* 操作大弹框：分组平铺 */
.actions-dialog {
  .act-group-title {
    font-size: 13px;
    font-weight: 600;
    color: #606266;
    margin: 14px 0 8px;
    padding-left: 8px;
    border-left: 3px solid var(--el-color-primary);
    &:first-child { margin-top: 0; }
  }
  .act-danger-title { border-left-color: var(--el-color-danger); color: var(--el-color-danger); }
  .act-grid {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    .el-button {
      margin: 0;
      min-width: 118px;
      justify-content: flex-start;
    }
  }
}
</style>
