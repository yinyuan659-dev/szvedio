import request from './request'

// 管理员API

// 登录
export const adminLogin = (data) => request.post('/admin/login', data)

// 仪表盘
export const getDashboard = () => request.get('/admin/dashboard')

// 客户管理
export const getAgents = () => request.get('/admin/agents')
export const getAgentDetail = (id) => request.get(`/admin/agents/${id}`)
export const createAgent = (data) => request.post('/admin/agents', data)
export const updateAgent = (id, data) => request.put(`/admin/agents/${id}`, data)
export const resetAgentPassword = (id, data) => request.post(`/admin/agents/${id}/reset-password`, data)
export const allocateQuota = (id, data) => request.post(`/admin/agents/${id}/quota`, data)
export const setAgentManagePermission = (id, data) => request.post(`/admin/agents/${id}/set-manage-permission`, data)
// §56.10 移机权限开关（开=代理可用直接移机/移机码，关=入口隐藏且后端拒绝）
export const setAgentTransferPermission = (id, data) => request.post(`/admin/agents/${id}/set-transfer-permission`, data)
// §56.29 会员管理 / 操作日志 菜单权限开关（关=代理后台隐藏菜单+路由拦截）
export const setAgentManageMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-manage-members-permission`, data)
export const setAgentViewLogsPermission = (id, data) => request.post(`/admin/agents/${id}/set-view-logs-permission`, data)
// §56.32 查看会员密码 / 搜索会员 / 重置会员 权限开关（关=代理后台隐藏入口+接口拒绝/抹密码）
// （§58 起「搜索会员」弃用：搜索降为基本功能，setter 保留兼容老包）
export const setAgentViewMemberPasswordPermission = (id, data) => request.post(`/admin/agents/${id}/set-view-member-password-permission`, data)
// §127 查看全部会员密码（默认关=只能看自己激活码开通的会员的密码）
export const setAgentViewAllMemberPasswordPermission = (id, data) => request.post(`/admin/agents/${id}/set-view-all-member-password-permission`, data)
export const setAgentSearchMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-search-members-permission`, data)
export const setAgentResetMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-reset-members-permission`, data)
// §58 会员管理细分权限开关：会员列表 / 升级 / 改等级 / 备注 / 封禁（关=代理后台隐藏入口+接口拒绝）
export const setAgentViewMemberListPermission = (id, data) => request.post(`/admin/agents/${id}/set-view-member-list-permission`, data)
export const setAgentUpgradeMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-upgrade-members-permission`, data)
export const setAgentChangeMemberLevelPermission = (id, data) => request.post(`/admin/agents/${id}/set-change-member-level-permission`, data)
export const setAgentRemarkMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-remark-members-permission`, data)
export const setAgentBanMembersPermission = (id, data) => request.post(`/admin/agents/${id}/set-ban-members-permission`, data)
// §59 设置代理「移机记录」查看权限
export const setAgentViewTransferLogPermission = (id, data) => request.post(`/admin/agents/${id}/set-view-transfer-log-permission`, data)
// §59d 设置代理「PC端等级修改」「延长等级时间」权限（默认关闭，显式开通才可用）
export const setAgentChangePcLevelPermission = (id, data) => request.post(`/admin/agents/${id}/set-change-pc-level-permission`, data)
export const setAgentChangePcExpirePermission = (id, data) => request.post(`/admin/agents/${id}/set-change-pc-expire-permission`, data)
// §94 全网移机 / 三端移机（默认关闭，总后台「客户管理→权限」按单个子代理开通）
export const setAgentTransferGlobalPermission = (id, data) => request.post(`/admin/agents/${id}/set-transfer-global-permission`, data)
export const setAgentTransferCrossPlatformPermission = (id, data) => request.post(`/admin/agents/${id}/set-transfer-cross-platform-permission`, data)
// 客户（代理）备注，只总后台可见
export const setAgentRemark = (id, data) => request.post(`/admin/agents/${id}/remark`, data)
// 登录推流方式（主登录按钮 SRS / SRT）
export const getLoginPublishMode = () => request.get('/admin/login-publish-mode')
export const setLoginPublishMode = (data) => request.post('/admin/login-publish-mode', data)
// 总后台功能下放给子代理（重置设备覆盖 / 推流节点 / 留言 / 运营配置 / SRT 节点 / SRT 参数 / SRS 节点）
export const setAgentExtraPermissions = (id, data) => request.post(`/admin/agents/${id}/extra-permissions`, data)

// 子帐户（二级代理名下，登录 iOS 管理端用）
export const getSubAccounts = (agentId) => request.get('/admin/sub-accounts', { params: { agentId } })
export const createSubAccount = (agentId, data) => request.post('/admin/sub-accounts', data, { params: { agentId } })
export const updateSubAccount = (id, data) => request.put(`/admin/sub-accounts/${id}`, data)
export const resetSubAccountPassword = (id, data) => request.post(`/admin/sub-accounts/${id}/reset-password`, data)
export const deleteSubAccount = (id) => request.delete(`/admin/sub-accounts/${id}`)
export const previewSubAccountHandover = (id) => request.get(`/admin/sub-accounts/${id}/handover`)
export const handoverSubAccount = (id, data) => request.post(`/admin/sub-accounts/${id}/handover`, data)

// 代理管理列表 (管理员帮代理添加/移除管理的代理)
export const getAgentManagedAgents = (id) => request.get(`/admin/agents/${id}/managed-agents`)
export const addManagedAgentByAdmin = (id, data) => request.post(`/admin/agents/${id}/managed-agents/add`, data)
export const removeManagedAgentByAdmin = (id, data) => request.post(`/admin/agents/${id}/managed-agents/remove`, data)
export const getAvailableAgentsForManager = (id) => request.get(`/admin/agents/${id}/available-agents`)

// 激活码管理
export const getAllCodes = (params) => request.get('/admin/activation-codes', { params })

// 激活日志
export const getActivationLogs = (params) => request.get('/admin/activation-logs', { params })

// 配额日志
export const getQuotaLogs = (params) => request.get('/admin/quota-logs', { params })

// 用户管理
export const getUsers = (params) => request.get('/admin/users', { params })

// 设置用户备注
// 账号所属人备注：跟着会员走，移机搬给接收方
export const setUserOwnerRemark = (userId, data) => request.post(`/admin/users/${userId}/set-owner-remark`, data)
export const setUserRemark = (userId, data) => request.post(`/admin/users/${userId}/set-remark`, data)

// §57.6 直开/续期/取消 OTG（body: { action: 'activate'|'cancel', days?: 365 }）
export const setUserOtg = (userId, data) => request.post(`/admin/users/${userId}/otg`, data)

// 重置 iOS 设备覆盖绑定（允许换机后重新绑定）
export const resetDeviceOverride = (userId) => request.post(`/admin/users/${userId}/reset-device-override`)

// 获取用户绑定关系
export const getUserBindings = (userId) => request.get(`/admin/users/${userId}/bindings`)

// ==================== 会员管理 ====================

// 获取会员列表
export const getMembers = (params) => request.get('/admin/members', { params })

// 获取会员详情
export const getMemberDetail = (id) => request.get(`/admin/members/${id}`)

// 编辑会员信息
export const updateMember = (id, data) => request.put(`/admin/members/${id}`, data)

// 修改会员等级
export const changeMemberLevel = (id, data) => request.post(`/admin/members/${id}/change-level`, data)

// 修改会员到期时间
export const changeMemberExpire = (id, data) => request.post(`/admin/members/${id}/change-expire`, data)

// 获取会员变更日志
export const getMemberChangeLogs = (params) => request.get('/admin/member-change-logs', { params })

// 封禁/解封用户
export const toggleBan = (id, data) => request.post(`/admin/members/${id}/toggle-ban`, data)

// 重置用户密码（data 必须带 { newPassword }，后端按 PasswordPolicy 校验）
export const resetMemberPassword = (id, data) => request.post(`/admin/members/${id}/reset-password`, data || {})
// 账号单独的芯片验证开关（优先于总开关）：mode = follow / on / off
export const setHwkeyMode = (id, mode) => request.post(`/admin/users/${id}/hwkey-mode`, { mode })

// 解除账号登录锁定（密码连错被临时锁；只清账号，不解封 IP）
export const unlockLogin = (id) => request.post(`/admin/users/${id}/unlock-login`)
// 让手机端 App 退出程序（推 EXIT_APP，App 开着才收得到）
export const exitDeviceApp = (id) => request.post(`/admin/users/${id}/exit-app`)
// 修改 PC 账号登录名 / 昵称（可顺带改登录密码）：{ newUsername?, newNickname?, newPassword? }
export const renamePcAccount = (id, data) => request.post(`/admin/users/${id}/pc-rename`, data)

// PC 登录验证码：mode = off / always / users:账号,…；type = word_click / slider / math / random
export const getPcCaptcha = () => request.get('/admin/security/pc-captcha')
export const setPcCaptcha = (data) => request.post('/admin/security/pc-captcha', data)

// ==================== 移机管理 ====================

// 直接移机
export const doTransfer = (data) => request.post('/admin/transfer', data)

// 移机前预览两个账号（平台 / 机型 / 会员等级 / 到期时间 / 备注）
export const previewTransfer = (a, b) => request.get('/admin/transfer/preview', { params: { a, b } })

// 获取移机日志
export const getTransferLogs = (params) => request.get('/admin/transfer-logs', { params })

// §59 移机记录（账本）：查某用户的完整移机链条
export const getUserTransferChain = (userId) => request.get(`/admin/users/${userId}/transfer-chain`)

// 获取所有移机码
export const getTransferCodes = (params) => request.get('/admin/transfer-codes', { params })

// ==================== 推流IP管理 ====================

// 获取所有推流IP配置
export const getStreamIpList = () => request.get('/admin/stream-ip/list')

// 获取运营商类型列表
export const getCarrierTypes = () => request.get('/admin/stream-ip/carrier-types')

// 添加推流IP配置
export const addStreamIp = (data) => request.post('/admin/stream-ip/add', data)

// 更新推流IP配置
export const updateStreamIp = (id, data) => request.put(`/admin/stream-ip/update/${id}`, data)

// 删除推流IP配置
export const deleteStreamIp = (id) => request.delete(`/admin/stream-ip/delete/${id}`)

// 启用/禁用推流IP配置
export const toggleStreamIp = (id, enabled) => request.post(`/admin/stream-ip/toggle/${id}?enabled=${enabled}`)
// 账号指定 SRS 节点（和用户管理「指定节点」的 SRS 节点同一个字段；SRT 指定是 setSrtAssignment，两套分开）
export const getSrsAssignments = () => request.get('/admin/stream-ip/assignments')
// expireHours：0 = 不到期，undefined = 节点没变就保持原到期
export const setSrsAssignment = (username, streamIpId, expireHours) => request.post('/admin/stream-ip/assignments', { username, streamIpId, expireHours })
// 「按会员到期」：账号等级到期换算成小时 { hours, memberExpireAt }
export const getSrsMemberHours = (username) => request.get('/admin/stream-ip/member-hours', { params: { username } })

// 设置用户推流IP
export const setUserStreamIp = (userId, data) => request.post(`/admin/members/${userId}/stream-ip`, data)

// 获取用户推流IP配置
export const getUserStreamIp = (userId) => request.get(`/admin/members/${userId}/stream-ip`)

// 批量设置用户推流IP
export const batchSetUserStreamIp = (data) => request.post('/admin/members/batch-stream-ip', data)

// 查询IP运营商信息
export const queryIpCarrier = (ip) => request.get('/test/ip', { params: { ip } })

// ==================== 用户删除 ====================

// 删除iOS用户（会自动解绑PC端并发送通知）
export const deleteIosUser = (userId) => request.delete(`/admin/users/ios/${userId}`)

// 批量删除iOS用户
export const batchDeleteIosUsers = (data) => request.delete('/admin/users/ios/batch', { data })

// 删除PC端账号（会清理绑定关系、激活日志、激活码关联）
export const deletePcUser = (userId) => request.delete(`/admin/users/pc/${userId}`)

// ==================== 留言管理 ====================

// 获取留言列表
export const getMessages = (params) => request.get('/admin/messages', { params })

// 获取留言统计
export const getMessageStats = () => request.get('/admin/messages/stats')

// 回复留言
export const replyMessage = (id, data) => request.post(`/admin/messages/${id}/reply`, data)

// 关闭留言
export const closeMessage = (id) => request.post(`/admin/messages/${id}/close`)

// 删除留言
export const deleteMessage = (id) => request.delete(`/admin/messages/${id}`)

// 获取留言配置
export const getMessageConfig = () => request.get('/admin/messages/config')

// 设置留言配置
export const setMessageConfig = (data) => request.post('/admin/messages/config', data)

// ==================== 激活等级FPS配置 ====================

// 获取各激活等级FPS配置
export const getLevelFpsConfig = () => request.get('/admin/level-fps/config')

// 设置各激活等级FPS配置
export const setLevelFpsConfig = (data) => request.post('/admin/level-fps/config', data)

// 获取各激活等级曝光FPS配置
export const getLevelExposureFpsConfig = () => request.get('/admin/level-exposure-fps/config')

// 设置各激活等级曝光FPS配置
export const setLevelExposureFpsConfig = (data) => request.post('/admin/level-exposure-fps/config', data)

// ==================== 账号自动清理 ====================

// 获取清理配置
export const getCleanupConfig = () => request.get('/admin/cleanup/config')

// 设置清理配置
export const setCleanupConfig = (data) => request.post('/admin/cleanup/config', data)

// 获取待清理账号数量
export const getCleanupCount = () => request.get('/admin/cleanup/count')

// 手动执行清理
export const executeCleanup = () => request.post('/admin/cleanup/execute')

// ==================== 日志保留天数 ====================

export const getLogRetention = () => request.get('/admin/log-retention/config')

export const setLogRetention = (data) => request.post('/admin/log-retention/config', data)

export const executeLogRetention = () => request.post('/admin/log-retention/execute')

// 未激活账号（区分 Android / iOS，按未激活天数一键清空）
export const getInactiveAccounts = (params) => request.get('/admin/inactive-accounts', { params })
export const clearInactiveAccounts = (data) => request.post('/admin/inactive-accounts/clear', data)

// ==================== 试用配置管理 ====================

// 获取试用配置（次数 + 各阶段时长）
export const getTrialConfig = () => request.get('/admin/trial/config')

// 设置试用配置（次数 + 各阶段时长），修改后会重置所有未激活账号
export const setTrialConfig = (data) => request.post('/admin/trial/config', data)

// 获取日试用配置（日试用码激活后的有效时长，单位：小时）
export const getDailyTrialConfig = () => request.get('/admin/daily-trial/config')

// 设置日试用配置（小时），仅对之后新激活的日试用码生效
export const setDailyTrialConfig = (data) => request.post('/admin/daily-trial/config', data)

// §57.9 获取 OTG 试用配置（OTG 专版每日免费次数 + 各阶段时长，独立于主版试用配置）
export const getOtgTrialConfig = () => request.get('/admin/otg-trial/config')

// §57.9 设置 OTG 试用配置，修改后会重置所有未豁免账号的 OTG 试用进度
export const setOtgTrialConfig = (data) => request.post('/admin/otg-trial/config', data)

// ==================== P2P诊断日志 ====================

// 获取P2P日志上报开关
// §134 SRT直推参数：全局 + 节点（保存即下发全部 Android 设备）
export const getSrtDirectConfig = () => request.get('/admin/srt-direct/config')
export const setSrtDirectConfig = (data) => request.post('/admin/srt-direct/config', data)
// SRT直推每路流最大观看人数（与 SRS 分开，只在服务器生效，不下发设备）
export const getSrtViewers = () => request.get('/admin/srt-direct/viewers')
export const setSrtViewers = (maxViewers) => request.post('/admin/srt-direct/viewers', { maxViewers })
// PC「SRT设置」可调 QP 范围（后端转发 srt_params 前夹紧，防误设拉爆带宽）
// 按推流分辨率限观看人数（SRS / SRT 各一套，0=跟随全局）+ 两个全局上限
export const getViewerResLimits = () => request.get('/admin/srt-direct/viewer-res-limits')
export const setViewerResLimits = (data) => request.post('/admin/srt-direct/viewer-res-limits', data)
// PC 码流显示倍数（SRS / SRT 按分辨率）
export const getKbpsDisplay = () => request.get('/admin/srt-direct/kbps-display')
export const setKbpsDisplay = (data) => request.post('/admin/srt-direct/kbps-display', data)
export const getNoPcLow = () => request.get('/admin/srt-direct/no-pc-low')
export const setNoPcLow = (data) => request.post('/admin/srt-direct/no-pc-low', data)
export const getSrtLatencyRes = () => request.get('/admin/srt-direct/latency-res-defaults')
export const setSrtLatencyRes = (latency) => request.post('/admin/srt-direct/latency-res-defaults', { latency })
// PC P键弹框权限：free=true 谁都能打开；false = PC原画质 且 手机（SRT全码 或 第5级原画质）
export const getSrtPPanel = () => request.get('/admin/srt-direct/p-panel')
// 用户管理：下发推流方式（一次性，mode = srt / srs），手机退回登录页按新方式自动重登
export const pushPublishMode = (username, mode) => request.post('/admin/srt-direct/publish-mode', { username, mode })
// PC 设置（每个账号最多电脑数、二级密码名称 / 默认值）+ PC 账号登录过的电脑
export const getPcSettings = () => request.get('/admin/pc-settings')
export const savePcSettings = (data) => request.put('/admin/pc-settings', data)
export const getPcAccountDevices = (userId) => request.get(`/admin/pc-account-devices/${userId}`)
export const addPcDevice = (userId, pcDeviceId, remark) => request.post(`/admin/pc-account-devices/${userId}`, { pcDeviceId, remark })
export const updatePcDevice = (userId, data) => request.put(`/admin/pc-account-devices/${userId}`, data)
export const removePcDevice = (userId, pcDeviceId) => request.delete(`/admin/pc-account-devices/${userId}`, { params: { pcDeviceId } })
export const pcSecondaryAction = (userId, action) => request.post(`/admin/pc-account-devices/${userId}/secondary`, { action })
// PC原画质（PC 账号）：开通 / 续期（months 省略=默认时长）、取消、默认时长
export const openPcOriginal = (userId, months) => request.post(`/admin/pc-original/${userId}`, { months })
export const cancelPcOriginal = (userId) => request.delete(`/admin/pc-original/${userId}`)
export const getPcOriginalConfig = () => request.get('/admin/pc-original/config')
export const setPcOriginalConfig = (defaultMonths) => request.put('/admin/pc-original/config', { defaultMonths })
export const setSrtPPanel = (free) => request.post('/admin/srt-direct/p-panel', { free })
export const getSrtQpLimits = () => request.get('/admin/srt-direct/qp-limits')
export const setSrtQpLimits = (limits) => request.post('/admin/srt-direct/qp-limits', limits)
// §134 SRT直推参数：按账号覆盖（保存即下发该账号设备）
export const getSrtDirectUser = (username) => request.get(`/admin/srt-direct/user/${encodeURIComponent(username)}`)
export const setSrtDirectUser = (username, params) => request.post(`/admin/srt-direct/user/${encodeURIComponent(username)}`, { params })
export const deleteSrtDirectUser = (username) => request.delete(`/admin/srt-direct/user/${encodeURIComponent(username)}`)
// §137 SRT管理：节点列表 / 账号指定节点 / 流量统计
export const getSrtNodes = () => request.get('/admin/srt/nodes')
export const saveSrtNode = (data) => request.post('/admin/srt/nodes', data)
export const deleteSrtNode = (id) => request.delete(`/admin/srt/nodes/${id}`)
// PC 远程控制（ToDesk）节点的中转设置：{secret, port, hosts, ttlHours}，只有管理员能取
export const getTodeskTurn = () => request.get('/admin/todesk/turn', { silent: true })
export const getSrtAssignments = () => request.get('/admin/srt/assignments')
// expireHours：0 = 不到期，undefined = 节点没变就保持原到期
export const setSrtAssignment = (username, nodeId, expireHours) => request.post('/admin/srt/assignments', { username, nodeId, expireHours })
export const getSrtMemberHours = (username) => request.get('/admin/srt/assignments/member-hours', { params: { username } })
export const getSrtTrafficLive = () => request.get('/admin/srt/traffic/live')
export const getSrtTrafficDaily = (days = 14) => request.get('/admin/srt/traffic/daily', { params: { days } })
export const getSrtTrafficStreams = (day, username) => request.get('/admin/srt/traffic/streams', { params: { day, username } })

export const getP2PLogConfig = () => request.get('/admin/p2plog/config')
// 设置P2P日志上报开关
export const setP2PLogConfig = (data) => request.post('/admin/p2plog/config', data)
// 有日志的日期列表
export const getP2PLogDates = () => request.get('/admin/p2plog/dates')
// 某日期下按推流ID分组的日志文件列表
export const getP2PLogStreams = (date) => request.get('/admin/p2plog/streams', { params: { date } })
// 下载单个日志文件（blob）
export const downloadP2PLogFile = (date, streamId, file) =>
  request.get('/admin/p2plog/download', { params: { date, streamId, file }, responseType: 'blob' })
// 删除日志（整天或某推流）
export const deleteP2PLog = (date, streamId) =>
  request.delete('/admin/p2plog', { params: streamId ? { date, streamId } : { date } })

// ==================== 外接OTG摄像头诊断日志（与p2plog同构） ====================

// 获取OTG日志上报开关
export const getOtgLogConfig = () => request.get('/admin/otglog/config')
// 设置OTG日志上报开关
export const setOtgLogConfig = (data) => request.post('/admin/otglog/config', data)
// 有日志的日期列表
export const getOtgLogDates = () => request.get('/admin/otglog/dates')
// 某日期下按推流ID分组的日志文件列表
export const getOtgLogStreams = (date) => request.get('/admin/otglog/streams', { params: { date } })
// 下载单个日志文件（blob）
export const downloadOtgLogFile = (date, streamId, file) =>
  request.get('/admin/otglog/download', { params: { date, streamId, file }, responseType: 'blob' })
// 删除日志（整天或某推流）
export const deleteOtgLog = (date, streamId) =>
  request.delete('/admin/otglog', { params: streamId ? { date, streamId } : { date } })

// ==================== §143 SRT直推诊断日志（Android 推流端 + PC 拉流端，与 otglog 同构） ====================
export const getSrtLogConfig = () => request.get('/admin/srtlog/config')
export const setSrtLogConfig = (data) => request.post('/admin/srtlog/config', data)
export const getSrtLogDates = () => request.get('/admin/srtlog/dates')
export const getSrtLogStreams = (date) => request.get('/admin/srtlog/streams', { params: { date } })
export const downloadSrtLogFile = (date, streamId, file) =>
  request.get('/admin/srtlog/download', { params: { date, streamId, file }, responseType: 'blob' })
// 在线查看文件末尾 kb KB
export const tailSrtLogFile = (date, streamId, file, kb = 256) =>
  request.get('/admin/srtlog/tail', { params: { date, streamId, file, kb } })
export const deleteSrtLog = (date, streamId) =>
  request.delete('/admin/srtlog', { params: streamId ? { date, streamId } : { date } })

// ===== §114 Android登录记录（排查设备id变化，无开关） =====
// 有日志的日期列表
export const getLoginLogDates = () => request.get('/admin/loginrecord/dates')
// 某日期下按 账号_设备id 分组的日志文件列表
export const getLoginLogStreams = (date) => request.get('/admin/loginrecord/streams', { params: { date } })
// 下载单个日志文件（blob）
export const downloadLoginLogFile = (date, streamId, file) =>
  request.get('/admin/loginrecord/download', { params: { date, streamId, file }, responseType: 'blob' })
// 删除日志（整天或某 账号_设备id）
export const deleteLoginLog = (date, streamId) =>
  request.delete('/admin/loginrecord', { params: streamId ? { date, streamId } : { date } })

// ==================== PC登录诊断日志 ====================

// 获取PC登录日志开关
export const getPcLoginLogConfig = () => request.get('/admin/pclogin/config')
// 设置PC登录日志开关
export const setPcLoginLogConfig = (data) => request.post('/admin/pclogin/config', data)
// 有日志的日期列表
export const getPcLoginLogDates = () => request.get('/admin/pclogin/dates')
// 某日期下的日志文件列表
export const getPcLoginLogFiles = (date) => request.get('/admin/pclogin/files', { params: { date } })
// 下载日志文件（blob）
export const downloadPcLoginLogFile = (date, file) =>
  request.get('/admin/pclogin/download', { params: { date, file }, responseType: 'blob' })
// 删除某天日志
export const deletePcLoginLog = (date) =>
  request.delete('/admin/pclogin', { params: { date } })

// ==================== 密码变更审计日志（第五十章）====================

// 获取审计开关
export const getPasswordAuditConfig = () => request.get('/admin/pwdaudit/config')
// 设置审计开关
export const setPasswordAuditConfig = (data) => request.post('/admin/pwdaudit/config', data)
// 有记录的日期列表
export const getPasswordAuditDates = () => request.get('/admin/pwdaudit/dates')
// 某日期下的日志文件列表
export const getPasswordAuditFiles = (date) => request.get('/admin/pwdaudit/files', { params: { date } })
// 下载日志文件（blob）
export const downloadPasswordAuditFile = (date, file) =>
  request.get('/admin/pwdaudit/download', { params: { date, file }, responseType: 'blob' })
// 删除某天记录
export const deletePasswordAudit = (date) =>
  request.delete('/admin/pwdaudit', { params: { date } })

// 获取「PC主进程登录强制版本号」开关（默认关）
export const getPcLoginVersionConfig = () => request.get('/admin/pclogin/version-config')
// 设置「PC主进程登录强制版本号」开关（开=主进程不带版本号则拒绝登录并提示更新，子进程豁免）
export const setPcLoginVersionConfig = (data) => request.post('/admin/pclogin/version-config', data)
// 设置强制更新时弹给客户端的 exe 下载地址（{ url }）
export const setPcLoginUpdateUrl = (data) => request.post('/admin/pclogin/update-url', data)

// ==================== App配置（iOS/Android 强制更新 + 相机快门） ====================
// 注：走公共段 /api/config/**（与 ios-filter-defaults 同壳），返回/提交均为 { config: "<json string>" }

// 获取 App 强制更新配置（json = {android:{enabled,minVersion,downloadUrl}, ios:{...}}）
export const getAppUpdateConfig = () => request.get('/config/app-update')
// 保存 App 强制更新配置
export const setAppUpdateConfig = (data) => request.put('/config/app-update', data)
// 获取 iOS/Android 相机快门值配置（json = {ios:[...], android:[...]}）
export const getCameraShutterConfig = () => request.get('/config/camera-shutter')

// §59 登录广告（三端登录后弹框）：同 /api/config/** 公共壳，{ config: "<json string>" }
export const getLoginAdConfig = () => request.get('/config/login-ad')
export const setLoginAdConfig = (data) => request.put('/config/login-ad', data)

// ==================== §60 邀请活动（主版/OTG 两套配置独立） ====================
// 读全套配置（variant: '' 主版 / 'otg'）
export const getReferralSettings = (variant = '') => request.get('/admin/referral/settings', { params: { variant } })
// 保存配置 { variant, settings: {key: value} }
export const saveReferralSettings = (data) => request.post('/admin/referral/settings', data)
// 邀请关系列表（page/size/username）
export const getReferralRelations = (params) => request.get('/admin/referral/relations', { params })
// 领取流水列表（page/size/username）
export const getReferralRewards = (params) => request.get('/admin/referral/rewards', { params })
// 撤销邀请关系（SUCCESS 会回扣计数）
export const revokeReferralRelation = (id) => request.post(`/admin/referral/relations/${id}/revoke`)
// 保存相机快门值配置
export const setCameraShutterConfig = (data) => request.put('/config/camera-shutter', data)

// ==================== zjc_worker 流量整形子进程下发管理 ====================
// ⭐ §56.22：variant=''（主版 zjc_worker）/ 'otg'（PC-OTG 专版 zjc_worker_otg），版本/地址/状态完全独立
// 查看当前下发版本 + 下载地址前缀
export const getZjcVersion = (variant = '') => request.get('/admin/zjc/version', { params: { variant } })
// 设置下发版本 和/或 下载地址前缀（{ version, baseUrl, variant? }，发布新包后改此处，PC端据此重新下载安装）
export const setZjcVersion = (data) => request.post('/admin/zjc/version', data)
// 查看各PC安装情况
export const getZjcStatus = (variant = '') => request.get('/admin/zjc/status', { params: { variant } })
// ⭐ 2026-07-11：标记某台PC下次登录卸载 zjc_worker（{ pcDeviceId }）
export const zjcUninstall = (data) => request.post('/admin/zjc/uninstall', data)
// ⭐ 一键卸载（全部已上报PC），前端需二次确认（§56.22 可带 { variant: 'otg' } 只卸OTG变体）
export const zjcUninstallAll = (data = {}) => request.post('/admin/zjc/uninstall-all', data)
// ⭐ 撤销卸载标记（{ pcDeviceId }）
export const zjcUninstallCancel = (data) => request.post('/admin/zjc/uninstall-cancel', data)
// ⭐ §59 标记某台PC下次登录「重启」zjc_worker 服务（stop→start不重装，{ pcDeviceId, variant? }）
//    用途：worker进程在跑但长期没连上（pc:online一直不是subprocess）→ 重启清卡死连接
export const zjcRestart = (data) => request.post('/admin/zjc/restart', data)
// ⭐ §59 撤销重启标记（{ pcDeviceId, variant? }）
export const zjcRestartCancel = (data) => request.post('/admin/zjc/restart-cancel', data)
// ⭐ AI 白名单：查看（命中则该PC走原来fps逻辑，不因装了AI编程工具锁30）
export const getAiWhitelist = () => request.get('/admin/zjc/ai-whitelist')
// ⭐ AI 白名单：增删（{ pcDeviceId, action: 'add'|'remove' }）
export const setAiWhitelist = (data) => request.post('/admin/zjc/ai-whitelist', data)

// ==================== 系统配置管理 ====================

// 获取SRS配置
export const getSrsConfig = () => request.get('/admin/srs/config')

// 设置SRS配置
export const setSrsConfig = (data) => request.post('/admin/srs/config', data)

// ==================== SRT直推 流量（原积分） ====================
// 调整代理流量（amount 单位 GB 可带小数, 正=加, 负=减；不透支）
export const adjustAgentPoints = (data) => request.post('/admin/srt-points/adjust-agent', data)
// 调整用户充值流量（amount 单位 GB）
export const adjustUserPoints = (data) => request.post('/admin/srt-points/adjust-user', data)
// 关闭某账号以前单独开的 SRT码（12-25 起不再新开）。data: { userId }
export const closeSrtCode = (data) => request.post('/admin/srt-points/close-srt-code', data)
// 流量流水（amount/balanceAfter 单位 MB；ownerType=AGENT/USER 可空, ownerId 可空, page, size）
export const getPointsLogs = (params) => request.get('/admin/srt-points/logs', { params })
// SRT账户列表：{keyword, filter(srt/full/paid/all), page, size}，流量单位 MB
export const getSrtAccounts = (params) => request.get('/admin/srt-points/accounts', { params })
// 停用 / 启用某账号的 SRT码档（1920×1440 及以上），不封账号。data: { disabled, reason? }
export const setSrtHighDisabled = (userId, data) => request.post(`/admin/srt-points/accounts/${userId}/srt-high`, data)
// 各档位每小时消耗(GB) + 每日赠送(GB)
export const getSrtTrafficConfig = () => request.get('/admin/srt-points/traffic-config')
export const setSrtTrafficConfig = (data) => request.post('/admin/srt-points/traffic-config', data)

// 获取所有系统配置
export const getSystemConfigs = () => request.get('/admin/system/config')

// 设置系统配置
export const setSystemConfig = (data) => request.post('/admin/system/config', data)

// §72 重置设备硬件公钥（强制硬件密钥开启后，用户换机/重装被拒登时由客服重置）
export const clearDeviceKey = (data) => request.post('/admin/device-key/clear', data)
// §104 IP 归属地查询（用户管理列表手动点「查询」）
export const queryIpLocation = (ip) => request.get('/admin/ip-location', { params: { ip } })
// §104.9 仪表盘「当月开通详情」弹框（正式/升级/日试用 逐条明细，前端按 tab 分开）
export const getMonthlyActivations = (year, month) => request.get('/admin/dashboard/monthly-activations', { params: { year, month } })

// 删除系统配置
export const deleteSystemConfig = (key) => request.delete(`/admin/system/config/${key}`)

// ⭐ iOS 滤镜默认值 (PC 端 iosFilterPopup 滑块的 from/to/默认值/步进/联动)
//   GET 任何登录用户均可调用 (PC 客户端在打开滤镜面板时拉取)
//   PUT 通常需 admin 角色 (Spring Security 控制)
export const getIosFilterDefaults = () => request.get('/config/ios-filter-defaults')
export const setIosFilterDefaults = (data) => request.put('/config/ios-filter-defaults', data)

// ⭐ iOS 三链路 开关/硬件默认值/LUT (LUT/滤镜/硬件 三个总开关 + 增益/白平衡默认值 + 默认LUT名)
//   开关随登录接口下发给 iOS：打开=第一次/切档时运用对应默认值，关闭=该链路不走
export const getIosPipeline = () => request.get('/config/ios-pipeline')
export const setIosPipeline = (data) => request.put('/config/ios-pipeline', data)

// ==================== 安全防护 ====================

// 获取安全概览
export const getSecurityOverview = () => request.get('/admin/security/overview')

// 获取IP访问统计
export const getIpStats = (params) => request.get('/admin/security/ip-stats', { params })

// 获取可疑IP列表
export const getSuspiciousIps = (params) => request.get('/admin/security/suspicious-ips', { params })

// 获取黑名单列表
export const getBlacklist = () => request.get('/admin/security/blacklist')

// 添加IP到黑名单
export const addToBlacklist = (data) => request.post('/admin/security/blacklist', data)

// 批量添加到黑名单
export const batchAddToBlacklist = (data) => request.post('/admin/security/blacklist/batch', data)

// 从黑名单移除
export const removeFromBlacklist = (ip) => request.delete(`/admin/security/blacklist/${ip}`)

// 清空黑名单
export const clearBlacklist = () => request.delete('/admin/security/blacklist')

// 获取访问日志
export const getAccessLogs = (params) => request.get('/admin/security/access-logs', { params })

// 获取IP详情
export const getIpDetail = (ip, params) => request.get(`/admin/security/ip-detail/${ip}`, { params })

// 获取限流配置
export const getRateLimitConfig = () => request.get('/admin/security/rate-limit-config')

// 检查IP是否被封禁
export const checkIpBlocked = (ip) => request.get(`/admin/security/check-ip/${ip}`)

// 获取自动封禁配置
export const getAutoBlockConfig = () => request.get('/admin/security/auto-block/config')

// 设置自动封禁配置
export const setAutoBlockConfig = (data) => request.post('/admin/security/auto-block/config', data)

// 手动触发自动封禁
export const triggerAutoBlock = (data) => request.post('/admin/security/auto-block/trigger', data)

// 白名单管理
export const getWhitelist = () => request.get('/admin/security/whitelist')
export const addToWhitelist = (data) => request.post('/admin/security/whitelist', data)
export const removeFromWhitelist = (ip) => request.delete(`/admin/security/whitelist/${ip}`)
export const clearWhitelist = () => request.delete('/admin/security/whitelist')

// 服务器 SSH 防爆破（fail2ban）：配置 / 各服务器状态 / 解封
export const getSshGuard = () => request.get('/admin/security/ssh-guard')
export const saveSshGuardConfig = (data) => request.post('/admin/security/ssh-guard/config', data)
export const unbanSshGuard = (data) => request.post('/admin/security/ssh-guard/unban', data)

// 注册频率限制（各注册接口：同一 IP 建号后多少分钟内不能再建，0 = 不限）
export const getRegisterLimit = () => request.get('/admin/security/register-limit')
export const setRegisterLimit = (data) => request.post('/admin/security/register-limit', data)

// ==================== PC端激活码管理 ====================

// 获取PC端激活码配置
export const getPcCodeConfig = () => request.get('/admin/pc-codes/config')

// 获取PC端激活码统计
export const getPcCodeStats = () => request.get('/admin/pc-codes/stats')

// 生成PC端激活码
export const generatePcCodes = (data) => request.post('/admin/pc-codes/generate', data)

// 获取PC端激活码列表
export const getPcCodes = (params) => request.get('/admin/pc-codes', { params })

// 获取PC端激活日志
export const getPcCodeLogs = (params) => request.get('/admin/pc-codes/logs', { params })

// 管理员直接修改PC端账号等级（账号级管理）
export const changePcUserLevel = (data) => request.post('/admin/pc-codes/change-level', data)

// 管理员直接修改PC端账号到期时间（账号级管理）
export const changePcUserExpire = (data) => request.post('/admin/pc-codes/change-expire', data)

// 查询PC端账号激活列表（账号级管理）
export const getPcUsers = (params) => request.get('/admin/pc-users', { params })

// 管理员修改PC端设备等级（旧版设备级，保留兼容）
export const changePcDeviceLevel = (data) => request.post('/admin/pc-codes/change-device-level', data)

// 管理员修改PC端设备到期时间（旧版设备级，保留兼容）
export const changePcDeviceExpire = (data) => request.post('/admin/pc-codes/change-device-expire', data)

// 查询PC端设备激活列表（旧版设备级，保留兼容）
export const getPcDevices = (params) => request.get('/admin/pc-devices', { params })

// ==================== 代理下级用户与操作日志 ====================

// 获取代理简要列表（供下拉选择）
export const getAgentSimpleList = () => request.get('/admin/agents/simple-list')

// 获取代理下级用户
export const getAgentSubUsers = (params) => request.get('/admin/agents/sub-users', { params })

// 获取代理iOS激活日志
export const getAgentActivationLogs = (params) => request.get('/admin/agents/activation-logs', { params })

// 获取代理等级变更日志
export const getAgentMemberChangeLogs = (params) => request.get('/admin/agents/member-change-logs', { params })

// 获取代理PC操作日志
export const getAgentPcLogs = (params) => request.get('/admin/agents/pc-logs', { params })

// 获取代理移机日志
export const getAgentTransferLogs = (params) => request.get('/admin/agents/transfer-logs', { params })

// 获取代理配额分配日志
export const getAgentQuotaLogs = (params) => request.get('/admin/agents/quota-logs', { params })

// 获取代理生成的激活码
export const getAgentActivationCodes = (params) => request.get('/admin/agents/activation-codes', { params })

// 获取代理操作统计
export const getAgentOperationStats = (id) => request.get(`/admin/agents/${id}/operation-stats`)

// 获取代理操作统计（按时间段）
export const getAgentOperationStatsByDate = (id, params) => request.get(`/admin/agents/${id}/operation-stats-by-date`, { params })

// ==================== §93 日志文件（手动上传/下载，替代微信传文件） ====================

// 列出有文件的日期
export const getLogFileDates = () => request.get('/admin/logfile/dates')

// 列出某日期下所有文件
export const listLogFiles = (date) => request.get('/admin/logfile/list', { params: { date } })

// 下载单个文件
export const downloadLogFile = (date, name) =>
  request.get('/admin/logfile/download', { params: { date, name }, responseType: 'blob', timeout: 300000 })

// 删除文件（name 不传 = 删整天）
export const deleteLogFile = (date, name) => request.delete('/admin/logfile', { params: { date, name } })

// 总后台侧上传（与客户上传页同一接口）
export const uploadLogFile = (formData) =>
  request.post('/logfile/upload', formData, { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 300000 })

// ==================== PC 网络诊断报告（netdiag.exe 上传） ====================

export const getNetDiagDates = () => request.get('/admin/netdiag/dates')

export const listNetDiag = (date) => request.get('/admin/netdiag/list', { params: { date } })

export const downloadNetDiag = (date, name) =>
  request.get('/admin/netdiag/download', { params: { date, name }, responseType: 'blob', timeout: 120000 })

export const deleteNetDiag = (date, name) => request.delete('/admin/netdiag', { params: { date, name } })

// 12-06 用户归属转让（二级代理那边叫「过户」，走 /agent/members/{id}/owner-transfer）
export const getMemberOwnerAgent = (userId) => request.get(`/admin/members/${userId}/owner-agent`)
export const transferMemberAgent = (userId, data) => request.post(`/admin/members/${userId}/transfer-agent`, data)
export const getMemberAgentTransferHistory = (userId) => request.get(`/admin/members/${userId}/agent-transfer-history`)