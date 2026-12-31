<template>
  <div class="page-container">
    <h2>会员管理</h2>
    <p class="subtitle">管理通过您的激活码激活的用户</p>
    
    <!-- 操作按钮区域 -->
    <el-card class="action-card">
      <el-button type="primary" @click="showActivateDialog">
        <el-icon><Plus /></el-icon>
        后台激活
      </el-button>
      <el-button type="warning" @click="showUpgradeDialog">
        <el-icon><Top /></el-icon>
        后台升级
      </el-button>
      <el-button v-if="canOwnerTransfer" type="warning" plain :disabled="!selectedMembers.length" @click="showOwnerTransferDialog(selectedMembers)">
        过户选中的{{ selectedMembers.length ? `（${selectedMembers.length}）` : '' }}
      </el-button>
    </el-card>
    
    <!-- 搜索：没写关键词 = 在自己名下筛；写了 = 昵称 / 账号 / 6 位以上的设备号，有全网权限搜全网，没有只搜名下和没开通 / 已到期的 -->
    <el-card class="search-card">
      <SearchBar
        :fields="['keyword', 'keywordField', 'platform', 'level', 'openType', 'banned', 'sub', 'time']"
        keyword-placeholder="昵称 / 设备号 / 备注"
        zero-level="未开通"
        :time-fields="MEMBER_TIME_FIELDS"
        sub-label="现在归谁"
        @search="handleSearch"
      />
    </el-card>
    
    <el-card>
      <!-- §58 无「会员列表」权限且没在搜索 → 不展示列表，只留提示（搜索出的结果照常显示） -->
      <el-empty 
        v-if="!userStore.canViewMemberList && !activeKeyword" 
        description="您没有查看会员列表的权限，请输入昵称或设备号搜索会员" 
      />
      <template v-else>
      <el-table ref="tableRef" :data="members" v-loading="loading" stripe class="clickable-table" row-key="id" @row-click="showDetail" @selection-change="rows => selectedMembers = rows">
        <!-- 过户选人：只能选自己名下的（开了「过户·全网」的不限）；翻页、换搜索条件后之前选的还在 -->
        <el-table-column v-if="canOwnerTransfer" type="selection" width="45" fixed="left" reserve-selection :selectable="row => row.canTransferOwner === true" />
        <el-table-column prop="nickname" label="昵称" width="120">
          <template #default="{ row }">
            {{ row.nickname || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="70">
          <template #default="{ row }">
            <el-tag v-if="row.banned" type="danger" size="small">封禁</el-tag>
            <el-tag v-else type="success" size="small">正常</el-tag>
          </template>
        </el-table-column>
        <!-- §104 平台类型（Android / iOS / OTG，按 deviceId 判定） -->
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <PlatformTag :name="getPlatform(row)" />
          </template>
        </el-table-column>
        <el-table-column prop="activationLevel" label="等级" width="70">
          <template #default="{ row }">
            <el-tag :type="getLevelType(row.activationLevel)" size="small">
              {{ getLevelName(row.activationLevel) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="账号所属人备注" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.ownerRemark || '-' }}</template>
        </el-table-column>
        <el-table-column label="备注" width="170" show-overflow-tooltip>
          <template #default="{ row }">{{ row.remark || '-' }}</template>
        </el-table-column>
        <el-table-column label="开通时间" width="155">
          <template #default="{ row }">
            {{ row.activationTime ? formatDate(row.activationTime) : '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="activationExpireAt" label="到期时间" width="155">
          <template #default="{ row }">
            <span :class="{ 'expired': isExpired(row.activationExpireAt) }">
              {{ row.activationExpireAt ? formatDate(row.activationExpireAt) : '-' }}
            </span>
            <!-- 会员叠加的日试用：原等级和到期不变，到点自动没 -->
            <div v-if="row.trialCardExpireAt" class="form-tip" style="margin: 0; color: #E6A23C">日试用到 {{ formatDate(row.trialCardExpireAt) }}</div>
            <div v-if="row.trialFreeUntil" class="form-tip" style="margin: 0; color: #E6A23C">不扣流量到 {{ formatDate(row.trialFreeUntil) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="开通方式" width="120">
          <template #default="{ row }">
            {{ openTypeName(row) || '-' }}
            <!-- 开通时是低等级，后来升上来的 -->
            <div v-if="row.openLevel && row.activated && row.openLevel < row.activationLevel" class="form-tip" style="margin: 0">
              {{ getLevelName(row.openLevel) }} 升级
            </div>
          </template>
        </el-table-column>
        <el-table-column label="谁开通的" width="190" show-overflow-tooltip>
          <template #default="{ row }">{{ row.openedBy || '-' }}{{ row.heldBy ? `（现在归 ${row.heldBy}）` : '' }}</template>
        </el-table-column>
        <el-table-column prop="points" label="充值流量" width="90">
          <template #default="{ row }">
            <span>{{ +((row.points ?? 0) / 1024).toFixed(2) }}GB</span>
          </template>
        </el-table-column>
        <el-table-column label="日使用次数" width="90">
          <template #default="{ row }">
            <span :style="{ color: (row.dailyTrialCount || 0) > 0 ? '#F56C6C' : '#c0c4cc' }">
              {{ row.dailyTrialCount || 0 }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="155">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="已用时长" width="85">
          <template #default="{ row }">
            {{ calcUsedDays(row) }}
          </template>
        </el-table-column>
        <el-table-column prop="deviceId" label="设备ID" width="115">
          <template #default="{ row }">
            <el-tooltip :content="row.deviceId" placement="top" v-if="row.deviceId">
              <span class="device-id">{{ truncateId(row.deviceId) }}</span>
            </el-tooltip>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginIp" label="最后登录IP" width="125">
          <template #default="{ row }">
            <span class="ip-text">{{ row.lastLoginIp || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginAt" label="最后登录" width="155">
          <template #default="{ row }">
            {{ formatDate(row.lastLoginAt) }}
          </template>
        </el-table-column>
        <!-- §58 操作按钮逐个挂权限（总后台按代理开关，默认全开） -->
        <el-table-column label="操作" :width="canOwnerTransfer ? 654 : 590" fixed="right">
          <template #default="{ row }">
            <!-- 主版最高第 5 级（原来这里写 >= 4，4 级升原画质点不了）；OTG 专版最高 OTG-4 -->
            <!-- 升级 / 改等级：row.canUpgrade / canChangeLevel=false = 不在自己名下、总后台也没给「升级」全网权限（老后端没这字段 = 照旧显示） -->
            <el-button size="small" type="warning" v-if="userStore.canUpgradeMembers && row.canUpgrade !== false" @click="showUpgradeCodeDialog(row)" :disabled="!row.activated || row.activationLevel >= maxLevelOf(row)">
              升级
            </el-button>
            <el-button size="small" type="primary" v-if="userStore.canChangeMemberLevel && row.canChangeLevel !== false" @click="showChangeLevelDialog(row)">
              改等级
            </el-button>
            <!-- §127 row.canViewPassword=false：不是自己开通的会员且无「查看全部会员密码」权限（老后端无此字段=照旧显示） -->
            <el-button size="small" v-if="userStore.canViewMemberPassword && row.canViewPassword !== false" @click="handleViewPassword(row)">
              密码
            </el-button>
            <!-- 重置密码 / 备注 / 封禁 / 移机记录：row.canXxx=false = 这个会员不在自己名下、总后台也没给这一项的全网权限
                 （后端逐行回填，接口也会拒绝；老后端没有这些字段 = 照旧显示） -->
            <el-button size="small" type="info" v-if="userStore.canResetMembers && row.canResetPassword !== false" @click="handleResetPassword(row)">
              重置密码
            </el-button>
            <el-button size="small" v-if="userStore.canRemarkMembers && row.canRemark !== false" @click="showRemarkDialog(row)">
              备注
            </el-button>
            <el-button 
              size="small" 
              v-if="userStore.canBanMembers && row.canBan !== false"
              :type="row.banned ? 'success' : 'danger'" 
              @click="handleToggleBan(row)"
            >
              {{ row.banned ? '解封' : '封禁' }}
            </el-button>
            <!-- §59 移机记录（追踪账本）：受总后台「移机记录」权限开关控制 -->
            <el-button size="small" type="success" v-if="userStore.canViewTransferLog && row.canViewTransferLog !== false" @click="showTransferChainDialog(row)">
              移机记录
            </el-button>
            <!-- 过户：只能过自己名下的（后端逐行回填 canTransferOwner） -->
            <el-button size="small" type="warning" plain v-if="row.canTransferOwner === true" @click="showOwnerTransferDialog([row])">
              过户
            </el-button>
            <!-- 总后台下放「重置设备覆盖」权限（名下 / 全网）：重置设备覆盖 / 重置芯片 / 退出程序。
                 row.canDeviceOps 由后端按范围逐行回填（老后端没有这个字段 = 不显示） -->
            <el-dropdown v-if="row.canDeviceOps === true" trigger="click" class="device-ops" @command="cmd => handleDeviceOp(cmd, row)">
              <el-button size="small" type="danger" plain>
                设备重置<el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="resetOverride">重置设备覆盖</el-dropdown-item>
                  <el-dropdown-item command="resetChip">重置芯片</el-dropdown-item>
                  <el-dropdown-item command="exitApp" divided>退出程序</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
      
      <el-pagination
        v-model:current-page="currentPage"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        class="pagination"
        @size-change="loadMembers"
        @current-change="loadMembers"
      />
      </template>
    </el-card>
    
    <!-- §59 移机记录（账本）对话框 -->
    <el-dialog v-model="transferChainVisible" title="移机记录 · 追踪账本" width="700px">
      <div v-loading="transferChainLoading">
        <template v-if="transferChain">
          <el-alert type="success" :closable="false" class="chain-origin">
            <div style="font-size: 14px; margin-bottom: 4px;">链条起点：<b>{{ transferChain.origin?.name || '-' }}</b></div>
            <div class="origin-line">
              开通方式：
              <el-tag v-if="transferChain.origin?.openedByType === 'AGENT'" type="warning" size="small">
                代理开通 · {{ transferChain.origin?.openedByName }}
              </el-tag>
              <el-tag v-else type="info" size="small">总后台开通</el-tag>
              <span style="margin-left: 10px;" v-if="transferChain.origin?.level != null">
                等级：{{ getLevelName(transferChain.origin.level) }}
              </span>
            </div>
            <div class="origin-line">开通时间：{{ transferChain.origin?.openedAt ? formatDate(transferChain.origin.openedAt) : '（无激活记录）' }}</div>
          </el-alert>

          <el-empty v-if="!transferChain.hops || transferChain.hops.length === 0" description="该账号暂无移机记录（未参与过任何移机）" />
          <el-timeline v-else style="padding-left: 4px;">
            <el-timeline-item
              v-for="hop in transferChain.hops"
              :key="hop.seq"
              :timestamp="formatDate(hop.createdAt)"
              placement="top"
              :type="hop.isTarget ? 'primary' : 'info'"
            >
              <div class="hop-main">
                <span>{{ hop.fromName }}</span>
                <PlatformTag v-if="hop.fromPlatform" :name="hop.fromPlatform" />
                <span class="hop-arrow">→</span>
                <span class="hop-to">{{ hop.toName }}</span>
                <PlatformTag v-if="hop.toPlatform" :name="hop.toPlatform" />
              </div>
              <div class="hop-sub">
                操作人：
                <el-tag :type="hop.operatorType === 'ADMIN' ? 'info' : 'warning'" size="small">
                  {{ hop.operatorType === 'ADMIN' ? '总后台' : '代理' }}
                </el-tag>
                {{ hop.operatorName || '-' }}
                <span style="margin-left: 6px;">｜转出方所属代理：{{ hop.fromAgentName }}</span>
              </div>
              <div class="hop-sub" v-if="hop.ownerRemark">账号所属人：{{ hop.ownerRemark }}</div>
              <div class="hop-sub" v-if="hop.remark" style="color: #e6a23c;">备注：{{ hop.remark }}</div>
            </el-timeline-item>
          </el-timeline>
        </template>
      </div>
      <template #footer>
        <el-button @click="transferChainVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    
    <!-- 后台激活对话框 -->
    <el-dialog v-model="activateVisible" title="后台激活用户" width="500px">
      <el-form :model="activateForm" label-width="100px">
        <el-form-item label="搜索用户">
          <el-input 
            v-model="activateForm.searchKeyword" 
            placeholder="完整昵称，或设备号（6 位以上）" 
            @keyup.enter="handleSearchUser"
          >
            <template #append>
              <el-button @click="handleSearchUser" :loading="searching">搜索</el-button>
            </template>
          </el-input>
          <div class="form-tip">输入完整昵称，或设备号的一截（6 位以上）。别人名下的会员要有全网权限才能查到</div>
        </el-form-item>
        
        <el-form-item label="用户信息" v-if="foundUser">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="昵称">{{ foundUser.nickname || '-' }}</el-descriptions-item>
            <el-descriptions-item label="类型">
              <PlatformTag :name="getPlatform(foundUser)" />
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag v-if="foundUser.activated === 1" type="success" size="small">已激活</el-tag>
              <el-tag v-else type="info" size="small">未激活</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="等级" v-if="foundUser.activated === 1">
              {{ getLevelName(foundUser.activationLevel) }}{{ foundUser.activationExpireAt ? '，' + formatDate(foundUser.activationExpireAt) + ' 到期' : '' }}
            </el-descriptions-item>
            <el-descriptions-item label="日使用次数">
              <span :style="{ color: (foundUser.dailyTrialCount || 0) > 0 ? '#F56C6C' : '#909399' }">
                {{ foundUser.dailyTrialCount || 0 }}
              </span>
            </el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        
        <el-form-item label="激活类型" v-if="canActivateFound">
          <el-radio-group v-model="activateForm.codeType">
            <el-radio :value="1" v-if="!foundIsMember">普通激活 <el-tag size="small" type="success">1年</el-tag></el-radio>
            <el-radio :value="3">日试用 <el-tag size="small" type="danger">1天</el-tag></el-radio>
          </el-radio-group>
        </el-form-item>
        
        <el-form-item label="哪一种" v-if="canActivateFound && foundIsMember">
          <el-radio-group v-model="activateForm.level">
            <el-radio :value="4">日试用（送流量，照常扣）</el-radio>
            <el-radio :value="5" v-if="!isOtgUser(foundUser)">原画质日试用（不扣流量）</el-radio>
          </el-radio-group>
          <div class="form-tip">
            两种都是 1 天内全部档位能用。已经在日试用的可以再叠加，时间往后加，两种也能混着叠：先用不扣流量的，用完再用普通的。
            会员原来的等级和到期时间不变。当前日试用配额：{{ quota.dailyTrial }}。
          </div>
        </el-form-item>

        <el-form-item label="激活等级" v-if="canActivateFound && !foundIsMember">
          <el-select v-model="activateForm.level" placeholder="请选择激活等级" style="width: 100%">
            <el-option :value="1" :label="(activateOtg ? 'OTG-1 ' : '') + '高清 (等级1)'" />
            <el-option :value="2" :label="(activateOtg ? 'OTG-2 ' : '') + '超清 (等级2)'" />
            <el-option :value="3" :label="(activateOtg ? 'OTG-3 ' : '') + '超高清 (等级3)'" />
            <el-option :value="4" :label="(activateOtg ? 'OTG-4 ' : '') + '超高帧 (等级4)'" />
            <!-- OTG 专版正式开通只有 OTG-1~4，没有第 5 级 -->
            <el-option v-if="!activateOtg" :value="5" :label="(activateForm.codeType === 3 ? '原画质日试用' : LEVEL_NAMES[5]) + ' (等级5)'" />
          </el-select>
          <div class="form-tip" v-if="activateOtg" style="color: #E6A23C;">
            该账号是 OTG 专版：普通激活(1年)扣 OTG 配额（不扣主版的高清 / 超清等配额），当前 OTG 配额：
            OTG-1 {{ quota.otg1 }} / OTG-2 {{ quota.otg2 }} / OTG-3 {{ quota.otg3 }} / OTG-4 {{ quota.otg4 }}
          </div>
          <div class="form-tip" v-else-if="activateForm.codeType === 1">
            普通激活(1年)，当前配额：
            高清{{ quota.sd }} / 超清{{ quota.hd }} / 超高清{{ quota.fhd }} / 超高帧{{ quota.k4 }} / {{ LEVEL_NAMES[5] }}{{ quota.lv5 }}
          </div>
          <div class="form-tip" v-else>
            日试用(1天)，当前日试用配额：{{ quota.dailyTrial }}。日试用都解锁 1920×1440 / 2K / 4K：原画质日试用不扣流量、不送；其余等级送流量（默认 50GB），推流照常扣。
          </div>
        </el-form-item>
        
        <el-alert v-if="foundUser && !canActivateFound" type="warning" :closable="false">
          {{ foundUser.dailyTrialBlock || '该用户已激活' }}。如需修改等级请使用"改等级"功能
        </el-alert>

        <el-form-item label="所属人备注" required v-if="canActivateFound">
          <el-input v-model="activateForm.ownerRemark" maxlength="200" show-word-limit placeholder="会员是谁的，例如：张三" />
          <div class="form-tip">账号所属人备注：记会员归谁，移机时跟着会员走。下面的「备注」记账号现在谁在用，不跟着走。</div>
        </el-form-item>
        <el-form-item label="备注" v-if="canActivateFound">
          <el-input v-model="activateForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="可选，开通备注（会显示在操作日志）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="activateVisible = false">取消</el-button>
        <el-button 
          type="primary" 
          @click="handleActivateUser" 
          :loading="activating"
          :disabled="!canActivateFound || !activateForm.level || !activateForm.ownerRemark.trim()"
        >
          确认激活
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 封禁对话框 -->
    <el-dialog v-model="banVisible" title="封禁用户" width="400px">
      <el-form :model="banForm" label-width="80px">
        <el-form-item label="用户">
          <span>{{ currentMember?.nickname || '-' }}</span>
        </el-form-item>
        <el-form-item label="封禁原因">
          <el-input v-model="banForm.reason" type="textarea" :rows="3" placeholder="请输入封禁原因（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="banVisible = false">取消</el-button>
        <el-button type="danger" @click="confirmBan" :loading="banning">确认封禁</el-button>
      </template>
    </el-dialog>
    
    <!-- 修改等级对话框 -->
    <el-dialog v-model="changeLevelVisible" title="修改会员等级" width="450px">
      <el-form :model="changeLevelForm" label-width="100px">
        <el-form-item label="当前用户">
          <span>{{ currentMember?.nickname || '-' }}</span>
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="getLevelType(currentMember?.activationLevel)">
            {{ getLevelName(currentMember?.activationLevel) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="新等级">
          <el-select v-model="changeLevelForm.level" style="width: 100%">
            <el-option :value="0" label="试用会员 (不消耗激活码)" />
            <el-option :value="1" label="高清会员 (需要高清激活码)" />
            <el-option :value="2" label="超清会员 (需要超清激活码)" />
            <el-option :value="3" label="超高清会员 (需要超高清激活码)" />
            <el-option :value="4" label="超高帧会员 (需要超高帧激活码)" />
            <el-option :value="5" :label="LEVEL_NAMES[5] + '会员 (需要' + LEVEL_NAMES[5] + '激活码)'" />
          </el-select>
        </el-form-item>
        <el-form-item label="激活码" v-if="changeLevelForm.level > 0">
          <el-input v-model="changeLevelForm.activationCode" placeholder="请输入对应等级的激活码" />
          <div class="form-tip">
            修改为{{ getLevelName(changeLevelForm.level) }}会员需要提供对应等级的激活码
          </div>
        </el-form-item>
        <el-form-item v-if="changeLevelForm.level === 0">
          <el-alert type="success" :closable="false">
            改为试用会员不消耗激活码
          </el-alert>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="changeLevelVisible = false">取消</el-button>
        <el-button type="primary" @click="handleChangeLevel" :loading="changing">
          确认修改
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 升级码升级对话框（用于列表中的升级按钮） -->
    <el-dialog v-model="upgradeCodeVisible" title="使用升级码升级" width="450px">
      <el-form :model="upgradeCodeForm" label-width="100px">
        <el-form-item label="当前用户">
          <span>{{ currentMember?.nickname || '-' }}</span>
        </el-form-item>
        <el-form-item label="当前等级">
          <el-tag :type="getLevelType(currentMember?.activationLevel)">
            {{ getLevelName(currentMember?.activationLevel) }}
          </el-tag>
        </el-form-item>
        <el-form-item label="升级码">
          <el-input v-model="upgradeCodeForm.upgradeCode" placeholder="请输入升级码" />
          <div class="form-tip">
            升级码只能将用户升级到更高等级，不改变到期时间；可以越级（码的等级高于当前等级即可）。
            <span v-if="isOtgUser(currentMember)" style="color: #E6A23C;">该账号是 OTG 专版，只能用 OTG升级码（OTG-2~OTG-4），主版升级码不能用。</span>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="upgradeCodeVisible = false">取消</el-button>
        <el-button type="warning" @click="handleUpgradeWithCode" :loading="upgrading">
          确认升级
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 备注对话框 -->
    <el-dialog v-model="remarkDialogVisible" title="设置备注" width="460px">
      <el-form :model="remarkForm" label-width="90px">
        <el-form-item label="用户">
          <span>{{ currentMember?.nickname || '-' }}</span>
        </el-form-item>
        <el-form-item label="所属人备注">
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
    
    <!-- 过户对话框：自己的子帐户直接选；别的二级代理只能手动输入帐户，不列出来 -->
    <el-dialog v-model="ownerTransferVisible" title="过户" width="480px">
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="会员">
          <span>{{ transferNames }}</span>
        </el-form-item>
        <el-form-item v-if="staffOptions.length" label="自己的子帐户">
          <el-select v-model="ownerTransferForm.staff" clearable filterable placeholder="请选择" style="width: 100%" @change="v => { if (v) ownerTransferForm.account = '' }">
            <el-option v-for="s in staffOptions" :key="s.value" :value="s.value" :label="s.label" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="userStore.hasPerm('permOwnerTransfer')" label="别的代理">
          <el-input v-model="ownerTransferForm.account" maxlength="50" placeholder="输入对方的帐户（二级代理或它的子帐户）" @input="ownerTransferForm.staff = ''" @keyup.enter="handleOwnerTransfer" />
          <div class="form-tip">填对方登录用的帐户，不是昵称</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="ownerTransferForm.remark" type="textarea" :rows="2" maxlength="100" show-word-limit placeholder="可不填，记在过户记录里" />
        </el-form-item>
      </el-form>
      <el-alert type="warning" :closable="false" show-icon>
        过给自己的子帐户，会员还在你名下，只是换人管；过给别的二级代理就不在你名下了，自己不能撤回。等级、到期时间、流量和备注都不变。
      </el-alert>
      <template #footer>
        <el-button @click="ownerTransferVisible = false">取消</el-button>
        <el-button type="warning" :loading="ownerTransferring" :disabled="!ownerTransferTo" @click="handleOwnerTransfer">下一步</el-button>
      </template>
    </el-dialog>

    <!-- 后台升级对话框（搜索用户并直接升级） -->
    <el-dialog v-model="upgradeVisible" title="后台升级" width="500px">
      <el-alert type="info" :closable="false" class="mb-15">
        <p>后台升级：搜索<strong>已激活</strong>的用户昵称，选择升级等级，消耗升级码配额直接升级。</p>
        <p>可以越级一次升到位（如高清直接升超高帧），只扣 1 张目标等级的升级码；OTG 专版账号扣 OTG 升级码配额。</p>
      </el-alert>
      
      <el-form :model="upgradeForm" label-width="100px">
        <el-form-item label="搜索用户">
          <el-input 
            v-model="upgradeForm.nickname" 
            placeholder="输入用户昵称搜索" 
            style="width: 70%"
          />
          <el-button type="primary" @click="searchUpgradeUser" :loading="searchingUpgrade" style="margin-left: 10px">
            搜索
          </el-button>
        </el-form-item>
        
        <el-form-item label="搜索结果" v-if="foundUpgradeUser">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="昵称">{{ foundUpgradeUser.nickname || '-' }}</el-descriptions-item>
            <el-descriptions-item label="类型">
              <PlatformTag :name="getPlatform(foundUpgradeUser)" />
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag v-if="foundUpgradeUser.activated === 1" type="success">已激活</el-tag>
              <el-tag v-else type="warning">未激活</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="当前等级">
              <el-tag :type="getLevelType(foundUpgradeUser.activationLevel)">
                {{ getLevelName(foundUpgradeUser.activationLevel) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="到期时间">
              {{ foundUpgradeUser.activationExpireAt ? formatDate(foundUpgradeUser.activationExpireAt) : '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="账号所属人备注" v-if="foundUpgradeUser.ownerRemark">{{ foundUpgradeUser.ownerRemark }}</el-descriptions-item>
            <el-descriptions-item label="日使用次数">
              <span :style="{ color: (foundUpgradeUser.dailyTrialCount || 0) > 0 ? '#F56C6C' : '#909399' }">
                {{ foundUpgradeUser.dailyTrialCount || 0 }}
              </span>
            </el-descriptions-item>
          </el-descriptions>
        </el-form-item>
        
        <el-form-item label="升级等级" v-if="foundUpgradeUser && foundUpgradeUser.activated === 1">
          <el-select v-model="upgradeForm.level" placeholder="选择目标等级" style="width: 100%">
            <el-option 
              v-for="lvl in availableUpgradeLevels" 
              :key="lvl.value" 
              :value="lvl.value" 
              :label="lvl.label"
            />
          </el-select>
          <div class="form-tip" v-if="isOtgUser(foundUpgradeUser)" style="color: #E6A23C;">
            该账号是 OTG 专版，升级扣 OTG 升级码配额（不扣主版升级码配额），当前：
            OTG-2 <strong>{{ quota.otgUpgrade2 }}</strong> /
            OTG-3 <strong>{{ quota.otgUpgrade3 }}</strong> /
            OTG-4 <strong>{{ quota.otgUpgrade4 }}</strong>
          </div>
          <div class="form-tip" v-else>
            当前升级码配额：超清<strong>{{ quota.upgradeHd }}</strong> / 
            超高清<strong>{{ quota.upgradeFhd }}</strong> / 
            超高帧<strong>{{ quota.upgrade4k }}</strong> /
            {{ LEVEL_NAMES[5] }}<strong>{{ quota.upgradeLv5 }}</strong>
          </div>
        </el-form-item>
        
        <el-form-item v-if="foundUpgradeUser && foundUpgradeUser.activated !== 1">
          <el-alert type="warning" :closable="false">
            该用户未激活，无法升级。请先使用"后台激活"功能激活该用户。
          </el-alert>
        </el-form-item>
      </el-form>
      
      <template #footer>
        <el-button @click="upgradeVisible = false">取消</el-button>
        <el-button 
          type="warning" 
          @click="handleUpgradeUser" 
          :loading="upgrading"
          :disabled="!foundUpgradeUser || foundUpgradeUser.activated !== 1 || !upgradeForm.level"
        >
          确认升级
        </el-button>
      </template>
    </el-dialog>

    <DetailDialog title="会员详情" :items="detail" @close="detail = null" />
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, computed, onMounted } from 'vue'
import { getMyMembers, changeMemberLevel, searchUser, activateUser, toggleBan, resetMemberPassword, getMyInfo, upgradeWithCode, upgradeUser, setMemberOwnerRemark, setMemberRemark, getMemberTransferChain, checkOwnerTransferTarget, getSubAccountOptions, submitOwnerTransfer } from '@/api/agent'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import DetailDialog from '@/components/DetailDialog.vue'
import SearchBar from '@/components/SearchBar.vue'
import PlatformTag from '@/components/PlatformTag.vue'
import { MEMBER_TIME_FIELDS, codeTypeName } from '@/utils/search'
import { resetOverride, resetChip, exitApp } from '@/utils/deviceOps'

// §56.32 查看会员密码 / 搜索会员 / 重置会员 权限（总后台按代理开关）
const userStore = useUserStore()

const loading = ref(false)
const members = ref([])
const currentPage = ref(1)
const pageSize = ref(20)
const total = ref(0)

// 配额信息
const quota = reactive({
  sd: 0,
  hd: 0,
  fhd: 0,
  k4: 0,
  // 3种升级码配额
  upgradeHd: 0,
  upgradeFhd: 0,
  upgrade4k: 0,
  // 第 5 级激活码 / 升级码配额
  lv5: 0,
  upgradeLv5: 0,
  // 日试用配额
  dailyTrial: 0,
  // OTG 专版：等级码 OTG-1~4、升级码 OTG-2~4（OTG 账号开通 / 升级扣这里的，和主版分开）
  otg1: 0, otg2: 0, otg3: 0, otg4: 0,
  otgUpgrade2: 0, otgUpgrade3: 0, otgUpgrade4: 0
})

// 加载配额
const loadQuota = async () => {
  try {
    const res = await getMyInfo()
    quota.sd = res.quotaSd || 0
    quota.hd = res.quotaHd || 0
    quota.fhd = res.quotaFhd || 0
    quota.k4 = res.quota4k || 0
    // 3种升级码配额
    quota.upgradeHd = res.quotaUpgradeHd || 0
    quota.upgradeFhd = res.quotaUpgradeFhd || 0
    quota.upgrade4k = res.quotaUpgrade4k || 0
    quota.lv5 = res.quotaLv5 || 0
    quota.upgradeLv5 = res.quotaUpgradeLv5 || 0
    // 日试用配额
    quota.dailyTrial = res.quotaDailyTrial || 0
    for (let lv = 1; lv <= 4; lv++) quota['otg' + lv] = res['quotaOtg' + lv] || 0
    for (let lv = 2; lv <= 4; lv++) quota['otgUpgrade' + lv] = res['quotaOtgUpgrade' + lv] || 0
  } catch (e) {
    console.error('加载配额失败:', e)
  }
}

// 当前生效的搜索条件（SearchBar 点了搜索才更新）
let searchParams = {}
// §58 实际生效的搜索词（点了搜索才更新；无「会员列表」权限时靠它区分"浏览列表"和"看搜索结果"）
const activeKeyword = ref('')

// 点一行看会员全部资料（点操作按钮那一列不算）
const detail = ref(null)
const openTypeName = (row) => (row.openCodeType ? codeTypeName(row.openCodeType).replace('激活码', '') : '')
const showDetail = (row, column) => {
  if (column?.label === '操作' || column?.type === 'selection') return
  detail.value = [
    ['昵称', row.nickname],
    ['状态', row.banned ? '已封禁' : '正常'],
    ['会员类型', getPlatform(row)],
    ['等级', row.activated ? getLevelName(row.activationLevel) : '未开通'],
    ['开通方式', openTypeName(row) + (row.openLevel && row.activated && row.openLevel < row.activationLevel ? `（${getLevelName(row.openLevel)} 升级上来的）` : '')],
    ['开通时间', row.activationTime && formatDate(row.activationTime)],
    ['到期时间', row.activationExpireAt && formatDate(row.activationExpireAt)],
    ...(row.trialCardExpireAt ? [['日试用', formatDate(row.trialCardExpireAt) + ' 到期（到期后回到原等级）']] : []),
    ...(row.trialFreeUntil ? [['其中不扣流量到', formatDate(row.trialFreeUntil)]] : []),
    ['谁开通的', row.openedBy],
    ...(row.heldBy ? [['现在归谁', row.heldBy]] : []),
    ['账号所属人备注', row.ownerRemark],
    ['备注', row.remark],
    ['设备号', row.deviceId],
    // 以前单独开的 SRT码，到期自动没；没有就不显示
    ...(row.srtFullActivated === 1 ? [['SRT码', row.srtFullExpireAt ? formatDate(row.srtFullExpireAt) + ' 到期' : '永久']] : []),
    ['注册时间', formatDate(row.createdAt)],
    ['最后登录', row.lastLoginAt && formatDate(row.lastLoginAt)],
    ['最后登录IP', row.lastLoginIp]
  ]
}

// 激活对话框
const activateVisible = ref(false)
const searching = ref(false)
const activating = ref(false)
const foundUser = ref(null)
const activateForm = reactive({
  searchKeyword: '',
  level: null,  // 激活等级
  codeType: 1,  // 码类型: 1=普通激活码(1年), 3=日试用码(1天)
  ownerRemark: '',  // 账号所属人备注，必填，跟着会员走
  remark: ''    // §109 开通备注
})

// 封禁对话框
const banVisible = ref(false)
const banning = ref(false)
const banForm = reactive({
  reason: ''
})

// 等级修改
const changeLevelVisible = ref(false)
const changing = ref(false)
const currentMember = ref(null)
const changeLevelForm = reactive({
  level: 0,
  activationCode: ''
})

// 升级码升级对话框（列表中使用）
const upgradeCodeVisible = ref(false)
const upgradeCodeForm = reactive({
  upgradeCode: ''
})

// 后台升级对话框
const upgradeVisible = ref(false)
const searchingUpgrade = ref(false)
const upgrading = ref(false)
const foundUpgradeUser = ref(null)
const upgradeForm = reactive({
  nickname: '',
  level: null
})

// 备注相关
const remarkDialogVisible = ref(false)
const settingRemark = ref(false)
const remarkForm = reactive({
  ownerRemark: '',
  remark: ''
})

// OTG 专版账号（设备号 android 开头 + otg 结尾）：开通扣 OTG-N 配额、升级扣 OTG 升级码配额，最高 OTG-4
const isOtgUser = (u) => {
  const id = (u?.deviceId || '').toLowerCase()
  return id.startsWith('android') && id.endsWith('otg')
}
// 会员也能开日试用（叠加 1 天）；canDailyTrial / 不能开的原因 dailyTrialBlock 由后端算（老后端没有 = 会员照旧不能开）
const foundIsMember = computed(() => foundUser.value?.activated === 1)
const canActivateFound = computed(() => !!foundUser.value && (!foundIsMember.value || foundUser.value.canDailyTrial === true))
const maxLevelOf = (u) => (isOtgUser(u) ? 4 : 5)
// 后台激活：搜到的是 OTG 专版账号且选的是普通激活(1年) → 走 OTG 配额
const activateOtg = computed(() => isOtgUser(foundUser.value) && activateForm.codeType === 1)

// 计算可升级的等级选项（只显示高于当前等级的选项；可以越级，一张目标等级的升级码直接升到位）
const availableUpgradeLevels = computed(() => {
  const levels = isOtgUser(foundUpgradeUser.value) ? [
    { value: 2, label: '超清 (OTG-2升级码)' },
    { value: 3, label: '超高清 (OTG-3升级码)' },
    { value: 4, label: '超高帧 (OTG-4升级码)' }
  ] : [
    { value: 2, label: '超清 (超清升级码)' },
    { value: 3, label: '超高清 (超高清升级码)' },
    { value: 4, label: '超高帧 (超高帧升级码)' },
    { value: 5, label: LEVEL_NAMES[5] + ' (' + LEVEL_NAMES[5] + '升级码)' }
  ]
  const currentLevel = foundUpgradeUser.value?.activationLevel || 0
  return levels.filter(l => l.value > currentLevel)
})

const loadMembers = async () => {
  // §58 无「会员列表」权限且没有搜索词 → 不请求列表（后端也会拒绝），页面显示提示空态
  if (!userStore.canViewMemberList && !searchParams.keyword) {
    activeKeyword.value = ''
    members.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await getMyMembers({ ...searchParams, page: currentPage.value - 1, size: pageSize.value })
    members.value = res.content || []
    total.value = res.totalElements || 0
    activeKeyword.value = searchParams.keyword || ''
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const handleSearch = (params) => {
  searchParams = params
  currentPage.value = 1
  loadMembers()
}

// 后台激活相关
const showActivateDialog = () => {
  activateForm.searchKeyword = ''
  activateForm.level = null
  activateForm.codeType = 1  // 默认普通激活码
  activateForm.remark = ''
  activateForm.ownerRemark = ''
  foundUser.value = null
  activateVisible.value = true
  loadQuota()  // 加载配额信息
}

const handleSearchUser = async () => {
  if (!activateForm.searchKeyword.trim()) {
    ElMessage.warning('请输入用户账号')
    return
  }
  
  searching.value = true
  try {
    const res = await searchUser(activateForm.searchKeyword.trim())
    if (res.found) {
      foundUser.value = res
      activateForm.ownerRemark = res.ownerRemark || ''   // 以前填过的先带出来
      // 会员只能开日试用；换了人要把上一个人选的还原
      activateForm.codeType = res.activated === 1 ? 3 : 1
      activateForm.level = res.activated === 1 ? 4 : null
    } else {
      foundUser.value = null
      ElMessage.warning(res.message || '未找到该用户')
    }
  } catch (e) {
    console.error(e)
    foundUser.value = null
  } finally {
    searching.value = false
  }
}

const handleActivateUser = async () => {
  if (!foundUser.value || !activateForm.level) {
    ElMessage.warning('请选择激活等级')
    return
  }
  if (!activateForm.ownerRemark.trim()) {
    ElMessage.warning('请填写账号所属人备注')
    return
  }
  
  // 根据码类型检查配额
  let currentQuota = 0
  let quotaName = ''
  
  if (activateForm.codeType === 3) {
    // 日试用码，检查日试用配额
    currentQuota = quota.dailyTrial
    quotaName = '日试用'
  } else if (activateOtg.value) {
    // OTG 专版账号：扣 OTG-N 配额（后端生成 OTG码），没有第 5 级
    if (activateForm.level > 4) {
      ElMessage.error('OTG 专版只有 OTG-1~OTG-4，请重新选择等级')
      return
    }
    currentQuota = quota['otg' + activateForm.level] || 0
    quotaName = 'OTG-' + activateForm.level
  } else {
    // 普通激活码，检查对应等级配额
    const levelQuota = {
      1: { quota: quota.sd, name: '高清' },
      2: { quota: quota.hd, name: '超清' },
      3: { quota: quota.fhd, name: '超高清' },
      4: { quota: quota.k4, name: '超高帧' },
      5: { quota: quota.lv5, name: LEVEL_NAMES[5] }
    }
    currentQuota = levelQuota[activateForm.level].quota
    quotaName = levelQuota[activateForm.level].name
  }
  
  if (currentQuota <= 0) {
    ElMessage.error(`${quotaName}配额不足，请先获取配额`)
    return
  }
  
  const codeTypeName = activateForm.codeType === 3 ? '日试用(1天)' : '普通激活(1年)'
  const levelName = { 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }[activateForm.level]
  
  try {
    await ElMessageBox.confirm(
      `会员：${foundUser.value.nickname || '-'}（${getPlatform(foundUser.value)}）\n账号所属人：${activateForm.ownerRemark.trim()}\n` +
      (foundIsMember.value ? `确定给该账号开 1 天${activateForm.level >= 5 ? '原画质日试用（不扣流量）' : '日试用（送流量）'}吗？正在日试用的，时间往后加 1 天。\n` : `确定使用【${codeTypeName}】激活该用户为【${levelName}】吗？\n`) +
      `将消耗1个${quotaName}配额（当前: ${currentQuota}）`,
      '确认激活',
      { type: 'warning' }
    )
  } catch {
    return
  }
  
  activating.value = true
  try {
    const res = await activateUser({
      userId: foundUser.value.id,
      level: activateForm.level,
      codeType: activateForm.codeType,
      ownerRemark: activateForm.ownerRemark.trim(),
      remark: activateForm.remark
    })
    ElMessage.success(res.message || '激活成功')
    activateVisible.value = false
    loadMembers()
    loadQuota()  // 刷新配额
  } catch (e) {
    console.error(e)
  } finally {
    activating.value = false
  }
}

// 封禁/解封相关
const handleToggleBan = async (member) => {
  currentMember.value = member
  
  if (member.banned) {
    // 解封
    try {
      await ElMessageBox.confirm(
        `确定要解封用户 ${member.nickname || '该用户'} 吗？`,
        '确认解封',
        { type: 'warning' }
      )
      
      const res = await toggleBan(member.id, { ban: false })
      ElMessage.success(res.message || '解封成功')
      loadMembers()
    } catch (e) {
      if (e !== 'cancel') console.error(e)
    }
  } else {
    // 封禁 - 弹出对话框
    banForm.reason = ''
    banVisible.value = true
  }
}

const confirmBan = async () => {
  banning.value = true
  try {
    const res = await toggleBan(currentMember.value.id, {
      ban: true,
      reason: banForm.reason || undefined
    })
    ElMessage.success(res.message || '封禁成功')
    banVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    banning.value = false
  }
}

// §56.32 查看会员密码（明文密码随会员列表返回；无权限时后端不返回该字段、此按钮也不显示）
const handleViewPassword = (member) => {
  const login = member.passwordPlain || '（未记录）'
  const secondary = member.secondaryPasswordPlain || '（未记录）'
  ElMessageBox.alert(
    `登录密码：${login}\n二级密码：${secondary}`,
    `会员密码 - ${member.nickname || '该用户'}`,
    { confirmButtonText: '关闭', customStyle: { whiteSpace: 'pre-line' } }
  )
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
const handleResetPassword = async (member) => {
  try {
    const { value } = await ElMessageBox.prompt(
      `重置用户 "${member.nickname || member.username || '该用户'}" 的密码（一级密码和二级密码都会改成下面这个）`,
      '重置密码',
      {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        inputPlaceholder: '新密码 6-20 位，不能是 888888 这类',
        inputValidator: (v) => checkNewPassword(v, member.username)
      }
    )
    const newPassword = (value || '').trim()
    await resetMemberPassword(member.id, { newPassword })
    ElMessage.success(`密码重置成功，新密码为 ${newPassword}`)
  } catch (e) {
    if (e !== 'cancel') {
      console.error(e)
      ElMessage.error(e.message || '重置失败')
    }
  }
}

// 设备重置下拉：重置设备覆盖 / 重置芯片 / 退出程序（总后台下放的「重置设备覆盖」权限范围）
const handleDeviceOp = async (cmd, member) => {
  const name = member.nickname || '该用户'
  if (cmd === 'resetOverride') {
    if (await resetOverride(member, name)) loadMembers()   // 设备号被清空，刷新这一行
  } else if (cmd === 'resetChip') {
    await resetChip(member, name)
  } else if (cmd === 'exitApp') {
    await exitApp(member, name)
  }
}

// 等级修改相关
const showChangeLevelDialog = (member) => {
  currentMember.value = member
  changeLevelForm.level = member.activationLevel || 0
  changeLevelForm.activationCode = ''
  changeLevelVisible.value = true
}

const handleChangeLevel = async () => {
  if (changeLevelForm.level > 0 && !changeLevelForm.activationCode) {
    ElMessage.error('请输入激活码')
    return
  }
  
  const levelName = getLevelName(changeLevelForm.level)
  
  try {
    await ElMessageBox.confirm(
      `确定要将用户 ${currentMember.value.nickname || '该用户'}（${getPlatform(currentMember.value)}）的等级修改为 ${levelName} 吗？`,
      '确认修改',
      { type: 'warning' }
    )
  } catch {
    return
  }
  
  changing.value = true
  try {
    const res = await changeMemberLevel(currentMember.value.id, {
      level: changeLevelForm.level,
      activationCode: changeLevelForm.activationCode || undefined
    })
    ElMessage.success(res.message || '修改成功')
    changeLevelVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    changing.value = false
  }
}

// ==================== 升级相关 ====================

// 显示升级码升级对话框（列表中的升级按钮）
const showUpgradeCodeDialog = (member) => {
  currentMember.value = member
  upgradeCodeForm.upgradeCode = ''
  upgradeCodeVisible.value = true
}

// 使用升级码升级
const handleUpgradeWithCode = async () => {
  if (!upgradeCodeForm.upgradeCode) {
    ElMessage.error('请输入升级码')
    return
  }
  
  try {
    await ElMessageBox.confirm(
      `确定要使用升级码升级用户 ${currentMember.value.nickname || '该用户'}（${getPlatform(currentMember.value)}）吗？`,
      '确认升级',
      { type: 'warning' }
    )
  } catch {
    return
  }
  
  upgrading.value = true
  try {
    const res = await upgradeWithCode({
      userId: currentMember.value.id,
      upgradeCode: upgradeCodeForm.upgradeCode
    })
    ElMessage.success(res.message || '升级成功')
    upgradeCodeVisible.value = false
    loadMembers()
  } catch (e) {
    console.error(e)
    ElMessage.error(e.message || '升级失败')
  } finally {
    upgrading.value = false
  }
}

// 显示后台升级对话框
const showUpgradeDialog = () => {
  upgradeForm.nickname = ''
  upgradeForm.level = null
  foundUpgradeUser.value = null
  loadQuota() // 加载最新配额
  upgradeVisible.value = true
}

// 搜索要升级的用户
const searchUpgradeUser = async () => {
  if (!upgradeForm.nickname) {
    ElMessage.warning('请输入用户昵称')
    return
  }
  
  searchingUpgrade.value = true
  try {
    const res = await searchUser(upgradeForm.nickname)
    foundUpgradeUser.value = res
    upgradeForm.level = null
    
    if (res.activated !== 1) {
      ElMessage.warning('该用户未激活，无法升级')
    } else if (res.activationLevel >= maxLevelOf(res)) {
      ElMessage.warning('该用户已是最高等级，无法继续升级')
    } else {
      ElMessage.success('找到用户，请选择升级等级')
    }
  } catch (e) {
    console.error(e)
    foundUpgradeUser.value = null
    ElMessage.error(e.message || '搜索失败')
  } finally {
    searchingUpgrade.value = false
  }
}

// 后台直接升级用户
const handleUpgradeUser = async () => {
  if (!foundUpgradeUser.value || foundUpgradeUser.value.activated !== 1) {
    ElMessage.warning('请先搜索已激活用户')
    return
  }
  if (!upgradeForm.level) {
    ElMessage.warning('请选择升级等级')
    return
  }
  
  // 获取对应等级的升级码信息（用于显示）
  const upgradeQuotaMap = isOtgUser(foundUpgradeUser.value) ? {
    2: { quota: quota.otgUpgrade2, name: 'OTG-2升级码' },
    3: { quota: quota.otgUpgrade3, name: 'OTG-3升级码' },
    4: { quota: quota.otgUpgrade4, name: 'OTG-4升级码' }
  } : {
    2: { quota: quota.upgradeHd, name: '超清升级码' },
    3: { quota: quota.upgradeFhd, name: '超高清升级码' },
    4: { quota: quota.upgrade4k, name: '超高帧升级码' },
    5: { quota: quota.upgradeLv5, name: LEVEL_NAMES[5] + '升级码' }
  }
  const targetQuota = upgradeQuotaMap[upgradeForm.level]
  if (!targetQuota) {
    ElMessage.error('该账号不能升到这个等级，请重新选择')
    return
  }
  const targetLevel = getLevelName(upgradeForm.level)
  const fromLevel = foundUpgradeUser.value.activationLevel || 0
  const skipText = upgradeForm.level - fromLevel > 1 ? `（越级：${getLevelName(fromLevel)} → ${targetLevel}，只扣 1 张${targetQuota.name}）` : ''
  
  try {
    await ElMessageBox.confirm(
      `确定要将用户 ${foundUpgradeUser.value.nickname || '该用户'}（${getPlatform(foundUpgradeUser.value)}）升级为 ${targetLevel} 吗？${skipText}\n\n` +
      `• 如果有已生成的${targetQuota.name}，将优先使用\n` +
      `• 如果没有，将自动生成并消耗1个配额\n` +
      `• 当前${targetQuota.name}配额: ${targetQuota.quota}`,
      '确认升级',
      { type: 'warning' }
    )
  } catch {
    return
  }
  
  upgrading.value = true
  try {
    const res = await upgradeUser({
      userId: foundUpgradeUser.value.id,
      level: upgradeForm.level
    })
    // 显示详细信息
    let msg = res.message || '升级成功'
    if (res.upgradeCode) {
      msg += `\n使用升级码: ${res.upgradeCode}`
      if (res.autoGenerated) {
        msg += ' (自动生成)'
      }
    }
    ElMessage.success(msg)
    upgradeVisible.value = false
    loadMembers()
    loadQuota() // 刷新配额
  } catch (e) {
    console.error(e)
    ElMessage.error(e.message || '升级失败')
  } finally {
    upgrading.value = false
  }
}

// ==================== 备注相关 ====================

// 显示备注对话框
const showRemarkDialog = (member) => {
  currentMember.value = member
  remarkForm.ownerRemark = member.ownerRemark || ''
  remarkForm.remark = member.remark || ''
  remarkDialogVisible.value = true
}

// 保存备注
const handleSetRemark = async () => {
  settingRemark.value = true
  try {
    // 账号所属人备注是单独的接口，改过才存
    const owner = remarkForm.ownerRemark.trim()
    if (owner !== (currentMember.value.ownerRemark || '')) {
      await setMemberOwnerRemark(currentMember.value.id, { ownerRemark: owner })
      currentMember.value.ownerRemark = owner
    }
    const res = await setMemberRemark(currentMember.value.id, {
      remark: remarkForm.remark || ''
    })
    ElMessage.success(res.message || '备注设置成功')
    remarkDialogVisible.value = false
    // 更新本地数据
    const member = members.value.find(m => m.id === currentMember.value.id)
    if (member) {
      member.remark = remarkForm.remark || ''
      member.ownerRemark = owner
    }
  } catch (e) {
    console.error(e)
  } finally {
    settingRemark.value = false
  }
}

// ==================== 过户 ====================

const ownerTransferVisible = ref(false)
const ownerTransferring = ref(false)
const ownerTransferForm = reactive({ staff: '', account: '', remark: '' })
const ownerTransferTo = computed(() => ownerTransferForm.staff || ownerTransferForm.account.trim())
// 开了过户权限；没开的也能在自己的子帐户之间换（后端 AgentTransferService.canTransfer 同一口径）
const canOwnerTransfer = computed(() => userStore.hasPerm('permOwnerTransfer') || userStore.hasPerm('canManageSubAccounts'))
const tableRef = ref()
const selectedMembers = ref([])
const transferMembers = ref([])
const transferNames = computed(() => {
  const names = transferMembers.value.map(m => m.nickname || '-')
  return names.slice(0, 5).join('、') + (names.length > 5 ? ` 等 ${names.length} 个` : '')
})
// 靠「过户·全网」选进来的，确认时提醒一句
const transferForeignCount = computed(() => transferMembers.value.filter(m => m.transferForeign === true).length)
const staffOptions = ref([])

const showOwnerTransferDialog = async (rows) => {
  transferMembers.value = [...rows]
  Object.assign(ownerTransferForm, { staff: '', account: '', remark: '' })
  ownerTransferVisible.value = true
  if (!userStore.hasPerm('canManageSubAccounts')) return
  try {
    const subs = (await getSubAccountOptions()).filter(s => s.enabled).map(s => ({ value: s.username, label: s.name }))
    staffOptions.value = subs.length || userStore.hasPerm('permOwnerTransferAll') ? [...subs, { value: userStore.userInfo.username, label: '二级代理本人' }] : []
  } catch (e) {
    staffOptions.value = []
  }
}

// 先让后端核对帐户，把对方昵称亮出来确认，防止输错一个字过给别人
const handleOwnerTransfer = async () => {
  const account = ownerTransferTo.value
  if (!account || ownerTransferring.value) return
  ownerTransferring.value = true
  try {
    const target = await checkOwnerTransferTarget(account)
    const targetName = (target.subAccount ? (target.sameAgent ? '子帐户 ' : `${target.agentName} 的子帐户 `) : '')
      + (target.nickname && target.nickname !== target.username ? `${target.nickname}（${target.username}）` : target.username)
    try {
      await ElMessageBox.confirm(
        `确定把 ${transferNames.value} 过户给 ${targetName} 吗？${transferForeignCount.value ? `其中 ${transferForeignCount.value} 个现在不在你名下。` : ''}${target.sameAgent ? '过户后在你名下，归对方管。' : '过户后就不在你名下了，自己不能撤回。'}`,
        '确认过户',
        { type: 'warning', confirmButtonText: '确认过户', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
    const res = await submitOwnerTransfer({ ids: transferMembers.value.map(m => m.id), account: target.username, remark: ownerTransferForm.remark.trim() })
    ElMessage.success(res.message || '过户成功')
    ownerTransferVisible.value = false
    tableRef.value?.clearSelection()
    loadMembers()
  } catch (e) {
    console.error(e)
  } finally {
    ownerTransferring.value = false
  }
}

// ==================== §59 移机记录（账本） ====================

const transferChainVisible = ref(false)
const transferChainLoading = ref(false)
const transferChain = ref(null)

const showTransferChainDialog = async (member) => {
  transferChain.value = null
  transferChainVisible.value = true
  transferChainLoading.value = true
  try {
    transferChain.value = await getMemberTransferChain(member.id)
  } catch (e) {
    console.error(e)
    ElMessage.error(e.message || '加载移机记录失败')
    transferChainVisible.value = false
  } finally {
    transferChainLoading.value = false
  }
}

const getLevelType = (level) => {
  const types = { 0: 'info', 1: '', 2: 'info', 3: 'success', 4: 'warning' }
  return types[level] || 'info'
}

const getLevelName = (level) => {
  const names = { 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: LEVEL_NAMES[5] }
  return names[level] || '试用'
}

// §104 平台类型：与后端 TransferService.platformClass 同口径——
//   叫法和用户管理 / 移机页一致：iOS / Android / Android-otg / Android-srt / Android-cs / Android-jfq
const getPlatform = (row) => {
  const id = (row?.deviceId || '').toLowerCase()
  if (!id) return '-'
  if (!id.startsWith('android')) return 'iOS'
  if (id.endsWith('otg')) return 'Android-otg'
  if (id.startsWith('androidsrt')) return 'Android-srt'
  if (id.startsWith('androidjfq')) return 'Android-jfq'
  if (id.startsWith('androidcs')) return 'Android-cs'
  return 'Android'
}

const isExpired = (dateStr) => {
  if (!dateStr) return false
  return new Date(dateStr) < new Date()
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const calcUsedDays = (row) => {
  if (!row.activationTime) return '0天'
  
  const start = new Date(row.activationTime)
  const now = new Date()
  const diffMs = now - start
  const diffDays = diffMs / (1000 * 60 * 60 * 24)
  
  const days = Math.max(1, Math.ceil(diffDays))
  return `${days}天`
}

const truncateId = (id) => {
  if (!id) return '-'
  if (id.length <= 12) return id
  return id.substring(0, 6) + '...' + id.substring(id.length - 4)
}

onMounted(() => {
  loadMembers()
})
</script>

<style scoped lang="scss">
.page-container {
  padding: 20px;
  
  h2 {
    margin-bottom: 5px;
  }
  
  .subtitle {
    color: #909399;
    margin-bottom: 20px;
  }
}

.action-card {
  margin-bottom: 15px;
}

.search-card {
  margin-bottom: 20px;
  
  :deep(.el-card__body) {
    padding-bottom: 8px;
  }
}

.pagination {
  margin-top: 20px;
  justify-content: flex-end;
}

// 操作列里的「设备重置」下拉：和前面的按钮同一行、同样间距
.device-ops {
  margin-left: 12px;
  vertical-align: middle;
}

.device-id {
  font-family: monospace;
  font-size: 12px;
  color: #909399;
  cursor: pointer;
}

.ip-text {
  font-family: monospace;
  font-size: 12px;
  color: #606266;
}

.expired {
  color: #f56c6c;
}

.form-tip {
  font-size: 12px;
  color: #909399;
  margin-top: 5px;
}

/* §59 移机记录账本 */
.chain-origin {
  margin-bottom: 16px;
  .origin-line { font-size: 13px; color: #606266; margin-top: 3px; }
}
.hop-main {
  font-size: 14px;
  font-weight: 600;
  .hop-arrow { margin: 0 8px; color: #409eff; }
  .hop-to { color: #409eff; }
}
.hop-sub {
  font-size: 12px;
  color: #909399;
  margin-top: 3px;
}
</style>
