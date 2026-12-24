import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

// 总后台功能下放（默认关）：两个范围型 0 无 / 1 名下 / 2 全网，其余布尔
const EXTRA_LEVEL_KEYS = ['permResetOverride', 'permStreamNode']
// canRechargeAllMembers = 总后台「充值·全网」（12-07）：充值流量能不能充不在自己名下的会员，只用于页面提示，接口里另有校验
const EXTRA_BOOL_KEYS = ['permMessages', 'permAppOps', 'permSrtNodes', 'permSrtParams', 'permSrsNodes', 'permLoginMode', 'permPcRename', 'canRechargeAllMembers', 'canManageSubAccounts']
// 开通 SRT全码 / 第 5 级的范围：1 名下（默认）/ 2 全网（SRT全码 = 不限归属；第 5 级 = 另可开不在任何代理名下的账号）
const SCOPE_KEYS = ['permSrtFullScope', 'permLv5Scope']

export function pickExtraPerms(src = {}) {
  const out = {}
  for (const k of EXTRA_LEVEL_KEYS) out[k] = Number(src[k]) || 0
  for (const k of EXTRA_BOOL_KEYS) out[k] = src[k] === true
  for (const k of SCOPE_KEYS) out[k] = Number(src[k]) === 2 ? 2 : 1
  return out
}

export const useUserStore = defineStore('user', () => {
  const token = ref(localStorage.getItem('agent_token') || '')
  const userInfo = ref(JSON.parse(localStorage.getItem('agent_info') || '{}'))

  const isLoggedIn = computed(() => !!token.value)
  const username = computed(() => userInfo.value.username || '')
  const nickname = computed(() => userInfo.value.nickname || userInfo.value.username || '')
  const agentId = computed(() => userInfo.value.id || null)
  const canManageAgents = computed(() => userInfo.value.canManageAgents || false)
  // §56.10 移机权限（默认开启；总后台可按代理关闭）。undefined（老缓存）视为开启
  const canTransfer = computed(() => userInfo.value.canTransfer !== false)
  // §56.29 会员管理 / 操作日志 权限（默认开启；总后台可按代理关闭）。undefined（老缓存）视为开启
  const canManageMembers = computed(() => userInfo.value.canManageMembers !== false)
  const canViewOperationLogs = computed(() => userInfo.value.canViewOperationLogs !== false)
  // §56.32 查看会员密码 / 搜索会员 / 重置会员 权限（默认开启；总后台可按代理关闭）
  const canViewMemberPassword = computed(() => userInfo.value.canViewMemberPassword !== false)
  const canSearchMembers = computed(() => userInfo.value.canSearchMembers !== false)
  const canResetMembers = computed(() => userInfo.value.canResetMembers !== false)
  // §58 会员管理细分权限：会员列表 / 升级 / 改等级 / 备注 / 封禁（默认开启；总后台可按代理关闭）
  const canViewMemberList = computed(() => userInfo.value.canViewMemberList !== false)
  const canUpgradeMembers = computed(() => userInfo.value.canUpgradeMembers !== false)
  const canChangeMemberLevel = computed(() => userInfo.value.canChangeMemberLevel !== false)
  const canRemarkMembers = computed(() => userInfo.value.canRemarkMembers !== false)
  const canBanMembers = computed(() => userInfo.value.canBanMembers !== false)
  // §59 移机记录（追踪账本）查看权限（默认开启；总后台可按代理关闭）
  const canViewTransferLog = computed(() => userInfo.value.canViewTransferLog !== false)
  // §59d PC端等级修改 / 延长等级时间（口径相反：默认关闭，总后台显式开通才为 true；老缓存 undefined=关闭）
  const canChangePcLevel = computed(() => userInfo.value.canChangePcLevel === true)
  const canChangePcExpire = computed(() => userInfo.value.canChangePcExpire === true)
  const permResetOverride = computed(() => Number(userInfo.value.permResetOverride) || 0)
  const permStreamNode = computed(() => Number(userInfo.value.permStreamNode) || 0)
  const permSrtFullScope = computed(() => Number(userInfo.value.permSrtFullScope) === 2 ? 2 : 1)
  const permLv5Scope = computed(() => Number(userInfo.value.permLv5Scope) === 2 ? 2 : 1)
  const canRechargeAllMembers = computed(() => userInfo.value.canRechargeAllMembers === true)
  /** 路由 meta.perm 用：数值型 >0 或布尔 true 即有权限 */
  function hasPerm(key) {
    const v = userInfo.value[key]
    return typeof v === 'number' ? v > 0 : v === true
  }

  /** 进后台时用 /agent/profile 刷新下放权限，总后台改了不用重新登录 */
  function refreshExtraPerms(profile) {
    setUserInfo({ ...userInfo.value, ...pickExtraPerms(profile) })
  }

  function setToken(newToken) {
    token.value = newToken
    localStorage.setItem('agent_token', newToken)
  }

  function setUserInfo(info) {
    userInfo.value = info
    localStorage.setItem('agent_info', JSON.stringify(info))
  }

  function logout() {
    token.value = ''
    userInfo.value = {}
    localStorage.removeItem('agent_token')
    localStorage.removeItem('agent_info')
  }

  return {
    token,
    userInfo,
    isLoggedIn,
    username,
    nickname,
    agentId,
    canManageAgents,
    canTransfer,
    canManageMembers,
    canViewOperationLogs,
    canViewMemberPassword,
    canSearchMembers,
    canResetMembers,
    canViewMemberList,
    canUpgradeMembers,
    canChangeMemberLevel,
    canRemarkMembers,
    canBanMembers,
    canViewTransferLog,
    canChangePcLevel,
    canChangePcExpire,
    permResetOverride,
    permStreamNode,
    permSrtFullScope,
    permLv5Scope,
    canRechargeAllMembers,
    hasPerm,
    refreshExtraPerms,
    setToken,
    setUserInfo,
    logout
  }
})

