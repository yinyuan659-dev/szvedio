// 账号指定节点（SRS / SRT 各一份）的到期时间：单位小时（日卡要按小时），0 = 不到期，到期后登录按自动分配

const pad = (n) => String(n).padStart(2, '0')
const fmt = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`

/** 列表「到期」列文字 */
export const expireLabel = (expireAt, expired, remainingHours) => {
  if (!expireAt) return '不到期'
  const t = fmt(new Date(expireAt))
  if (expired) return `已到期（${t}）`
  return `${t}（剩 ${remainingHours ?? '?'} 小时）`
}

/** 输入 N 小时后的到期时刻预览 */
export const previewExpire = (hours) => {
  const h = Number(hours) || 0
  if (h <= 0) return '不到期'
  return fmt(new Date(Date.now() + h * 3600 * 1000)) + ' 到期'
}

/** 打开编辑时的默认小时数：剩余小时，不到期 = 0 */
export const initHours = (expireAt, expired, remainingHours) => (!expireAt || expired ? 0 : Number(remainingHours) || 0)
