import { ElMessage, ElMessageBox } from 'element-plus'
import { resetDeviceUserOverride, resetDeviceUserChip, exitDeviceUserApp } from '@/api/agent'

// 子代理「重置设备覆盖 / 重置芯片 / 退出程序」：总后台「客户管理 → 权限 → 重置设备覆盖」同一个范围（无 / 名下 / 全网），
// 「用户节点 / 设备重置」页和「会员管理」操作列共用。
// row 要有 id、deviceId；name = 确认框里显示的账号或昵称。返回 true = 已执行（调用方刷新列表）；
// 接口报错由请求拦截器统一弹提示，这里只返回 false。

const ask = async (text, title, okText) => {
  try {
    await ElMessageBox.confirm(text, title, { type: 'warning', confirmButtonText: okText, cancelButtonText: '取消' })
    return true
  } catch {
    return false
  }
}

export async function resetOverride(row, name) {
  const ok = await ask(
    `重置 ${name} 的设备覆盖并释放设备号？下次登录将重新绑定设备（换手机时用）。`
      + '客户是卸载重装、提示「已绑定其他手机的安全密钥」登不上的，请改点「重置芯片」——重置设备覆盖会清空设备号，清空后这里就点不了重置芯片。',
    '重置设备覆盖', '重置')
  if (!ok) return false
  try {
    const res = await resetDeviceUserOverride(row.id)
    ElMessage.success(res.message || '已重置')
    return true
  } catch {
    return false
  }
}

export async function resetChip(row, name) {
  if (!row.deviceId) {
    ElMessage.warning('这个账号还没有设备号，不用重置')
    return false
  }
  const ok = await ask(
    `确定重置 ${name} 的芯片吗？设备号：${row.deviceId}。`
      + '重置后客户重新登录时会登记手机新的芯片密钥（用于卸载重装 / 换机后提示「已绑定其他手机的安全密钥」登不上）。请先确认是客户本人。',
    '重置芯片', '重置')
  if (!ok) return false
  try {
    const res = await resetDeviceUserChip(row.id)
    if (res.hadKey) ElMessage.success(res.message || '已重置，客户重新登录即可')
    else ElMessage.info(res.message || '这个设备号本来就没有登记芯片，不用重置')
    return true
  } catch {
    return false
  }
}

export async function exitApp(row, name) {
  if (!row.deviceId) {
    ElMessage.warning('这个账号还没有设备号（没登录过手机）')
    return false
  }
  const ok = await ask(
    `确定让 ${name} 的手机退出程序吗？设备号：${row.deviceId}。`
      + '手机会停止推流并直接关闭 App（不提示），客户需要自己重新打开。App 没开着就收不到。',
    '退出程序', '退出程序')
  if (!ok) return false
  try {
    const res = await exitDeviceUserApp(row.id)
    if (res.online) ElMessage.success(res.message || '已发送退出指令')
    else ElMessage.warning(res.message || '已发送退出指令（手机当前没在推流）')
    return true
  } catch {
    return false
  }
}
