import request from './request'

// 客户API

// 登录
export const agentLogin = (data) => request.post('/agent/login', data)

// 获取个人信息
export const getProfile = () => request.get('/agent/profile')

// 修改密码
export const changePassword = (data) => request.post('/agent/change-password', data)

// 激活码管理
export const generateCodes = (data) => request.post('/agent/codes/generate', data)
export const getMyCodes = (params) => request.get('/agent/codes', { params })

// 激活记录
export const getMyActivationLogs = (params) => request.get('/agent/activation-logs', { params })

// 配额记录
export const getMyQuotaLogs = (params) => request.get('/agent/quota-logs', { params })

// PC端账号搜索（账号级：用于代理按账号升级PC等级）
export const searchPcUser = (params) => request.get('/agent/pc-codes/search-user', { params })

// 代理升级PC端账号至至尊版（账号级）
export const upgradePcUser = (data) => request.post('/agent/pc-codes/upgrade-user', data)

// 获取代理的PC至尊版配额
export const getPcQuota = () => request.get('/agent/pc-codes/quota')

// 旧版：PC端设备搜索（设备级，保留兼容）
export const searchPcDevice = (params) => request.get('/agent/pc-codes/search-device', { params })

// 旧版：代理升级PC端设备至至尊版（设备级，保留兼容）
export const upgradePcDevice = (data) => request.post('/agent/pc-codes/upgrade-device', data)
