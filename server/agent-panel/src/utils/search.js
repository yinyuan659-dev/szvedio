import { computed } from 'vue'
import { LEVEL_NAMES } from '@/utils/levels'

// 各列表搜索条件的选项和参数（后端 AgentSearchQuery，记事本用的是同一套接口）

export const PLATFORMS = [
  { value: 'VIP_VIEW', label: 'iOS' },
  { value: 'ANDROID_VIEW', label: 'Android' },
  { value: 'ANDROID_OTG_VIEW', label: 'Android-otg' },
  { value: 'ANDROID_SRT_VIEW', label: 'Android-srt' },
  { value: 'ANDROID_CS_VIEW', label: 'Android-cs' },
  { value: 'ANDROID_JFQ_VIEW', label: 'Android-jfq' }
]

// 会员类型的标签颜色
export const platformTagType = (p) => ({
  iOS: '', Android: 'success', 'Android-otg': 'warning', 'Android-srt': 'danger', 'Android-cs': 'primary', 'Android-jfq': 'primary'
})[p] ?? 'info'

export const KEYWORD_FIELDS = [
  { value: 'nickname', label: '昵称/账号' },
  { value: 'deviceId', label: '设备号' },
  { value: 'remark', label: '备注' },
  { value: 'ownerRemark', label: '账号所属人备注' }
]

export const OPEN_TYPES = [
  { value: 'normal', label: '正式' },
  { value: 'trial', label: '日试用' },
  { value: 'otg', label: 'OTG码' },
  { value: 'upgraded', label: '升级过的' }
]

export const MEMBER_TIME_FIELDS = [
  { value: 'activated', label: '开通时间' },
  { value: 'expire', label: '到期时间' },
  { value: 'created', label: '注册时间' },
  { value: 'login', label: '最近登录' }
]

// 等级，0 = 未开通 / 试用。第 5 级名字总后台可改，所以是 computed
export const levelOptions = (withZero, zeroLabel = '未开通') => computed(() =>
  [...(withZero ? [{ value: 0, label: zeroLabel }] : []), ...[1, 2, 3, 4, 5].map(v => ({ value: v, label: LEVEL_NAMES[v] }))])

// 码类型。升级码包括主版和 OTG
export const CODE_TYPES = [
  { value: '1', label: '普通激活码' },
  { value: '2,6', label: '升级码' },
  { value: '3', label: '日试用码' },
  { value: '4', label: 'OTG码' },
  { value: '5', label: 'SRT全码' }
]
export const codeTypeName = (t) => ({ 1: '普通激活码', 2: '升级码', 3: '日试用码', 4: 'OTG码', 5: 'SRT全码', 6: 'OTG升级码' })[t] || '-'

export const CHANGE_TYPES = [
  { value: 'BACKEND_ACTIVATE', label: '后台开通' },
  { value: 'ACTIVATE', label: '激活' },
  { value: 'LEVEL_CHANGE', label: '等级变更' },
  { value: 'EXPIRE_CHANGE', label: '到期变更' },
  { value: 'INFO_CHANGE', label: '信息变更' },
  { value: 'TO_TRIAL', label: '改为试用' },
  { value: 'TRANSFER_OUT', label: '移机转出' },
  { value: 'TRANSFER_IN', label: '移机转入' },
  { value: 'OWNER_OUT', label: '过户转出' },
  { value: 'OWNER_IN', label: '过户转入' },
  { value: 'STAFF_MOVE', label: '子帐户过户' },
  { value: 'BAN', label: '封禁' },
  { value: 'UNBAN', label: '解封' }
]
export const changeTypeName = (t) => CHANGE_TYPES.find(x => x.value === t)?.label || t || '-'

/** 表单 → 请求参数：空的不传；没选时间就不传「搜哪个时间」 */
export const toParams = (form) => {
  const out = {}
  for (const [k, v] of Object.entries(form)) {
    const value = typeof v === 'string' ? v.trim() : v
    if (value !== '' && value !== null && value !== undefined) out[k] = value
  }
  if (!out.from && !out.to) delete out.timeField
  if (!out.keyword) delete out.keywordField
  return out
}

export const formatTime = (s) => (s ? String(s).replace('T', ' ').substring(0, 16) : '-')
