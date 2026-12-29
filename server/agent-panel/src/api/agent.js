import request from './request'

// 代理登录
export function login(data) {
  return request.post('/agent/login', data)
}

// 获取代理信息（我的信息/配额）- 对应后端 /agent/profile
export function getMyInfo() {
  return request.get('/agent/profile')
}

// 用户节点（总后台下放：重置设备覆盖 / 推流节点）
export function searchDeviceUsers(keyword) {
  return request.get('/agent/device-users/search', { params: { keyword } })
}

export function getDeviceUserNodes() {
  return request.get('/agent/device-users/nodes')
}

export function resetDeviceUserOverride(id) {
  return request.post(`/agent/device-users/${id}/reset-device-override`)
}

// 重置芯片 / 退出程序：权限范围和「重置设备覆盖」共用（permResetOverride）
export function resetDeviceUserChip(id) {
  return request.post(`/agent/device-users/${id}/reset-chip`)
}

export function exitDeviceUserApp(id) {
  return request.post(`/agent/device-users/${id}/exit-app`)
}

export function setDeviceUserStreamNode(id, data) {
  return request.post(`/agent/device-users/${id}/stream-node`, data)
}

// 获取我的配额 - 使用 profile 接口，返回完整信息包括配额
export function getMyQuota() {
  return request.get('/agent/profile')
}

// 生成激活码
export function generateCodes(data) {
  return request.post('/agent/codes/generate', data)
}

// 获取我的激活码列表
export function getMyCodes(params) {
  return request.get('/agent/codes', { params })
}

// 获取我的激活记录
export function getMyActivationLogs(params) {
  return request.get('/agent/activation-logs', { params })
}

// 获取配额变动记录
export function getMyQuotaLogs(params) {
  return request.get('/agent/quota-logs', { params })
}

// 修改密码
export function changePassword(data) {
  return request.post('/agent/change-password', data)
}

// ==================== 移机码管理 ====================

// 生成移机码
export function generateTransferCodes(data) {
  return request.post('/agent/transfer-codes/generate', data)
}

// 获取我的移机码列表
export function getMyTransferCodes(params) {
  return request.get('/agent/transfer-codes', { params })
}

// 执行移机操作（直接移机，自动消耗配额）
export function doTransfer(data) {
  return request.post('/agent/transfer/direct', data)
}

// 移机前预览两个账号（平台 / 机型 / 会员等级 / 到期时间 / 备注）
export function previewTransfer(a, b) {
  return request.get('/agent/transfer/preview', { params: { a, b } })
}

// 获取移机日志
export function getMyTransferLogs(params) {
  return request.get('/agent/transfer-logs', { params })
}

// §59 移机记录（账本）：查某会员的完整移机链条（受「移机记录」权限控制）
export function getMemberTransferChain(userId) {
  return request.get(`/agent/members/${userId}/transfer-chain`)
}

// ==================== 会员管理 ====================

// 获取我管理的会员列表
export function getMyMembers(params) {
  return request.get('/agent/members', { params })
}

// 搜索用户（用于后台激活）- 通过昵称搜索
export function searchUser(nickname) {
  return request.get('/agent/members/search', { params: { nickname } })
}

// 后台激活用户
export function activateUser(data) {
  return request.post('/agent/members/activate', data)
}

// 使用升级码升级用户
export function upgradeWithCode(data) {
  return request.post('/agent/members/upgrade-with-code', data)
}

// 后台直接升级用户（消耗升级码配额）
export function upgradeUser(data) {
  return request.post('/agent/members/upgrade', data)
}

// 封禁/解封用户
export function toggleBan(userId, data) {
  return request.post(`/agent/members/${userId}/toggle-ban`, data)
}

// 重置用户密码
export function resetMemberPassword(userId, data) {
  return request.post(`/agent/members/${userId}/reset-password`, data)
}

// 修改会员等级
export function changeMemberLevel(userId, data) {
  return request.post(`/agent/members/${userId}/change-level`, data)
}

// 设置账号所属人备注（跟着会员走，移机搬给接收方）
export function setMemberOwnerRemark(userId, data) {
  return request.post(`/agent/members/${userId}/set-owner-remark`, data)
}

// 过户（一个或多个）：先核对对方帐户（返回对方昵称），再提交 { ids, account, remark }
export function checkOwnerTransferTarget(account) {
  return request.get('/agent/owner-transfer/target', { params: { account } })
}
export function submitOwnerTransfer(data) {
  return request.post('/agent/owner-transfer', data)
}

// 子帐户的会员整体过户给另一个子帐户
export function previewSubAccountHandover(id) {
  return request.get(`/agent/sub-accounts/${id}/handover`)
}
export function handoverSubAccount(id, data) {
  return request.post(`/agent/sub-accounts/${id}/handover`, data)
}

// 设置会员备注
export function setMemberRemark(userId, data) {
  return request.post(`/agent/members/${userId}/set-remark`, data)
}

// 获取会员变更日志
export function getMemberChangeLogs(params) {
  return request.get('/agent/member-change-logs', { params })
}

// 获取移机日志
export function getTransferLogs(params) {
  return request.get('/agent/transfer-logs', { params })
}

// ==================== PC端激活码管理 ====================

// 获取PC端激活码配置
export function getPcCodeConfig() {
  return request.get('/agent/pc-codes/config')
}

// 获取PC端激活码统计
export function getPcCodeStats() {
  return request.get('/agent/pc-codes/stats')
}

// 生成PC端激活码
export function generatePcCodes(data) {
  return request.post('/agent/pc-codes/generate', data)
}

// 获取PC端激活码列表
export function getPcCodes(params) {
  return request.get('/agent/pc-codes', { params })
}

// 获取PC端激活日志
export function getPcCodeLogs(params) {
  return request.get('/agent/pc-codes/logs', { params })
}

// 废弃：搜索PC端设备（设备级 PcDeviceActivation，登录不读该表，保留兼容勿再使用）
export function searchPcDevice(keyword) {
  return request.get('/agent/pc-codes/search-device', { params: { keyword } })
}

// 废弃：升级PC端设备（设备级，升级对登录等级无效——§62 已查明，保留兼容勿再使用）
export function upgradePcDevice(data) {
  return request.post('/agent/pc-codes/upgrade-device', data)
}

// PC 账号列表（分页 + 搜索条件；没写关键词 = 自己开通 / 操作过的）
export function getPcUsers(params) {
  return request.get('/agent/pc-codes/users', { params })
}

// 修改 PC 账号登录名 / 昵称（可顺带改登录密码；总后台开了「修改PC账号」权限才行）
export function renamePcAccount(userId, data) {
  return request.post(`/agent/pc-accounts/${userId}/rename`, data)
}

// 现行：升级PC端用户至至尊版（账号级，消耗配额，任意设备登录都生效）
// 给 PC 账号开通 / 续期 PC原画质（扣 1 个 PC原画质配额；时长按总后台默认）
export function openPcOriginal(userId) {
  return request.post(`/agent/pc-original/${userId}`, {})
}

export function upgradePcUser(data) {
  return request.post('/agent/pc-codes/upgrade-user', data)
}

// 获取PC至尊版配额信息
export function getPcQuota() {
  return request.get('/agent/pc-codes/quota')
}

// §59d 改PC等级（账号级，不消耗配额；受「PC端等级修改」权限控制，默认关闭）
export function changePcUserLevel(data) {
  return request.post('/agent/pc-codes/change-level', data)
}

// §59d 延长等级时间（直接改PC账号到期时间；受「延长等级时间」权限控制，默认关闭）
export function changePcUserExpire(data) {
  return request.post('/agent/pc-codes/change-expire', data)
}

// ==================== SRT直推 流量（原积分） ====================

// 从自己余额发流量给名下用户（amount 单位 GB，可带小数）
export function grantPointsToUser(data) {
  return request.post('/agent/srt-points/grant-to-user', data)
}

// 我的流量流水（amount/balanceAfter 单位 MB）
export function getMyPointsLogs(params) {
  return request.get('/agent/srt-points/my-logs', { params })
}

// ==================== 子帐户（登录 iOS 管理端用） ====================

// 搜索条件「哪个子帐户」的选项：[{ id, name }]
export function getSubAccountOptions() {
  return request.get('/agent/sub-account-options')
}

export function getSubAccounts() {
  return request.get('/agent/sub-accounts')
}

export function createSubAccount(data) {
  return request.post('/agent/sub-accounts', data)
}

export function updateSubAccount(id, data) {
  return request.put(`/agent/sub-accounts/${id}`, data)
}

export function resetSubAccountPassword(id, data) {
  return request.post(`/agent/sub-accounts/${id}/reset-password`, data)
}

export function deleteSubAccount(id) {
  return request.delete(`/agent/sub-accounts/${id}`)
}

// ==================== 代理管理 ====================

// 获取我管理的代理列表（由总后台指定）
export function getManagedAgents() {
  return request.get('/agent/managed-agents')
}

// 向管理的代理转移配额
export function transferQuotaToAgent(data) {
  return request.post('/agent/managed-agents/transfer-quota', data)
}