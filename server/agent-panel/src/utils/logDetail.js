import { levelName, quotaTypeName, levelPathText, levelPathNote } from '@/utils/levels'
import { changeTypeName, codeTypeName, formatTime } from '@/utils/search'

// 日志详情里的「会员现在的资料」，后端每一行都带（AgentLogService）
export const memberItems = (row) => row.memberDeleted
  ? [['会员资料', '账号已删除']]
  : [
      ['会员类型', row.platform],
      ['设备号', row.deviceId],
      ['现在的等级', row.currentLevel ? levelName(row.currentLevel) : '未开通'],
      ['开通时间', formatTime(row.openedAt)],
      ['到期时间', formatTime(row.expireAt)],
      ...(row.trialCardExpireAt ? [['日试用', formatTime(row.trialCardExpireAt) + ' 到期（原等级不变）']] : []),
      ['谁开通的', row.openedBy],
      ['注册时间', formatTime(row.registeredAt)],
      ['状态', row.banned ? '已封禁' : '正常'],
      ['账号所属人备注', row.ownerRemark],
      ['会员备注', row.memberRemark]
    ]

export const activationItems = (row) => [
  ['昵称', row.nickname],
  ['时间', formatTime(row.createdAt)],
  ['结果', row.success ? '成功' : '失败：' + (row.failReason || '-')],
  ['等级', row.levelPath?.length ? levelPathText(row.levelPath) : levelName(row.level)],
  ...(levelPathNote(row.levelPath) ? [['升级说明', levelPathNote(row.levelPath)]] : []),
  ...(row.movedTo ? [['已移机到', row.movedTo]] : []),
  ['激活码', row.activationCode],
  ['码类型', codeTypeName(row.codeType)],
  ['方式', row.deviceInfo],
  ['操作人', row.subOperator || '二级代理本人 / 会员自己输码'],
  ['IP地址', row.ipAddress],
  ...memberItems(row)
]

export const memberChangeItems = (row) => [
  ['昵称', row.nickname],
  ['时间', formatTime(row.createdAt)],
  ['变更类型', changeTypeName(row.changeType)],
  ['等级变化', `${levelName(row.oldLevel ?? 0)} → ${levelName(row.newLevel ?? 0)}`],
  ['原到期时间', formatTime(row.oldExpireAt)],
  ['新到期时间', formatTime(row.newExpireAt)],
  ['激活码', row.activationCode],
  ['操作人', row.subOperator || row.operatorName],
  ['说明', row.remark],
  ['IP地址', row.ipAddress],
  ...memberItems(row)
]

export const transferItems = (row) => [
  ['移出账号', row.nicknameA],
  ['移出方类型', row.platformA],
  ['移入账号', row.nicknameB],
  ['移入方类型', row.platformB],
  ['时间', formatTime(row.createdAt)],
  ['原归属代理', row.fromAgentName],
  ['移出方原设备', row.oldDeviceA],
  ['移入方原设备', row.oldDeviceB],
  ['移机码', row.transferCode],
  ['移机备注', row.remark],
  ['操作人', row.subOperator || row.operatorName],
  ['IP地址', row.ipAddress],
  ['移出方备注', row.remarkA],
  // 上面已经有移入方移机当时的类型，这里不再重复
  ['账号所属人备注', row.ownerRemark],
  ...memberItems(row).filter(([k]) => k !== '会员类型' && k !== '账号所属人备注').map(([k, v]) => ['移入方' + k, v])
]

export const quotaItems = (row) => [
  ['配额类型', quotaTypeName(row.level)],
  ['变动数量', (row.amount > 0 ? '+' : '') + row.amount],
  ['原因', row.reason],
  ['操作人', row.subOperator || row.adminUsername],
  ['时间', formatTime(row.createdAt)]
]

export const pcLevelName = (l) => ({ 1: '豪华版', 2: '至尊版' })[l] || '-'

export const pcLogItems = (row) => [
  ['PC 账号', row.nickname],
  ['时间', formatTime(row.createdAt)],
  ['操作类型', row.operationTypeName],
  ['等级变化', `${pcLevelName(row.oldLevel)} → ${pcLevelName(row.newLevel)}`],
  ['时长', row.durationMonths ? row.durationMonths + ' 个月' : ''],
  ['原到期时间', formatTime(row.oldExpireAt)],
  ['新到期时间', formatTime(row.newExpireAt)],
  ['激活码', row.code],
  ['操作人', row.subOperator || row.operator],
  ['说明', row.remark],
  ['现在的等级', pcLevelName(row.currentLevel)],
  ['开通时间', formatTime(row.openedAt)],
  ['到期时间', formatTime(row.expireAt)],
  ['设备号', row.deviceId],
  ['状态', row.banned ? '已封禁' : '正常'],
  ['账号备注', row.memberRemark]
]
