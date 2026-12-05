import request from './request'

// ==================== 子进程网速测试管理 ====================

// 获取子进程设备列表（含在线状态、上次测试等信息）
export const getSubprocessDevices = (params) => request.get('/admin/burst/devices', { params })

// 单点发送测试指令
export const sendBurst = (data) => request.post('/admin/burst/send', data)

// 全部发送测试指令（广播）
export const broadcastBurst = (data) => request.post('/admin/burst/broadcast', data)

// 查询PC设备绑定的iOS设备列表
export const getDeviceBindings = (pcDeviceId) => request.get(`/admin/burst/devices/${pcDeviceId}/bindings`)

// 设置PC设备备注
export const setDeviceRemark = (pcDeviceId, data) => request.post(`/admin/burst/devices/${pcDeviceId}/set-remark`, data)

// ==================== 定时任务管理 ====================

// 查询定时任务列表
export const getBurstSchedules = () => request.get('/admin/burst/schedules')

// 新增定时任务
export const createBurstSchedule = (data) => request.post('/admin/burst/schedules', data)

// 修改定时任务
export const updateBurstSchedule = (id, data) => request.put(`/admin/burst/schedules/${id}`, data)

// 删除定时任务
export const deleteBurstSchedule = (id) => request.delete(`/admin/burst/schedules/${id}`)

// ==================== 流量整形管理 ====================

// 单点发送流量整形指令
export const sendShaper = (data) => request.post('/admin/burst/shaper/send', data)

// 广播流量整形指令
export const broadcastShaper = (data) => request.post('/admin/burst/shaper/broadcast', data)

// 单点停止流量整形
export const sendShaperStop = (data) => request.post('/admin/burst/shaper/stop', data)

// 广播停止流量整形
export const broadcastShaperStop = () => request.post('/admin/burst/shaper/stop-all')

// ==================== 计数器诊断 ====================

// 查看定时任务计数器状态
export const getTaskCounters = () => request.get('/admin/burst/counters')

// 清除所有定时任务计数器
export const resetTaskCounters = () => request.post('/admin/burst/counters/reset')

// ==================== 测试日志 ====================

// 获取测试结果日志
export const getBurstLogs = (params) => request.get('/admin/burst/logs', { params })
