import { reactive } from 'vue'
import axios from 'axios'

// 会员等级名：1~4 固定，第 5 级（超超高帧）总后台「系统配置」可改，启动时从后端取
export const LEVEL_NAMES = reactive({ 0: '试用', 1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: '超超高帧' })
export const MAX_LEVEL = 5
export const LEVELS = [1, 2, 3, 4, 5]

export const levelName = (l) => LEVEL_NAMES[l] ?? (l ?? '-')

// 升级路径 [首次开通等级, 升到的每一级…]（后端 LevelPathService）
export const levelPathText = (path) => path.map(levelName).join(' → ')

// 只升一次的写明从几级到几级；连续升级的看箭头
export const levelPathNote = (path) => path?.length === 2
  ? (path[1] > path[0] ? `从 ${levelName(path[0])} 升级到 ${levelName(path[1])}` : `从 ${levelName(path[0])} 改成 ${levelName(path[1])}`)
  : ''

export const loadLevelNames = async () => {
  try {
    const { data } = await axios.get('/api/auth/level-names')
    if (data?.level5Name) LEVEL_NAMES[5] = data.level5Name
  } catch { /* 老后端没有该接口：用默认名 */ }
}

// 配额类型名（与后端 AgentService.allocateQuota 一致）
export const quotaTypeName = (t) => ({
  1: '高清', 2: '超清', 3: '超高清', 4: '超高帧', 5: '超清升级', 6: '超高清升级', 7: '超高帧升级', 8: '日试用', 9: '移机',
  10: 'PC至尊版', 11: 'OTG码(旧)', 12: 'SRT全码', 13: 'OTG-1', 14: 'OTG-2', 15: 'OTG-3', 16: 'OTG-4',
  17: LEVEL_NAMES[5], 18: LEVEL_NAMES[5] + '升级', 19: 'PC原画质',
  20: 'OTG-2升级', 21: 'OTG-3升级', 22: 'OTG-4升级'
})[t] ?? t
