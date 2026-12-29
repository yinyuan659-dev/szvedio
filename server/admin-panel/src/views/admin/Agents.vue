<template>
  <div class="page-container">
    <h2 class="page-title">客户管理</h2>
    
    <div class="table-header">
      <el-button type="primary" @click="showCreateDialog">
        <el-icon><Plus /></el-icon>
        添加客户
      </el-button>
    </div>
    
    <el-table :data="agents" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="username" label="账号" width="100" />
      <el-table-column prop="nickname" label="昵称" width="100" />
      <el-table-column prop="phone" label="电话" width="120" />
      <el-table-column label="备注" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.remark">{{ row.remark }}</span>
          <span v-else style="color: #c0c4cc;">-</span>
        </template>
      </el-table-column>
      <el-table-column label="高清" width="60">
        <template #default="{ row }">
          <span class="quota-sd">{{ row.quotaSd || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超清" width="60">
        <template #default="{ row }">
          <span class="quota-hd">{{ row.quotaHd || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超高清" width="70">
        <template #default="{ row }">
          <span class="quota-fhd">{{ row.quotaFhd || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超高帧" width="70">
        <template #default="{ row }">
          <span class="quota-4k">{{ row.quota4k || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="LEVEL_NAMES[5]" width="80">
        <template #default="{ row }">
          <span class="quota-4k">{{ row.quotaLv5 || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超清升级" width="80">
        <template #default="{ row }">
          <span class="quota-upgrade-hd">{{ row.quotaUpgradeHd || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超高清升级" width="90">
        <template #default="{ row }">
          <span class="quota-upgrade-fhd">{{ row.quotaUpgradeFhd || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="超高帧升级" width="90">
        <template #default="{ row }">
          <span class="quota-upgrade-4k">{{ row.quotaUpgrade4k || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="LEVEL_NAMES[5] + '升级'" width="100">
        <template #default="{ row }">
          <span class="quota-upgrade-4k">{{ row.quotaUpgradeLv5 || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="日试用" width="70">
        <template #default="{ row }">
          <span class="quota-daily">{{ row.quotaDailyTrial || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="移机" width="60">
        <template #default="{ row }">
          <span class="quota-transfer">{{ row.quotaTransfer || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="PC至尊" width="80">
        <template #default="{ row }">
          <span class="quota-pc-supreme">{{ row.quotaPcSupreme || 0 }}</span>
        </template>
      </el-table-column>
      <!-- OTG 等级码配额 OTG-1~OTG-4（quotaType=13~16，实体自动带 quotaOtg1~4） -->
      <el-table-column label="OTG 1/2/3/4" width="110">
        <template #default="{ row }">
          <span class="quota-otg">{{ row.quotaOtg1 || 0 }}/{{ row.quotaOtg2 || 0 }}/{{ row.quotaOtg3 || 0 }}/{{ row.quotaOtg4 || 0 }}</span>
        </template>
      </el-table-column>
      <!-- OTG 升级码配额 OTG-2~OTG-4（quotaType=20~22，实体自动带 quotaOtgUpgrade2~4） -->
      <el-table-column label="OTG升级 2/3/4" width="115">
        <template #default="{ row }">
          <span class="quota-otg">{{ row.quotaOtgUpgrade2 || 0 }}/{{ row.quotaOtgUpgrade3 || 0 }}/{{ row.quotaOtgUpgrade4 || 0 }}</span>
        </template>
      </el-table-column>
      <!-- PC原画质配额（quotaType=19，代理给 PC 账号开通 PC原画质扣 1 个） -->
      <el-table-column label="PC原画质" width="85">
        <template #default="{ row }">
          <span class="quota-pc-supreme">{{ row.quotaPcOriginal || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="管理权限" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.canManageAgents" type="success" size="small">已开启</el-tag>
          <el-tag v-else type="info" size="small">未开启</el-tag>
        </template>
      </el-table-column>
      <!-- §56.10 移机权限（默认开启；关闭后该代理移机入口隐藏、接口拒绝） -->
      <el-table-column label="移机权限" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.canTransfer !== false" type="success" size="small">已开启</el-tag>
          <el-tag v-else type="info" size="small">已关闭</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="70">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
            {{ row.status === 1 ? '正常' : '禁用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="创建时间" width="160">
        <template #default="{ row }">
          {{ formatDate(row.createdAt) }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="620" fixed="right">
        <template #default="{ row }">
          <el-button type="primary" size="small" @click="showQuotaDialog(row)">
            分配配额
          </el-button>
          <el-button size="small" @click="editRemark(row)">
            备注
          </el-button>
          <el-button type="info" size="small" @click="$router.push(`/agents/${row.id}`)">
            详情
          </el-button>
          <el-button type="warning" size="small" @click="showResetPasswordDialog(row)">
            重置密码
          </el-button>
          <el-button size="small" @click="showPermissionDialog(row)">
            权限
          </el-button>
          <el-button size="small" @click="showSubAccounts(row)">
            子帐户
          </el-button>
          <el-button 
            :type="row.status === 1 ? 'danger' : 'success'" 
            size="small"
            @click="toggleStatus(row)"
          >
            {{ row.status === 1 ? '禁用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    
    <!-- 创建客户对话框 -->
    <el-dialog v-model="createDialogVisible" title="添加客户" width="450px">
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="80px">
        <el-form-item label="账号" prop="username">
          <el-input v-model="createForm.username" placeholder="登录账号" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="createForm.password" type="password" placeholder="登录密码" show-password />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="createForm.nickname" placeholder="客户昵称" />
        </el-form-item>
        <el-form-item label="电话" prop="phone">
          <el-input v-model="createForm.phone" placeholder="联系电话" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreate">确定</el-button>
      </template>
    </el-dialog>
    
    <!-- 分配/扣减配额对话框 -->
    <el-dialog v-model="quotaDialogVisible" :title="quotaForm.amount >= 0 ? '分配配额' : '扣减配额'" width="500px">
      <el-form ref="quotaFormRef" :model="quotaForm" :rules="quotaRules" label-width="80px">
        <el-form-item label="客户">
          <el-input :value="currentAgent?.nickname || currentAgent?.username" disabled />
        </el-form-item>
        <el-form-item label="操作">
          <el-radio-group v-model="quotaAction" @change="handleQuotaActionChange">
            <el-radio-button label="add">增加配额</el-radio-button>
            <el-radio-button label="reduce">减少配额</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="类型" prop="quotaType">
          <el-select v-model="quotaForm.quotaType" placeholder="请选择配额类型" style="width: 100%">
            <el-option-group label="普通激活码">
              <el-option :value="1" label="高清配额 (等级1)" />
              <el-option :value="2" label="超清配额 (等级2)" />
              <el-option :value="3" label="超高清配额 (等级3)" />
              <el-option :value="4" label="超高帧配额 (等级4)" />
              <el-option :value="17" :label="LEVEL_NAMES[5] + '配额 (等级5)'" />
            </el-option-group>
            <el-option-group label="升级码（4种等级）">
              <el-option :value="5" label="超清升级码 (升到2级)" />
              <el-option :value="6" label="超高清升级码 (升到3级)" />
              <el-option :value="7" label="超高帧升级码 (升到4级)" />
              <el-option :value="18" :label="LEVEL_NAMES[5] + '升级码 (升到5级)'" />
            </el-option-group>
            <el-option-group label="OTG 等级码（只能在 OTG 专版用）">
              <el-option :value="13" label="OTG-1 高清" />
              <el-option :value="14" label="OTG-2 超清" />
              <el-option :value="15" label="OTG-3 超高清" />
              <el-option :value="16" label="OTG-4 超高帧" />
            </el-option-group>
            <el-option-group label="OTG 升级码（OTG 专版账号升级用，可越级）">
              <el-option :value="20" label="OTG-2 升级码 (升到 OTG-2)" />
              <el-option :value="21" label="OTG-3 升级码 (升到 OTG-3)" />
              <el-option :value="22" label="OTG-4 升级码 (升到 OTG-4)" />
            </el-option-group>
            <el-option-group label="其他特殊码">
              <el-option :value="8" label="日试用码配额 (1天)" />
              <el-option :value="9" label="移机码配额" />
            </el-option-group>
            <el-option-group label="PC端配额">
              <el-option :value="10" label="PC至尊版配额" />
              <el-option :value="19" label="PC原画质配额" />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="数量" prop="amount">
          <el-input-number v-model="quotaForm.amount" :min="1" :max="10000" />
          <span v-if="quotaAction === 'reduce'" style="color: #e6a23c; margin-left: 10px; font-size: 12px;">
            将从该客户扣减 {{ quotaForm.amount }} 个配额
          </span>
        </el-form-item>
        <el-form-item label="备注" prop="reason">
          <el-input v-model="quotaForm.reason" :placeholder="quotaAction === 'reduce' ? '扣减原因（可选）' : '可选'" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="quotaDialogVisible = false">取消</el-button>
        <el-button :type="quotaAction === 'reduce' ? 'warning' : 'primary'" :loading="submitting" @click="handleAllocateQuota">
          {{ quotaAction === 'reduce' ? '确认扣减' : '确认分配' }}
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 子帐户（登录 iOS 管理端用） -->
    <el-dialog v-model="subAccountVisible" :title="`子帐户 - ${currentAgent?.nickname || currentAgent?.username || ''}`" width="1080px" destroy-on-close>
      <SubAccountPanel v-if="currentAgent" :api="subAccountApi" :agent-id="currentAgent.id" />
    </el-dialog>

    <!-- 重置密码对话框 -->
    <el-dialog v-model="resetPasswordDialogVisible" title="重置密码" width="400px">
      <el-form ref="resetPasswordFormRef" :model="resetPasswordForm" :rules="resetPasswordRules" label-width="80px">
        <el-form-item label="客户">
          <el-input :value="currentAgent?.nickname || currentAgent?.username" disabled />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="resetPasswordForm.newPassword" type="password" placeholder="新密码" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetPasswordDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleResetPassword">确定</el-button>
      </template>
    </el-dialog>
    
    <!-- 权限设置对话框 -->
    <el-dialog v-model="permissionDialogVisible" title="权限设置" width="700px">
      <el-form label-width="120px">
        <el-form-item label="客户">
          <el-input :value="currentAgent?.nickname || currentAgent?.username" disabled />
        </el-form-item>
        <el-form-item label="代理管理权限">
          <el-switch
            v-model="permissionForm.canManageAgents"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            开启后，该客户可以查看管理列表中其他代理的配额数据，并向其转移配额
          </div>
        </el-form-item>
        <!-- §56.10 移机权限开关 -->
        <el-form-item label="移机权限">
          <el-switch
            v-model="permissionForm.canTransfer"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            开启后，该代理可使用「执行移机 / 移机码」；关闭则移机入口隐藏、接口拒绝。全网/三端见下方两个独立开关
          </div>
        </el-form-item>
        <!-- §94 全网移机 / 三端移机：总后台「客户管理→权限」按单个子代理开/关，默认关闭 -->
        <el-form-item label="全网移机">
          <el-switch
            v-model="permissionForm.canTransferGlobal"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认关闭。开启后可移任意设备端用户；关闭则只能移自己代理范围内的用户
          </div>
        </el-form-item>
        <el-form-item label="三端移机">
          <el-switch
            v-model="permissionForm.canTransferCrossPlatform"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认关闭。开启后可跨 iOS / Android / OTG 移机；关闭则三端硬隔离（只能同端互移）
          </div>
        </el-form-item>
        <!-- 总后台功能下放给子代理（默认全关；开了子代理后台出现对应菜单，和总后台同一页面、能看能改） -->
        <el-divider content-position="left">总后台功能下放</el-divider>
        <el-form-item label="重置设备覆盖">
          <el-radio-group v-model="permissionForm.permResetOverride">
            <el-radio-button :value="0">无</el-radio-button>
            <el-radio-button :value="1">名下设备</el-radio-button>
            <el-radio-button :value="2">全网</el-radio-button>
          </el-radio-group>
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">子代理后台「用户节点」页：名下 = 本代理激活码开通的 iOS 账号</div>
        </el-form-item>
        <el-form-item label="推流节点设置">
          <el-radio-group v-model="permissionForm.permStreamNode">
            <el-radio-button :value="0">无</el-radio-button>
            <el-radio-button :value="1">名下 + 未激活</el-radio-button>
            <el-radio-button :value="2">全网</el-radio-button>
          </el-radio-group>
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">给账号指定 SRS / SRT 推流节点；名下 + 未激活 = 只能搜到并设置本代理开通的和未激活的账号</div>
        </el-form-item>
        <el-form-item :label="'开通' + LEVEL_NAMES[5]">
          <el-radio-group v-model="permissionForm.permLv5Scope">
            <el-radio-button :value="1">名下</el-radio-button>
            <el-radio-button :value="2">全网</el-radio-button>
          </el-radio-group>
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">子代理会员管理里激活 / 改等级 / 升级到第 5 级（含{{ LEVEL_NAMES[5] }}测试日卡）。全网 = 另外可开不在任何代理名下的账号（激活后归该代理）；别的代理名下的会员：只有「升级」能升到第 5 级（归属不变，还需开下面的「升级·全网」），激活 / 改等级始终不能开。1~4 级不受影响</div>
        </el-form-item>
        <el-form-item label="充值·全网">
          <el-switch v-model="permissionForm.canRechargeAllMembers" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">子代理「流量」页的「充值流量」。默认仅名下：只能给自己名下的会员充；开启后可给任何会员充，流量仍从该代理自己的余额扣、不透支，充值不改变会员归属</div>
        </el-form-item>
        <el-form-item label="留言管理">
          <el-switch v-model="permissionForm.permMessages" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">全网留言可看、可回复（回复人显示代理昵称）</div>
        </el-form-item>
        <el-form-item label="运营配置">
          <el-switch v-model="permissionForm.permAppOps" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">邀请活动 / 广告管理 / 整形子进程 / App配置 全部可看可改（全网生效）</div>
        </el-form-item>
        <el-form-item label="登录推流方式">
          <el-switch v-model="permissionForm.permLoginMode" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">iOS / Android 主登录按钮走 SRS 还是 SRT（全网生效）；不开子代理看不到</div>
        </el-form-item>
        <el-form-item label="子帐户管理">
          <el-switch v-model="permissionForm.canManageSubAccounts" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">默认开启：该代理可在自己后台开子帐户（登录 iOS 管理端用）并分配权限，子帐户的权限不会超过该代理自己的。关闭后只有总后台能开，已开的子帐户不受影响</div>
        </el-form-item>
        <el-form-item label="修改PC账号">
          <el-switch v-model="permissionForm.permPcRename" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">「PC激活码」页搜到的 PC 账号可改登录名 / 昵称（可顺带改登录密码），应对泄露的 PC 账号；全网 PC 账号，改账号或密码后旧账号立即下线</div>
        </el-form-item>
        <el-form-item label="查看PC密码">
          <el-radio-group v-model="permissionForm.permPcPassword">
            <el-radio-button :value="0">无</el-radio-button>
            <el-radio-button :value="1">名下</el-radio-button>
            <el-radio-button :value="2">全网</el-radio-button>
          </el-radio-group>
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">默认无。PC 账号的登录密码、二级密码（用户开启了才有）；名下 = 该代理开通 / 操作过的 PC 账号，全网 = 搜得到的都能看</div>
        </el-form-item>
        <el-form-item label="过户">
          <el-switch v-model="permissionForm.permOwnerTransfer" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">默认关闭。开启后该代理可把自己名下的会员转给别的二级代理或对方的子帐户（在自己的子帐户之间换不用开这个；和用户管理里的「转让」一样，只改归属）。对方帐户要手动输入，看不到其他代理；它的子帐户也能用，由该代理再分配</div>
        </el-form-item>
        <el-form-item label="过户·全网">
          <el-switch v-model="permissionForm.permOwnerTransferAll" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">默认仅名下：只能过户自己名下的会员。开启后，别的代理名下的、没有归属的会员也能过户，包括过到它自己名下，请谨慎开启。需同时开启「过户」</div>
        </el-form-item>
        <el-form-item label="SRT 节点管理">
          <el-switch v-model="permissionForm.permSrtNodes" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="SRT 参数设置">
          <el-switch v-model="permissionForm.permSrtParams" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="SRS 节点管理">
          <el-switch v-model="permissionForm.permSrsNodes" active-text="开启" inactive-text="关闭" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">以上三项都是全网生效的设置，开了能看能改</div>
        </el-form-item>
        <el-divider />
        <!-- §56.29 会员管理 / 操作日志 菜单权限开关 -->
        <el-form-item label="会员管理权限">
          <el-switch
            v-model="permissionForm.canManageMembers"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，该代理（子代理）代理后台不显示「会员管理」菜单、路由也会拦截
          </div>
        </el-form-item>
        <el-form-item label="操作日志权限">
          <el-switch
            v-model="permissionForm.canViewOperationLogs"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，该代理（子代理）代理后台不显示「操作日志」菜单、路由也会拦截
          </div>
        </el-form-item>
        <!-- §56.32 查看会员密码 / 搜索会员 / 重置会员 权限开关 -->
        <el-form-item label="查看会员密码">
          <el-switch
            v-model="permissionForm.canViewMemberPassword"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，会员管理不显示「密码」按钮，且后端不再向该代理返回会员明文密码
          </div>
        </el-form-item>
        <!-- §127 查看全部会员密码（默认关） -->
        <el-form-item label="查看密码·全网">
          <el-switch
            v-model="permissionForm.canViewAllMemberPassword"
            active-text="全网"
            inactive-text="仅名下"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：只能看自己激活码开通的会员的密码（搜索到别人的会员不显示密码）；开启后可看全部。需同时开启「查看会员密码」
          </div>
        </el-form-item>
        <!-- §58 「搜索会员」开关撤下：搜索降为基本功能（恒可用、全网搜索），改为「会员列表」等细分权限 -->
        <el-form-item label="重置会员">
          <el-switch
            v-model="permissionForm.canResetMembers"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，会员管理不显示「重置密码」按钮，接口也会拒绝重置
          </div>
        </el-form-item>
        <!-- 重置密码 / 备注 / 封禁 / 移机记录 的全网范围（默认仅名下，每项单独开；走 extra-permissions） -->
        <el-form-item label="重置密码·全网">
          <el-switch v-model="permissionForm.canResetAllMembers" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：只能重置自己名下会员的密码（名下 = 当前激活码是该代理的，或用过该代理的 SRT码）；开启后可重置任何会员。需同时开启「重置会员」
          </div>
        </el-form-item>
        <el-form-item label="会员列表">
          <el-switch
            v-model="permissionForm.canViewMemberList"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，会员管理不展示会员列表，只能通过搜索找到具体会员后操作
          </div>
        </el-form-item>
        <el-form-item label="升级会员">
          <el-switch
            v-model="permissionForm.canUpgradeMembers"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，操作列不显示「升级」按钮
          </div>
        </el-form-item>
        <el-form-item label="升级·全网">
          <el-switch v-model="permissionForm.canUpgradeAllMembers" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：升级 / 改等级 / 后台升级只能对自己名下的会员（名下 = 当前激活码是该代理的，或用过该代理的 SRT码）；开启后可升任何会员。需配合「升级会员」「改等级」开关。升到第 5 级另需把上面「开通{{ LEVEL_NAMES[5] }}」设为全网。后台激活/开通不受此限
          </div>
        </el-form-item>
        <el-form-item label="改等级">
          <el-switch
            v-model="permissionForm.canChangeMemberLevel"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，操作列不显示「改等级」按钮，接口也会拒绝
          </div>
        </el-form-item>
        <el-form-item label="备注会员">
          <el-switch
            v-model="permissionForm.canRemarkMembers"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，操作列不显示「备注」按钮，接口也会拒绝
          </div>
        </el-form-item>
        <el-form-item label="备注·全网">
          <el-switch v-model="permissionForm.canRemarkAllMembers" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：只能给自己名下的会员写备注；开启后可备注任何会员。需同时开启「备注会员」
          </div>
        </el-form-item>
        <el-form-item label="封禁会员">
          <el-switch
            v-model="permissionForm.canBanMembers"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，操作列不显示「封禁/解封」按钮，接口也会拒绝
          </div>
        </el-form-item>
        <el-form-item label="封禁·全网">
          <el-switch v-model="permissionForm.canBanAllMembers" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：只能封禁 / 解封自己名下的会员；开启后可封禁任何会员。需同时开启「封禁会员」
          </div>
        </el-form-item>
        <el-form-item label="移机记录">
          <el-switch
            v-model="permissionForm.canViewTransferLog"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            关闭后，会员管理操作列不显示「移机记录」按钮，查链接口也会拒绝
          </div>
        </el-form-item>
        <el-form-item label="移机记录·全网">
          <el-switch v-model="permissionForm.canViewAllTransferLog" active-text="全网" inactive-text="仅名下" />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认仅名下：只能看自己名下会员的移机记录；开启后可看任何会员的。需同时开启「移机记录」
          </div>
        </el-form-item>
        <!-- §59d PC端等级修改 / 延长等级时间（默认关闭，显式开通才可用） -->
        <el-form-item label="PC端等级修改">
          <el-switch
            v-model="permissionForm.canChangePcLevel"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认关闭。开启后，代理可在「PC端激活码管理→PC用户升级」直接修改PC账号等级（豪华/至尊+时长，不消耗配额）
          </div>
        </el-form-item>
        <el-form-item label="延长等级时间">
          <el-switch
            v-model="permissionForm.canChangePcExpire"
            active-text="开启"
            inactive-text="关闭"
          />
          <div style="font-size: 12px; color: #909399; margin-top: 5px;">
            默认关闭。开启后，代理可直接修改PC账号的等级到期时间（延长/缩短）
          </div>
        </el-form-item>
      </el-form>

      <!-- 管理代理列表 (权限开启时显示) -->
      <div v-if="permissionForm.canManageAgents" style="margin-top: 10px;">
        <el-divider content-position="left">
          <el-icon><UserFilled /></el-icon>
          管理的代理列表
        </el-divider>

        <!-- 添加代理（多选） -->
        <div style="display: flex; gap: 10px; margin-bottom: 15px;">
          <el-select
            v-model="addAgentIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            placeholder="选择要添加的代理（可多选）"
            style="flex: 1"
            :loading="availableLoading"
          >
            <el-option
              v-for="a in availableAgents"
              :key="a.id"
              :label="(a.nickname || a.username) + ' (' + a.username + ')'"
              :value="a.id"
            />
          </el-select>
          <el-button type="success" :loading="managedSubmitting" @click="handleAddManagedAgents" :disabled="addAgentIds.length === 0">
            <el-icon><Plus /></el-icon>
            添加
          </el-button>
          <el-button @click="loadAvailableAgents" :loading="availableLoading">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </div>

        <!-- 已管理的代理列表 -->
        <el-table :data="managedAgentsList" v-loading="managedLoading" size="small" stripe max-height="300">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="username" label="账号" width="100" />
          <el-table-column prop="nickname" label="昵称" width="100" />
          <el-table-column prop="phone" label="电话" width="120" />
          <el-table-column label="状态" width="70">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
                {{ row.status === 1 ? '正常' : '禁用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="80">
            <template #default="{ row }">
              <el-popconfirm title="确定移除该代理？" @confirm="handleRemoveManagedAgent(row.id)">
                <template #reference>
                  <el-button type="danger" size="small" link>移除</el-button>
                </template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!managedLoading && managedAgentsList.length === 0" description="暂未添加代理" :image-size="60" />
      </div>

      <template #footer>
        <el-button type="primary" @click="handleSavePermission">完成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { LEVEL_NAMES } from '@/utils/levels'
import { ref, reactive, onMounted, watch, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import SubAccountPanel from '@/components/SubAccountPanel.vue'
import { getSubAccounts, createSubAccount, updateSubAccount, resetSubAccountPassword, deleteSubAccount, previewSubAccountHandover, handoverSubAccount, getAgents, createAgent, updateAgent, allocateQuota, resetAgentPassword, setAgentManagePermission, setAgentTransferPermission, setAgentManageMembersPermission, setAgentViewLogsPermission, setAgentViewMemberPasswordPermission, setAgentViewAllMemberPasswordPermission, setAgentResetMembersPermission, setAgentViewMemberListPermission, setAgentUpgradeMembersPermission, setAgentChangeMemberLevelPermission, setAgentRemarkMembersPermission, setAgentBanMembersPermission, setAgentViewTransferLogPermission, setAgentChangePcLevelPermission, setAgentChangePcExpirePermission, setAgentTransferGlobalPermission, setAgentTransferCrossPlatformPermission, setAgentExtraPermissions, setAgentRemark, getAgentManagedAgents, addManagedAgentByAdmin, removeManagedAgentByAdmin, getAvailableAgentsForManager } from '@/api/admin'

const loading = ref(false)
const submitting = ref(false)
const agents = ref([])

// 创建客户
const createDialogVisible = ref(false)
const createFormRef = ref()
const createForm = reactive({
  username: '',
  password: '',
  nickname: '',
  phone: ''
})
const createRules = {
  username: [{ required: true, message: '请输入账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

// 分配/扣减配额
const quotaDialogVisible = ref(false)
const quotaFormRef = ref()
const currentAgent = ref(null)
const quotaAction = ref('add')  // 'add' 增加, 'reduce' 减少
const quotaForm = reactive({
  quotaType: 1,
  amount: 10,
  reason: ''
})
const quotaRules = {
  quotaType: [{ required: true, message: '请选择配额类型', trigger: 'change' }],
  amount: [{ required: true, message: '请输入数量', trigger: 'blur' }]
}

const handleQuotaActionChange = () => {
  if (quotaForm.amount < 0) quotaForm.amount = Math.abs(quotaForm.amount)
}

// 重置密码
const resetPasswordDialogVisible = ref(false)
const resetPasswordFormRef = ref()
const resetPasswordForm = reactive({
  newPassword: ''
})
const resetPasswordRules = {
  newPassword: [{ required: true, message: '请输入新密码', trigger: 'blur' }]
}

// 子帐户
const subAccountVisible = ref(false)
const subAccountApi = {
  list: () => getSubAccounts(currentAgent.value.id),
  create: (data) => createSubAccount(currentAgent.value.id, data),
  update: updateSubAccount,
  resetPassword: resetSubAccountPassword,
  remove: deleteSubAccount,
  handoverPreview: previewSubAccountHandover,
  handover: handoverSubAccount
}
const showSubAccounts = (agent) => {
  currentAgent.value = agent
  subAccountVisible.value = true
}

// 权限设置
const permissionDialogVisible = ref(false)
const permissionForm = reactive({
  canManageAgents: false,
  canTransfer: true,   // §56.10 移机权限（默认开启）
  // §94 全网移机 / 三端移机（默认关闭，总后台客户管理→权限 按单个子代理开通）
  canTransferGlobal: false,
  canTransferCrossPlatform: false,
  // 总后台功能下放（默认关）：两个范围型 0 无 / 1 名下 / 2 全网
  permResetOverride: 0,
  permStreamNode: 0,
  // 开通第 5 级的范围：1 名下（默认）/ 2 全网（另可开不在任何代理名下的账号）
  permLv5Scope: 1,
  permMessages: false,
  permAppOps: false,
  permSrtNodes: false,
  permSrtParams: false,
  permSrsNodes: false,
  permLoginMode: false,
  permPcRename: false,
  permOwnerTransfer: false,      // 过户：把名下会员转给别的二级代理
  permOwnerTransferAll: false,   // 过户的全网范围（默认仅名下）
  permPcPassword: 0,             // 查看 PC 账号密码：0 无 / 1 名下 / 2 全网
  canManageSubAccounts: true,    // 子帐户管理（默认开启）
  // 重置密码 / 备注 / 封禁 / 移机记录 的全网范围（默认关 = 只能操作自己名下的会员，每项单独开）
  canResetAllMembers: false,
  canRemarkAllMembers: false,
  canBanAllMembers: false,
  canViewAllTransferLog: false,
  canUpgradeAllMembers: false,
  canRechargeAllMembers: false,  // 充值流量的全网范围（12-07，默认仅名下）
  canManageMembers: true,        // §56.29 会员管理（默认开启）
  canViewOperationLogs: true,    // §56.29 操作日志（默认开启）
  canViewMemberPassword: true,   // §56.32 查看会员密码（默认开启）
  canViewAllMemberPassword: false, // §127 查看全部会员密码（默认关闭）
  canResetMembers: true,         // §56.32 重置会员（默认开启）
  // §58 会员管理细分权限（默认开启）；§56.32 搜索会员开关已撤（搜索降为基本功能）
  canViewMemberList: true,
  canUpgradeMembers: true,
  canChangeMemberLevel: true,
  canRemarkMembers: true,
  canBanMembers: true,
  // §59 移机记录（追踪账本）查看权限
  canViewTransferLog: true,
  // §59d PC端等级修改 / 延长等级时间（默认关闭，NULL/undefined 视为关闭）
  canChangePcLevel: false,
  canChangePcExpire: false
})

// 管理代理列表
const managedAgentsList = ref([])
const managedLoading = ref(false)
const managedSubmitting = ref(false)
const availableAgents = ref([])
const availableLoading = ref(false)
const addAgentIds = ref([])
const permissionSaved = ref(false) // 标记权限是否已保存到后端

const loadManagedAgents = async () => {
  if (!currentAgent.value) return
  managedLoading.value = true
  try {
    managedAgentsList.value = await getAgentManagedAgents(currentAgent.value.id)
  } catch (e) {
    console.error(e)
    managedAgentsList.value = []
  } finally {
    managedLoading.value = false
  }
}

const loadAvailableAgents = async () => {
  if (!currentAgent.value) return
  availableLoading.value = true
  try {
    availableAgents.value = await getAvailableAgentsForManager(currentAgent.value.id)
  } catch (e) {
    console.error(e)
    availableAgents.value = []
  } finally {
    availableLoading.value = false
  }
}

const handleAddManagedAgents = async () => {
  if (addAgentIds.value.length === 0) return
  managedSubmitting.value = true
  let successCount = 0
  let failMsg = ''
  try {
    for (const agentId of addAgentIds.value) {
      try {
        await addManagedAgentByAdmin(currentAgent.value.id, { agentId })
        successCount++
      } catch (e) {
        failMsg = e.response?.data?.error || '添加失败'
      }
    }
    if (successCount > 0) {
      ElMessage.success(`成功添加 ${successCount} 个代理`)
    }
    if (failMsg) {
      ElMessage.warning(failMsg)
    }
    addAgentIds.value = []
    loadManagedAgents()
    loadAvailableAgents()
  } finally {
    managedSubmitting.value = false
  }
}

const handleRemoveManagedAgent = async (targetId) => {
  managedSubmitting.value = true
  try {
    await removeManagedAgentByAdmin(currentAgent.value.id, { agentId: targetId })
    ElMessage.success('已移除')
    loadManagedAgents()
    loadAvailableAgents()
  } catch (e) {
    console.error(e)
    ElMessage.error(e.response?.data?.error || '移除失败')
  } finally {
    managedSubmitting.value = false
  }
}

const loadAgents = async () => {
  loading.value = true
  try {
    agents.value = await getAgents()
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const showCreateDialog = () => {
  Object.assign(createForm, { username: '', password: '', nickname: '', phone: '' })
  createDialogVisible.value = true
}

const handleCreate = async () => {
  const valid = await createFormRef.value.validate().catch(() => false)
  if (!valid) return
  
  submitting.value = true
  try {
    await createAgent(createForm)
    ElMessage.success('客户创建成功')
    createDialogVisible.value = false
    loadAgents()
  } catch (e) {
    console.error(e)
  } finally {
    submitting.value = false
  }
}

const showQuotaDialog = (agent) => {
  currentAgent.value = agent
  quotaAction.value = 'add'
  Object.assign(quotaForm, { quotaType: 1, amount: 10, reason: '' })
  quotaDialogVisible.value = true
}

const handleAllocateQuota = async () => {
  const valid = await quotaFormRef.value.validate().catch(() => false)
  if (!valid) return
  
  const submitData = {
    quotaType: quotaForm.quotaType,
    amount: quotaAction.value === 'reduce' ? -Math.abs(quotaForm.amount) : Math.abs(quotaForm.amount),
    reason: quotaForm.reason
  }
  
  submitting.value = true
  try {
    await allocateQuota(currentAgent.value.id, submitData)
    ElMessage.success(quotaAction.value === 'reduce' ? '配额扣减成功' : '配额分配成功')
    quotaDialogVisible.value = false
    loadAgents()
  } catch (e) {
    console.error(e)
  } finally {
    submitting.value = false
  }
}

const editRemark = async (agent) => {
  let value
  try {
    ({ value } = await ElMessageBox.prompt(`客户：${agent.nickname || agent.username}`, '修改备注', {
      inputValue: agent.remark || '',
      inputType: 'textarea',
      inputPlaceholder: '最多 500 字，留空 = 清空备注',
      inputValidator: (v) => (v || '').length <= 500 || '备注最多 500 字',
      confirmButtonText: '保存',
      cancelButtonText: '取消'
    }))
  } catch {
    return
  }
  const res = await setAgentRemark(agent.id, { remark: value || '' })
  agent.remark = res.remark || ''
  ElMessage.success('备注已保存')
}

const showResetPasswordDialog = (agent) => {
  currentAgent.value = agent
  resetPasswordForm.newPassword = ''
  resetPasswordDialogVisible.value = true
}

const handleResetPassword = async () => {
  const valid = await resetPasswordFormRef.value.validate().catch(() => false)
  if (!valid) return
  
  submitting.value = true
  try {
    await resetAgentPassword(currentAgent.value.id, resetPasswordForm)
    ElMessage.success('密码重置成功')
    resetPasswordDialogVisible.value = false
  } catch (e) {
    console.error(e)
  } finally {
    submitting.value = false
  }
}

const showPermissionDialog = (agent) => {
  currentAgent.value = agent
  permissionForm.canManageAgents = agent.canManageAgents || false
  permissionForm.canTransfer = agent.canTransfer !== false   // §56.10 NULL/undefined 视为开启
  // §94 全网/三端：口径同 PC 权限，NULL/undefined 视为关闭
  permissionForm.canTransferGlobal = agent.canTransferGlobal === true
  permissionForm.canTransferCrossPlatform = agent.canTransferCrossPlatform === true
  extraPermLoading = true
  for (const k of EXTRA_PERM_KEYS) {
    if (k === 'canManageSubAccounts') permissionForm[k] = agent[k] !== false   // 默认开启
    else if (k === 'permLv5Scope') permissionForm[k] = Number(agent[k]) === 2 ? 2 : 1
    else permissionForm[k] = ['permResetOverride', 'permStreamNode', 'permPcPassword'].includes(k) ? (Number(agent[k]) || 0) : agent[k] === true
  }
  nextTick(() => { extraPermLoading = false })
  permissionForm.canManageMembers = agent.canManageMembers !== false        // §56.29 NULL/undefined 视为开启
  permissionForm.canViewOperationLogs = agent.canViewOperationLogs !== false // §56.29 同上
  permissionForm.canViewMemberPassword = agent.canViewMemberPassword !== false // §56.32 同上
  permissionForm.canViewAllMemberPassword = agent.canViewAllMemberPassword === true // §127 NULL/undefined 视为关闭
  permissionForm.canResetMembers = agent.canResetMembers !== false            // §56.32 同上
  // §58 会员管理细分权限：NULL/undefined 视为开启
  permissionForm.canViewMemberList = agent.canViewMemberList !== false
  permissionForm.canUpgradeMembers = agent.canUpgradeMembers !== false
  permissionForm.canChangeMemberLevel = agent.canChangeMemberLevel !== false
  permissionForm.canRemarkMembers = agent.canRemarkMembers !== false
  permissionForm.canBanMembers = agent.canBanMembers !== false
  // §59 移机记录查看权限：NULL/undefined 视为开启
  permissionForm.canViewTransferLog = agent.canViewTransferLog !== false
  // §59d PC端等级修改/延长等级时间：口径相反，NULL/undefined 视为关闭（默认关）
  permissionForm.canChangePcLevel = agent.canChangePcLevel === true
  permissionForm.canChangePcExpire = agent.canChangePcExpire === true
  permissionSaved.value = agent.canManageAgents || false // 已有权限说明已保存过
  managedAgentsList.value = []
  availableAgents.value = []
  addAgentIds.value = []
  permissionDialogVisible.value = true
  // 如果已有管理权限，立即加载管理列表
  if (permissionForm.canManageAgents) {
    loadManagedAgents()
    loadAvailableAgents()
  }
}

// 当权限开关切换时，自动保存权限到后端，然后加载数据
watch(() => permissionForm.canManageAgents, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  
  // 自动保存权限到后端
  try {
    await setAgentManagePermission(currentAgent.value.id, { canManageAgents: newVal })
    permissionSaved.value = true
    // 同步更新本地列表数据
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canManageAgents = newVal
    
    if (newVal) {
      ElMessage.success('已开启代理管理权限')
      loadManagedAgents()
      loadAvailableAgents()
    } else {
      ElMessage.success('已关闭代理管理权限')
    }
  } catch (e) {
    console.error(e)
    ElMessage.error('权限保存失败')
    // 回滚开关状态
    permissionForm.canManageAgents = !newVal
  }
})

// §56.10 移机权限开关：切换即自动保存
watch(() => permissionForm.canTransfer, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentTransferPermission(currentAgent.value.id, { canTransfer: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canTransfer = newVal
    ElMessage.success(newVal ? '已开启移机权限' : '已关闭移机权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('移机权限保存失败')
    permissionForm.canTransfer = !newVal
  }
})

// §94 全网移机开关：切换即自动保存（总后台客户管理→权限，按单个子代理）
watch(() => permissionForm.canTransferGlobal, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentTransferGlobalPermission(currentAgent.value.id, { canTransferGlobal: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canTransferGlobal = newVal
    ElMessage.success(newVal ? '已开启全网移机' : '已关闭全网移机')
  } catch (e) {
    console.error(e)
    ElMessage.error('全网移机权限保存失败')
    permissionForm.canTransferGlobal = !newVal
  }
})

// §94 三端移机开关：切换即自动保存
watch(() => permissionForm.canTransferCrossPlatform, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentTransferCrossPlatformPermission(currentAgent.value.id, { canTransferCrossPlatform: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canTransferCrossPlatform = newVal
    ElMessage.success(newVal ? '已开启三端移机' : '已关闭三端移机')
  } catch (e) {
    console.error(e)
    ElMessage.error('三端移机权限保存失败')
    permissionForm.canTransferCrossPlatform = !newVal
  }
})

// 总后台功能下放：切换即自动保存（打开弹框回填时不保存）
const EXTRA_PERM_KEYS = ['permResetOverride', 'permStreamNode', 'permLv5Scope', 'permMessages', 'permAppOps', 'permSrtNodes', 'permSrtParams', 'permSrsNodes', 'permLoginMode', 'permPcRename', 'permPcPassword', 'permOwnerTransfer', 'permOwnerTransferAll', 'canManageSubAccounts',
  'canResetAllMembers', 'canRemarkAllMembers', 'canBanAllMembers', 'canViewAllTransferLog', 'canUpgradeAllMembers', 'canRechargeAllMembers']
let extraPermLoading = false
for (const key of EXTRA_PERM_KEYS) {
  watch(() => permissionForm[key], async (newVal, oldVal) => {
    if (extraPermLoading || !permissionDialogVisible.value || !currentAgent.value) return
    try {
      await setAgentExtraPermissions(currentAgent.value.id, { [key]: newVal })
      const agent = agents.value.find(a => a.id === currentAgent.value.id)
      if (agent) agent[key] = newVal
      ElMessage.success('权限已保存')
    } catch (e) {
      console.error(e)
      extraPermLoading = true
      permissionForm[key] = oldVal
      nextTick(() => { extraPermLoading = false })
    }
  })
}

// §56.29 会员管理权限开关：切换即自动保存
watch(() => permissionForm.canManageMembers, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentManageMembersPermission(currentAgent.value.id, { canManageMembers: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canManageMembers = newVal
    ElMessage.success(newVal ? '已开启会员管理权限' : '已关闭会员管理权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('会员管理权限保存失败')
    permissionForm.canManageMembers = !newVal
  }
})

// §56.29 操作日志权限开关：切换即自动保存
watch(() => permissionForm.canViewOperationLogs, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentViewLogsPermission(currentAgent.value.id, { canViewOperationLogs: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canViewOperationLogs = newVal
    ElMessage.success(newVal ? '已开启操作日志权限' : '已关闭操作日志权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('操作日志权限保存失败')
    permissionForm.canViewOperationLogs = !newVal
  }
})

// §56.32 查看会员密码权限开关：切换即自动保存
watch(() => permissionForm.canViewMemberPassword, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentViewMemberPasswordPermission(currentAgent.value.id, { canViewMemberPassword: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canViewMemberPassword = newVal
    ElMessage.success(newVal ? '已开启查看会员密码权限' : '已关闭查看会员密码权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('查看会员密码权限保存失败')
    permissionForm.canViewMemberPassword = !newVal
  }
})

// §127 查看全部会员密码权限开关：切换即自动保存
watch(() => permissionForm.canViewAllMemberPassword, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentViewAllMemberPasswordPermission(currentAgent.value.id, { canViewAllMemberPassword: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canViewAllMemberPassword = newVal
    ElMessage.success(newVal ? '已开启查看全部会员密码权限' : '已关闭查看全部会员密码权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('查看全部会员密码权限保存失败')
    permissionForm.canViewAllMemberPassword = !newVal
  }
})

// §56.32 重置会员权限开关：切换即自动保存
watch(() => permissionForm.canResetMembers, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentResetMembersPermission(currentAgent.value.id, { canResetMembers: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canResetMembers = newVal
    ElMessage.success(newVal ? '已开启重置会员权限' : '已关闭重置会员权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('重置会员权限保存失败')
    permissionForm.canResetMembers = !newVal
  }
})

// §58 会员管理细分权限开关：切换即自动保存
watch(() => permissionForm.canViewMemberList, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentViewMemberListPermission(currentAgent.value.id, { canViewMemberList: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canViewMemberList = newVal
    ElMessage.success(newVal ? '已开启会员列表权限' : '已关闭会员列表权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('会员列表权限保存失败')
    permissionForm.canViewMemberList = !newVal
  }
})

watch(() => permissionForm.canUpgradeMembers, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentUpgradeMembersPermission(currentAgent.value.id, { canUpgradeMembers: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canUpgradeMembers = newVal
    ElMessage.success(newVal ? '已开启升级会员权限' : '已关闭升级会员权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('升级会员权限保存失败')
    permissionForm.canUpgradeMembers = !newVal
  }
})

watch(() => permissionForm.canChangeMemberLevel, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentChangeMemberLevelPermission(currentAgent.value.id, { canChangeMemberLevel: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canChangeMemberLevel = newVal
    ElMessage.success(newVal ? '已开启改等级权限' : '已关闭改等级权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('改等级权限保存失败')
    permissionForm.canChangeMemberLevel = !newVal
  }
})

watch(() => permissionForm.canRemarkMembers, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentRemarkMembersPermission(currentAgent.value.id, { canRemarkMembers: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canRemarkMembers = newVal
    ElMessage.success(newVal ? '已开启备注会员权限' : '已关闭备注会员权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('备注会员权限保存失败')
    permissionForm.canRemarkMembers = !newVal
  }
})

watch(() => permissionForm.canBanMembers, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentBanMembersPermission(currentAgent.value.id, { canBanMembers: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canBanMembers = newVal
    ElMessage.success(newVal ? '已开启封禁会员权限' : '已关闭封禁会员权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('封禁会员权限保存失败')
    permissionForm.canBanMembers = !newVal
  }
})

// §59 移机记录查看权限开关：切换即自动保存
watch(() => permissionForm.canViewTransferLog, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentViewTransferLogPermission(currentAgent.value.id, { canViewTransferLog: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canViewTransferLog = newVal
    ElMessage.success(newVal ? '已开启移机记录查看权限' : '已关闭移机记录查看权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('移机记录权限保存失败')
    permissionForm.canViewTransferLog = !newVal
  }
})

// §59d PC端等级修改权限开关：切换即自动保存
watch(() => permissionForm.canChangePcLevel, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentChangePcLevelPermission(currentAgent.value.id, { canChangePcLevel: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canChangePcLevel = newVal
    ElMessage.success(newVal ? '已开启PC端等级修改权限' : '已关闭PC端等级修改权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('PC端等级修改权限保存失败')
    permissionForm.canChangePcLevel = !newVal
  }
})

// §59d 延长等级时间权限开关：切换即自动保存
watch(() => permissionForm.canChangePcExpire, async (newVal) => {
  if (!permissionDialogVisible.value || !currentAgent.value) return
  try {
    await setAgentChangePcExpirePermission(currentAgent.value.id, { canChangePcExpire: newVal })
    const agent = agents.value.find(a => a.id === currentAgent.value.id)
    if (agent) agent.canChangePcExpire = newVal
    ElMessage.success(newVal ? '已开启延长等级时间权限' : '已关闭延长等级时间权限')
  } catch (e) {
    console.error(e)
    ElMessage.error('延长等级时间权限保存失败')
    permissionForm.canChangePcExpire = !newVal
  }
})

const handleSavePermission = async () => {
  permissionDialogVisible.value = false
  loadAgents()
}

const toggleStatus = async (agent) => {
  const newStatus = agent.status === 1 ? 0 : 1
  const action = newStatus === 0 ? '禁用' : '启用'
  
  await ElMessageBox.confirm(`确定要${action}该客户吗？`, '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning'
  })
  
  try {
    await updateAgent(agent.id, { status: newStatus })
    ElMessage.success(`${action}成功`)
    loadAgents()
  } catch (e) {
    console.error(e)
  }
}

const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

onMounted(() => {
  loadAgents()
})
</script>

<style lang="scss" scoped>
.quota-sd {
  color: #909399;
  font-weight: bold;
}

.quota-hd {
  color: #409eff;
  font-weight: bold;
}

.quota-fhd {
  color: #67c23a;
  font-weight: bold;
}

.quota-4k {
  color: #e6a23c;
  font-weight: bold;
}

.quota-upgrade-hd {
  color: #409eff;
  font-weight: bold;
}

.quota-upgrade-fhd {
  color: #67c23a;
  font-weight: bold;
}

.quota-upgrade-4k {
  color: #e6a23c;
  font-weight: bold;
}

.quota-daily {
  color: #f56c6c;
  font-weight: bold;
}

.quota-transfer {
  color: #67c23a;
  font-weight: bold;
}

.quota-pc-supreme {
  color: #e63946;
  font-weight: bold;
}

/* §57.4 OTG码配额 */
.quota-otg {
  color: #7c3aed;
  font-weight: bold;
}
</style>
