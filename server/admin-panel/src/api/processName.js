import request from './request'

// ==================== 进程名称管理 ====================

// 获取进程名称列表
export const getProcessNames = () => request.get('/admin/process-names')

// 新增进程名称
export const createProcessName = (data) => request.post('/admin/process-names', data)

// 批量新增进程名称
export const batchCreateProcessNames = (data) => request.post('/admin/process-names/batch', data)

// 修改进程名称
export const updateProcessName = (id, data) => request.put(`/admin/process-names/${id}`, data)

// 删除进程名称
export const deleteProcessName = (id) => request.delete(`/admin/process-names/${id}`)
