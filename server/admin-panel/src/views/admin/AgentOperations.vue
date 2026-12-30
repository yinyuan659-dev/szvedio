<template>
  <div class="page-container">
    <h2 class="page-title">操作运营管理</h2>
    
    <!-- 代理筛选 -->
    <el-card class="filter-card">
      <el-form :inline="true">
        <el-form-item label="选择代理">
          <el-select v-model="selectedAgentId" placeholder="全部代理" clearable filterable @change="handleAgentChange" style="width: 220px">
            <el-option label="全部代理" :value="null" />
            <el-option 
              v-for="agent in agentList" 
              :key="agent.id" 
              :value="agent.id" 
              :label="`${agent.nickname || agent.username} (ID:${agent.id})`" 
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键词" v-if="activeTab === 'subUsers' || activeTab === 'memberChangeLogs'">
          <el-input v-model="keyword" placeholder="账号/昵称" clearable @keyup.enter="handleSearch" style="width: 150px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon>
            搜索
          </el-button>
          <el-button @click="handleReset">
            <el-icon><Refresh /></el-icon>
            重置
          </el-button>
        </el-form-item>
      </el-form>
    </el-card>
    
    <!-- Tab 切换 -->
    <el-card>
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- Tab 1: 下级用户 -->
        <el-tab-pane label="下级用户" name="subUsers">
          <el-table :data="subUsers" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="账号" width="120" />
            <el-table-column label="昵称" width="100">
              <template #default="{ row }">{{ row.nickname || '-' }}</template>
            </el-table-column>
            <el-table-column label="类型" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="getUserTypeTagType(row.userType)">{{ getUserTypeName(row.userType) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="所属代理" width="120">
              <template #default="{ row }">
                <el-tag size="small" type="warning">{{ row.agentName || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="等级" width="80">
              <template #default="{ row }">
                <template v-if="row.userType === 'VIP_CONTROL'">
                  <el-tag :type="getPcLevelType(row.pcActivationLevel)" size="small">{{ row.pcActivationLevelName || '未激活' }}</el-tag>
                </template>
                <template v-else>
                  <el-tag :type="getLevelType(row.activationLevel)" size="small">{{ getLevelName(row.activationLevel) }}</el-tag>
                </template>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="70">
              <template #default="{ row }">
                <el-tag :type="row.banned ? 'danger' : 'success'" size="small">{{ row.banned ? '封禁' : '正常' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="注册时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="到期时间" width="155">
              <template #default="{ row }">
                <span :class="{ 'expired': isExpired(row.userType === 'VIP_CONTROL' ? row.pcActivationExpireAt : row.activationExpireAt) }">
                  {{ formatDate(row.userType === 'VIP_CONTROL' ? row.pcActivationExpireAt : row.activationExpireAt) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="登录密码" width="110">
              <template #default="{ row }">
                <span class="code-text">{{ row.passwordPlain || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="管理密码" width="110">
              <template #default="{ row }">
                <span class="code-text">{{ row.secondaryPasswordPlain || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="最后登录" width="155">
              <template #default="{ row }">{{ formatDate(row.lastLoginAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="subUserPage"
            v-model:page-size="subUserSize"
            :total="subUserTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadSubUsers"
            @current-change="loadSubUsers"
          />
        </el-tab-pane>
        
        <!-- Tab 2: iOS激活日志 -->
        <el-tab-pane label="iOS激活日志" name="activationLogs">
          <el-table :data="activationLogs" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="用户" width="120" />
            <el-table-column label="代理" width="120">
              <template #default="{ row }">
                <el-tag size="small" type="warning">{{ row.agentName || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="activationCode" label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="等级" width="230">
              <template #default="{ row }">
                <LevelPath :level="row.level" :path="row.levelPath" :moved-to="row.movedTo">
                  <el-tag :type="getLevelType(row.level)" size="small">{{ row.levelName }}</el-tag>
                </LevelPath>
              </template>
            </el-table-column>
            <el-table-column label="结果" width="70">
              <template #default="{ row }">
                <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">{{ row.success === 1 ? '成功' : '失败' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="失败原因" width="150">
              <template #default="{ row }">
                <span class="fail-reason">{{ row.failReason || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || '-' }}</template>
            </el-table-column>
            <el-table-column prop="ipAddress" label="IP" width="130" />
            <el-table-column label="设备信息" width="150">
              <template #default="{ row }">
                <el-tooltip :content="row.deviceInfo" placement="top" v-if="row.deviceInfo">
                  <span class="truncate-text">{{ row.deviceInfo }}</span>
                </el-tooltip>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="activationLogPage"
            v-model:page-size="activationLogSize"
            :total="activationLogTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadActivationLogs"
            @current-change="loadActivationLogs"
          />
        </el-tab-pane>
        
        <!-- Tab 3: 等级变更日志 -->
        <el-tab-pane label="等级变更日志" name="memberChangeLogs">
          <el-table :data="memberChangeLogs" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="用户" width="120" />
            <el-table-column label="代理" width="120">
              <template #default="{ row }">
                <el-tag size="small" type="warning">{{ row.agentName || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="变更类型" width="110">
              <template #default="{ row }">
                <el-tag :type="getChangeTypeTag(row.changeType)" size="small">{{ row.changeTypeName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="原等级" width="80">
              <template #default="{ row }">{{ row.oldLevelName || '-' }}</template>
            </el-table-column>
            <el-table-column label="新等级" width="80">
              <template #default="{ row }">{{ row.newLevelName || '-' }}</template>
            </el-table-column>
            <el-table-column label="激活码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.activationCode || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag :type="row.operatorType === 'ADMIN' ? 'danger' : 'primary'" size="small">
                  {{ row.subOperator || row.operatorName }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="备注" width="200">
              <template #default="{ row }">
                <el-tooltip :content="row.remark" placement="top" v-if="row.remark">
                  <span class="truncate-text">{{ row.remark }}</span>
                </el-tooltip>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="memberChangeLogPage"
            v-model:page-size="memberChangeLogSize"
            :total="memberChangeLogTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadMemberChangeLogs"
            @current-change="loadMemberChangeLogs"
          />
        </el-tab-pane>
        
        <!-- Tab 4: PC操作日志 -->
        <el-tab-pane label="PC操作日志" name="pcLogs">
          <el-table :data="pcLogs" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="PC用户" width="120" />
            <el-table-column label="代理" width="120">
              <template #default="{ row }">
                <el-tag size="small" type="warning">{{ row.agentName || '-' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作类型" width="100">
              <template #default="{ row }">
                <el-tag :type="getPcOpTypeTag(row.operationType)" size="small">{{ row.operationTypeName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="原等级" width="80">
              <template #default="{ row }">{{ row.oldLevelName || '-' }}</template>
            </el-table-column>
            <el-table-column label="新等级" width="80">
              <template #default="{ row }">{{ row.newLevelName }}</template>
            </el-table-column>
            <el-table-column label="时长(月)" width="80">
              <template #default="{ row }">{{ row.durationMonths || '-' }}</template>
            </el-table-column>
            <el-table-column label="原到期" width="155">
              <template #default="{ row }">{{ formatDate(row.oldExpireAt) }}</template>
            </el-table-column>
            <el-table-column label="新到期" width="155">
              <template #default="{ row }">{{ formatDate(row.newExpireAt) }}</template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.operator || '-' }}</template>
            </el-table-column>
            <el-table-column label="备注" width="200">
              <template #default="{ row }">
                <el-tooltip :content="row.remark" placement="top" v-if="row.remark">
                  <span class="truncate-text">{{ row.remark }}</span>
                </el-tooltip>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="pcLogPage"
            v-model:page-size="pcLogSize"
            :total="pcLogTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadPcLogs"
            @current-change="loadPcLogs"
          />
        </el-tab-pane>
        
        <!-- Tab 5: 移机日志 -->
        <el-tab-pane label="移机日志" name="transferLogs">
          <el-table :data="transferLogs" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column label="用户A(转出)" width="120">
              <template #default="{ row }">{{ row.userAUsername || '-' }}</template>
            </el-table-column>
            <el-table-column label="设备A" width="150">
              <template #default="{ row }">
                <el-tooltip :content="row.deviceAId" placement="top" v-if="row.deviceAId">
                  <span class="truncate-text">{{ row.deviceAId }}</span>
                </el-tooltip>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="用户B(转入)" width="120">
              <template #default="{ row }">{{ row.userBUsername || '-' }}</template>
            </el-table-column>
            <el-table-column label="设备B" width="150">
              <template #default="{ row }">
                <el-tooltip :content="row.deviceBId" placement="top" v-if="row.deviceBId">
                  <span class="truncate-text">{{ row.deviceBId }}</span>
                </el-tooltip>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag :type="row.operatorType === 'ADMIN' ? 'danger' : 'primary'" size="small">
                  {{ row.subOperator || row.operatorName }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作类型" width="80">
              <template #default="{ row }">
                <el-tag :type="row.operatorType === 'ADMIN' ? 'danger' : 'warning'" size="small">
                  {{ row.operatorType === 'ADMIN' ? '管理员' : (row.subOperator ? '子帐户' : '代理') }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="移机码" width="180">
              <template #default="{ row }">
                <span class="code-text">{{ row.transferCode || '(直接移机)' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="ipAddress" label="IP" width="130" />
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="transferLogPage"
            v-model:page-size="transferLogSize"
            :total="transferLogTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadTransferLogs"
            @current-change="loadTransferLogs"
          />
        </el-tab-pane>
        
        <!-- Tab 6: 配额分配日志 -->
        <el-tab-pane label="配额分配日志" name="quotaLogs">
          <el-table :data="quotaLogs" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="agentUsername" label="代理账号" width="120" />
            <el-table-column prop="agentPhone" label="代理手机" width="120" />
            <el-table-column label="配额类型" width="110">
              <template #default="{ row }">
                <el-tag :type="getQuotaTypeTag(row.level)" size="small">{{ getQuotaTypeName(row.level) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80">
              <template #default="{ row }">
                <el-tag :type="row.amount > 0 ? 'success' : 'danger'" size="small">
                  {{ row.amount > 0 ? '增加' : '扣减' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="数量" width="80">
              <template #default="{ row }">
                <span :class="row.amount > 0 ? 'amount-plus' : 'amount-minus'">
                  {{ row.amount > 0 ? '+' : '' }}{{ row.amount }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="reason" label="原因" width="200" />
            <el-table-column label="操作人" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || row.adminUsername || '-' }}</template>
            </el-table-column>
            <el-table-column label="时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="quotaLogPage"
            v-model:page-size="quotaLogSize"
            :total="quotaLogTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadQuotaLogs"
            @current-change="loadQuotaLogs"
          />
        </el-tab-pane>
        
        <!-- Tab 7: 代理数据统计 -->
        <el-tab-pane label="代理数据统计" name="agentStats">
          <div v-if="!selectedAgentId" style="padding: 40px; text-align: center; color: #999;">
            <el-icon size="48"><Warning /></el-icon>
            <p>请先在上方选择一个代理查看统计数据</p>
          </div>
          <div v-else>
            <!-- ⭐ 2026-07-14 重构：时间改两个独立选择器(精确到分，不再用daterange联动选取) -->
            <div class="stats-filter" style="margin-bottom: 16px;">
              <el-form :inline="true">
                <el-form-item label="开始时间">
                  <el-date-picker
                    v-model="statsStartTime"
                    type="datetime"
                    format="YYYY-MM-DD HH:mm"
                    value-format="YYYY-MM-DD HH:mm"
                    placeholder="不填=最近30天前"
                    clearable
                    @change="loadAgentStats"
                    style="width: 190px"
                  />
                </el-form-item>
                <el-form-item label="结束时间">
                  <el-date-picker
                    v-model="statsEndTime"
                    type="datetime"
                    format="YYYY-MM-DD HH:mm"
                    value-format="YYYY-MM-DD HH:mm"
                    placeholder="不填=现在"
                    clearable
                    @change="loadAgentStats"
                    style="width: 190px"
                  />
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" @click="loadAgentStats">查询统计</el-button>
                </el-form-item>
              </el-form>
            </div>
            
            <div v-loading="loadingStats">
              <div class="stats-cards" v-if="agentStats">
                <!-- 总览：时间段内新增 + 三项累计（不受时间筛选，代理历史总量） -->
                <div class="stats-row">
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number primary">{{ agentStats.activationsInPeriod || 0 }}</div>
                    <div class="stats-label">时间段内新增激活</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number success">{{ agentStats.totalActivations || 0 }}</div>
                    <div class="stats-label">累计成功激活</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number">{{ agentStats.pcOperations || 0 }}</div>
                    <div class="stats-label">累计PC操作次数</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number">{{ agentStats.transfers || 0 }}</div>
                    <div class="stats-label">累计移机次数</div>
                  </el-card>
                </div>

                <!-- ⭐ 核心新增：iOS会员按挡位明细——配额/已生成/已用/未用/过期/时段新增 一行看完，不用来回对照 -->
                <el-divider>iOS会员按挡位明细</el-divider>
                <el-table :data="agentStats.levelBreakdown || []" size="default" border show-summary
                          :summary-method="levelBreakdownSummary" style="margin-bottom: 8px;">
                  <el-table-column label="挡位" width="90">
                    <template #default="{ row }">
                      <el-tag :type="getLevelType(row.level)" size="small">{{ row.levelName }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column prop="quota" label="剩余配额" min-width="100" align="center" />
                  <el-table-column prop="codesTotal" label="已生成总数" min-width="100" align="center" />
                  <el-table-column prop="codesUsed" label="已使用" min-width="90" align="center">
                    <template #default="{ row }"><span style="color:#67c23a">{{ row.codesUsed }}</span></template>
                  </el-table-column>
                  <el-table-column prop="codesUnused" label="未使用" min-width="90" align="center">
                    <template #default="{ row }"><span style="color:#e6a23c">{{ row.codesUnused }}</span></template>
                  </el-table-column>
                  <el-table-column prop="codesExpired" label="已过期" min-width="90" align="center">
                    <template #default="{ row }"><span style="color:#f56c6c">{{ row.codesExpired }}</span></template>
                  </el-table-column>
                  <el-table-column prop="activationsInPeriod" label="时间段内新增激活" min-width="130" align="center">
                    <template #default="{ row }"><span style="color:#409eff; font-weight:bold">{{ row.activationsInPeriod }}</span></template>
                  </el-table-column>
                  <el-table-column prop="upgradeCodesTotal" label="升级码总数" min-width="100" align="center" />
                  <el-table-column prop="upgradeCodesUsed" label="升级码已用" min-width="100" align="center" />
                  <el-table-column prop="upgradesInPeriod" label="时间段内升级" min-width="110" align="center" />
                </el-table>
                <div style="color: #909399; font-size: 12px; margin-bottom: 8px;">
                  开通码按首次开通的挡位算，会员后来升级、移机也不变：高清升到超清，那张开通码还在「高清」。升级码单独统计。
                </div>
                
                <el-divider>PC端统计</el-divider>
                <div class="stats-row">
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number">{{ agentStats.pcCodesTotal || 0 }}</div>
                    <div class="stats-label">PC码总数</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number success">{{ agentStats.pcCodesUsed || 0 }}</div>
                    <div class="stats-label">已使用</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number warning">{{ agentStats.pcCodesUnused || 0 }}</div>
                    <div class="stats-label">未使用</div>
                  </el-card>
                  <el-card class="stats-item" shadow="hover">
                    <div class="stats-number">{{ agentStats.quotaPcSupreme || 0 }}</div>
                    <div class="stats-label">PC至尊版剩余配额</div>
                  </el-card>
                </div>
              </div>
            </div>
          </div>
        </el-tab-pane>
        
        <!-- Tab 8: 激活码生成记录 -->
        <el-tab-pane label="激活码记录" name="activationCodes">
          <div class="code-filters" style="margin-bottom: 15px;">
            <el-form :inline="true">
              <el-form-item label="状态">
                <el-select v-model="codeFilterStatus" placeholder="全部" clearable @change="loadActivationCodes" style="width: 100px">
                  <el-option label="全部" :value="null" />
                  <el-option label="未使用" :value="0" />
                  <el-option label="已使用" :value="1" />
                  <el-option label="已过期" :value="2" />
                </el-select>
              </el-form-item>
              <el-form-item label="等级">
                <!-- ⭐ 2026-07-14：改为多选 -->
                <el-select v-model="codeFilterLevels" placeholder="全部" clearable multiple collapse-tags
                           @change="loadActivationCodes" style="width: 220px">
                  <el-option label="高清" :value="1" />
                  <el-option label="超清" :value="2" />
                  <el-option label="超高清" :value="3" />
                  <el-option label="超高帧" :value="4" />
                  <el-option :label="LEVEL_NAMES[5]" :value="5" />
                </el-select>
              </el-form-item>
              <el-form-item label="码类型">
                <!-- ⭐ 2026-07-14：新增码类型筛选 -->
                <el-select v-model="codeFilterCodeType" placeholder="全部" clearable @change="loadActivationCodes" style="width: 120px">
                  <el-option label="全部" :value="null" />
                  <el-option label="普通激活码" :value="1" />
                  <el-option label="升级码" :value="2" />
                  <el-option label="日试用码" :value="3" />
                  <el-option label="OTG码" :value="4" />
                  <el-option label="SRT全码" :value="5" />
                  <el-option label="OTG升级码" :value="6" />
                </el-select>
              </el-form-item>
              <el-form-item label="激活时间">
                <!-- ⭐ 2026-07-14：改为两个独立的单点时间选择器（不用 datetimerange，
                     避免"一次连续选取"的联动交互——开始/结束互相牵制月份、点一下两边一起变） -->
                <el-date-picker
                  v-model="codeFilterUsedAtStart"
                  type="datetime"
                  format="YYYY-MM-DD HH:mm"
                  value-format="YYYY-MM-DD HH:mm"
                  placeholder="开始时间"
                  clearable
                  @change="loadActivationCodes"
                  style="width: 170px; margin-right: 6px"
                />
                <span style="margin: 0 4px;">~</span>
                <el-date-picker
                  v-model="codeFilterUsedAtEnd"
                  type="datetime"
                  format="YYYY-MM-DD HH:mm"
                  value-format="YYYY-MM-DD HH:mm"
                  placeholder="结束时间"
                  clearable
                  @change="loadActivationCodes"
                  style="width: 170px"
                />
              </el-form-item>
            </el-form>
          </div>
          <el-table :data="activationCodes" v-loading="loading" stripe>
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="code" label="激活码" width="200">
              <template #default="{ row }">
                <span class="code-text">{{ row.code }}</span>
              </template>
            </el-table-column>
            <el-table-column label="等级" width="230">
              <template #default="{ row }">
                <!-- 开通码留在首次开通的等级，后面标升到了哪 -->
                <LevelPath :level="row.level" :path="row.levelPath" :moved-to="row.movedTo">
                  <el-tag :type="getLevelType(row.level)" size="small">{{ getLevelName(row.level) }}</el-tag>
                </LevelPath>
              </template>
            </el-table-column>
            <el-table-column label="码类型" width="90">
              <template #default="{ row }">{{ getCodeTypeName(row.codeType) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="getCodeStatusType(row.status)" size="small">{{ getCodeStatusName(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="agentUsername" label="代理" width="100" />
            <el-table-column label="子帐户操作" width="210" show-overflow-tooltip>
              <template #default="{ row }">{{ row.subOperator || '-' }}</template>
            </el-table-column>
            <el-table-column prop="usedByUsername" label="使用者" width="120">
              <template #default="{ row }">{{ row.usedByUsername || '-' }}</template>
            </el-table-column>
            <!-- ⭐ 2026-07-14：新增「注册时间」= 使用者账号的注册时间 -->
            <el-table-column label="注册时间" width="155">
              <template #default="{ row }">{{ row.usedByRegisteredAt ? formatDate(row.usedByRegisteredAt) : '-' }}</template>
            </el-table-column>
            <el-table-column width="155">
              <template #header>
                <el-tooltip content="即会员计时起点（升级码除外——升级码不重置计时，仅记录升级操作时刻）" placement="top">
                  <span>使用时间<span style="color:#909399;">ⓘ</span></span>
                </el-tooltip>
              </template>
              <template #default="{ row }">{{ formatDate(row.usedAt) }}</template>
            </el-table-column>
            <el-table-column label="过期时间" width="155">
              <template #default="{ row }">{{ formatDate(row.expireAt) }}</template>
            </el-table-column>
            <el-table-column label="生成时间" width="155">
              <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
            </el-table-column>
          </el-table>
          <el-pagination
            v-model:current-page="activationCodePage"
            v-model:page-size="activationCodeSize"
            :total="activationCodeTotal"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next"
            class="pagination"
            @size-change="loadActivationCodes"
            @current-change="loadActivationCodes"
          />
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted } from 'vue'
import { 
  getAgentSimpleList, 
  getAgentSubUsers, 
  getAgentActivationLogs,
  getAgentMemberChangeLogs,
  getAgentPcLogs,
  getAgentTransferLogs,
  getAgentQuotaLogs,
  getAgentActivationCodes,
  getAgentOperationStatsByDate
} from '@/api/admin'
import { ElMessage } from 'element-plus'
import { Warning } from '@element-plus/icons-vue'
import LevelPath from '@/components/LevelPath.vue'

const loading = ref(false)
const activeTab = ref('subUsers')
const selectedAgentId = ref(null)
const keyword = ref('')
const agentList = ref([])

// 下级用户
const subUsers = ref([])
const subUserPage = ref(1)
const subUserSize = ref(20)
const subUserTotal = ref(0)

// iOS激活日志
const activationLogs = ref([])
const activationLogPage = ref(1)
const activationLogSize = ref(20)
const activationLogTotal = ref(0)

// 等级变更日志
const memberChangeLogs = ref([])
const memberChangeLogPage = ref(1)
const memberChangeLogSize = ref(20)
const memberChangeLogTotal = ref(0)

// PC操作日志
const pcLogs = ref([])
const pcLogPage = ref(1)
const pcLogSize = ref(20)
const pcLogTotal = ref(0)

// 移机日志
const transferLogs = ref([])
const transferLogPage = ref(1)
const transferLogSize = ref(20)
const transferLogTotal = ref(0)

// 配额分配日志
const quotaLogs = ref([])
const quotaLogPage = ref(1)
const quotaLogSize = ref(20)
const quotaLogTotal = ref(0)

// 激活码记录
const activationCodes = ref([])
const activationCodePage = ref(1)
const activationCodeSize = ref(20)
const activationCodeTotal = ref(0)
const codeFilterStatus = ref(null)
// ⭐ 2026-07-14：等级改多选、新增码类型筛选、新增激活时间(=使用时间)筛选（精确到分，开始/结束各自独立选择器）
const codeFilterLevels = ref([])
const codeFilterCodeType = ref(null)
const codeFilterUsedAtStart = ref(null)
const codeFilterUsedAtEnd = ref(null)

// 代理数据统计
// ⭐ 2026-07-14：时间改两个独立选择器（精确到分），替换 daterange（同一坑：联动选取、只能同月）
const agentStats = ref(null)
const loadingStats = ref(false)
const statsStartTime = ref(null)
const statsEndTime = ref(null)

// 「iOS会员按挡位明细」表格合计行
const levelBreakdownSummary = (param) => {
  const { columns, data } = param
  return columns.map((col, index) => {
    if (index === 0) return '合计'
    const key = col.property
    if (!key || !['quota', 'codesTotal', 'codesUsed', 'codesUnused', 'codesExpired', 'activationsInPeriod',
      'upgradeCodesTotal', 'upgradeCodesUsed', 'upgradesInPeriod'].includes(key)) return ''
    return data.reduce((sum, row) => sum + (Number(row[key]) || 0), 0)
  })
}

// 加载代理列表
const loadAgentList = async () => {
  try {
    agentList.value = await getAgentSimpleList()
  } catch (e) {
    console.error('加载代理列表失败:', e)
  }
}

// 加载下级用户
const loadSubUsers = async () => {
  loading.value = true
  try {
    const params = { page: subUserPage.value - 1, size: subUserSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    if (keyword.value) params.keyword = keyword.value
    const res = await getAgentSubUsers(params)
    subUsers.value = res.content || []
    subUserTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载iOS激活日志
const loadActivationLogs = async () => {
  loading.value = true
  try {
    const params = { page: activationLogPage.value - 1, size: activationLogSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    const res = await getAgentActivationLogs(params)
    activationLogs.value = res.content || []
    activationLogTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载等级变更日志
const loadMemberChangeLogs = async () => {
  loading.value = true
  try {
    const params = { page: memberChangeLogPage.value - 1, size: memberChangeLogSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    if (keyword.value) params.keyword = keyword.value
    const res = await getAgentMemberChangeLogs(params)
    memberChangeLogs.value = res.content || []
    memberChangeLogTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载PC操作日志
const loadPcLogs = async () => {
  loading.value = true
  try {
    const params = { page: pcLogPage.value - 1, size: pcLogSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    const res = await getAgentPcLogs(params)
    pcLogs.value = res.content || []
    pcLogTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载移机日志
const loadTransferLogs = async () => {
  loading.value = true
  try {
    const params = { page: transferLogPage.value - 1, size: transferLogSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    const res = await getAgentTransferLogs(params)
    transferLogs.value = res.content || []
    transferLogTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载配额分配日志
const loadQuotaLogs = async () => {
  loading.value = true
  try {
    const params = { page: quotaLogPage.value - 1, size: quotaLogSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    const res = await getAgentQuotaLogs(params)
    quotaLogs.value = res.content || []
    quotaLogTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载激活码记录
const loadActivationCodes = async () => {
  loading.value = true
  try {
    const params = { page: activationCodePage.value - 1, size: activationCodeSize.value }
    if (selectedAgentId.value) params.agentId = selectedAgentId.value
    if (codeFilterStatus.value !== null) params.status = codeFilterStatus.value
    // ⭐ 2026-07-14：等级多选 → 逗号拼接字符串传给后端（避免 axios 数组参数序列化坑）
    if (codeFilterLevels.value && codeFilterLevels.value.length > 0) {
      params.levels = codeFilterLevels.value.join(',')
    }
    if (codeFilterCodeType.value !== null) params.codeType = codeFilterCodeType.value
    // ⭐ 开始/结束时间各自独立，互不干涉，任一填了就单独传
    if (codeFilterUsedAtStart.value) params.usedAtStart = codeFilterUsedAtStart.value
    if (codeFilterUsedAtEnd.value) params.usedAtEnd = codeFilterUsedAtEnd.value
    const res = await getAgentActivationCodes(params)
    activationCodes.value = res.content || []
    activationCodeTotal.value = res.totalElements || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

// 加载代理数据统计
const loadAgentStats = async () => {
  if (!selectedAgentId.value) return
  loadingStats.value = true
  try {
    const params = {}
    // ⭐ 开始/结束时间各自独立，互不干涉，任一填了就单独传（格式 yyyy-MM-dd HH:mm，精确到分）
    if (statsStartTime.value) params.startDate = statsStartTime.value
    if (statsEndTime.value) params.endDate = statsEndTime.value
    agentStats.value = await getAgentOperationStatsByDate(selectedAgentId.value, params)
  } catch (e) {
    console.error('加载代理统计失败:', e)
  } finally {
    loadingStats.value = false
  }
}

// 加载当前Tab数据
const loadCurrentTab = () => {
  switch (activeTab.value) {
    case 'subUsers': loadSubUsers(); break
    case 'activationLogs': loadActivationLogs(); break
    case 'memberChangeLogs': loadMemberChangeLogs(); break
    case 'pcLogs': loadPcLogs(); break
    case 'transferLogs': loadTransferLogs(); break
    case 'quotaLogs': loadQuotaLogs(); break
    case 'agentStats': loadAgentStats(); break
    case 'activationCodes': loadActivationCodes(); break
  }
}

const handleTabChange = () => {
  loadCurrentTab()
}

const handleAgentChange = () => {
  // 重置所有分页到第一页
  subUserPage.value = 1
  activationLogPage.value = 1
  memberChangeLogPage.value = 1
  pcLogPage.value = 1
  transferLogPage.value = 1
  quotaLogPage.value = 1
  activationCodePage.value = 1
  loadCurrentTab()
}

const handleSearch = () => {
  subUserPage.value = 1
  memberChangeLogPage.value = 1
  loadCurrentTab()
}

const handleReset = () => {
  selectedAgentId.value = null
  keyword.value = ''
  codeFilterStatus.value = null
  codeFilterLevels.value = []
  codeFilterCodeType.value = null
  codeFilterUsedAtStart.value = null
  codeFilterUsedAtEnd.value = null
  subUserPage.value = 1
  activationLogPage.value = 1
  memberChangeLogPage.value = 1
  pcLogPage.value = 1
  transferLogPage.value = 1
  quotaLogPage.value = 1
  activationCodePage.value = 1
  loadCurrentTab()
}

// ==================== 辅助方法 ====================

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const isExpired = (dateStr) => {
  if (!dateStr) return false
  return new Date(dateStr) < new Date()
}

const getUserTypeName = (type) => {
  const names = { 'VIP_VIEW': 'iOS设备端', 'ANDROID_VIEW': 'Android设备端', 'VIP_CONTROL': '控制端' }
  return names[type] || type
}

const getUserTypeTagType = (type) => {
  const types = { 'VIP_VIEW': 'primary', 'ANDROID_VIEW': 'warning', 'VIP_CONTROL': 'success' }
  return types[type] || 'info'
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

const getPcLevelType = (level) => {
  if (level === 2) return 'warning'
  if (level === 1) return ''
  return 'info'
}

const getChangeTypeTag = (type) => {
  const types = {
    'LEVEL_CHANGE': 'primary',
    'EXPIRE_CHANGE': 'warning',
    'INFO_CHANGE': 'info',
    'TO_TRIAL': 'danger',
    'TRANSFER_OUT': '',
    'TRANSFER_IN': 'success',
    'OWNER_OUT': 'warning',
    'OWNER_IN': 'success'
  }
  return types[type] || 'info'
}

const getPcOpTypeTag = (type) => {
  const types = { 1: 'success', 2: 'primary', 3: 'warning', 4: 'danger' }
  return types[type] || 'info'
}

const getQuotaTypeTag = (level) => {
  const types = { 1: '', 2: 'info', 3: 'success', 4: 'warning', 5: 'primary', 6: 'success', 7: 'warning', 8: 'danger', 9: '', 10: 'danger' }
  return types[level] || 'info'
}

const getQuotaTypeName = (level) => {
  const names = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: '超清升级', 6: '超高清升级', 7: '超高帧升级', 8: '日试用', 9: '移机', 10: 'PC至尊版', 11: 'OTG码(旧)', 12: 'SRT全码', 13: 'OTG-1', 14: 'OTG-2', 15: 'OTG-3', 16: 'OTG-4', 17: LEVEL_NAMES[5], 18: LEVEL_NAMES[5] + '升级', 19: 'PC原画质', 20: 'OTG-2升级', 21: 'OTG-3升级', 22: 'OTG-4升级' }
  return names[level] || `类型${level}`
}

const getCodeTypeName = (type) => {
  const names = { 1: '普通', 2: '升级码', 3: '日试用', 4: 'OTG码', 5: 'SRT全码', 6: 'OTG升级码' }
  return names[type] || '未知'
}

const getCodeStatusType = (status) => {
  const types = { 0: 'success', 1: 'info', 2: 'danger' }
  return types[status] || 'info'
}

const getCodeStatusName = (status) => {
  const names = { 0: '未使用', 1: '已使用', 2: '已过期' }
  return names[status] || '未知'
}

onMounted(() => {
  loadAgentList()
  loadSubUsers()
})
</script>

<style lang="scss" scoped>
.filter-card {
  margin-bottom: 20px;
  
  :deep(.el-form-item) {
    margin-bottom: 0;
  }
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

.code-text {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
}

.truncate-text {
  display: inline-block;
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}

.fail-reason {
  color: #f56c6c;
  font-size: 12px;
}

.expired {
  color: #f56c6c;
}

.amount-plus {
  color: #67c23a;
  font-weight: bold;
}

.amount-minus {
  color: #f56c6c;
  font-weight: bold;
}

.stats-cards {
  .stats-row {
    display: flex;
    gap: 16px;
    margin-bottom: 16px;
    flex-wrap: wrap;
  }
  
  .stats-item {
    flex: 1;
    min-width: 120px;
    text-align: center;
    
    .stats-number {
      font-size: 28px;
      font-weight: bold;
      color: #303133;
      
      &.primary { color: #409eff; }
      &.success { color: #67c23a; }
      &.warning { color: #e6a23c; }
      &.danger { color: #f56c6c; }
    }
    
    .stats-label {
      font-size: 13px;
      color: #909399;
      margin-top: 6px;
    }
  }
}
</style>
