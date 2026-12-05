import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/Login.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/',
    component: () => import('@/layouts/MainLayout.vue'),
    redirect: '/dashboard',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/Dashboard.vue'),
        meta: { title: '仪表盘', icon: 'Odometer' }
      },
      {
        path: 'agents',
        name: 'Agents',
        component: () => import('@/views/admin/Agents.vue'),
        meta: { title: '客户管理', icon: 'User', adminOnly: true }
      },
      {
        path: 'agents/:id',
        name: 'AgentDetail',
        component: () => import('@/views/admin/AgentDetail.vue'),
        meta: { title: '客户详情', adminOnly: true, hidden: true }
      },
      {
        path: 'agent-operations',
        name: 'AgentOperations',
        component: () => import('@/views/admin/AgentOperations.vue'),
        meta: { title: '操作运营', icon: 'DataAnalysis', adminOnly: true }
      },
      {
        path: 'members',
        name: 'Members',
        component: () => import('@/views/admin/Members.vue'),
        meta: { title: '会员管理', icon: 'UserFilled', adminOnly: true }
      },
      {
        path: 'member-change-logs',
        name: 'MemberChangeLogs',
        component: () => import('@/views/admin/MemberChangeLogs.vue'),
        meta: { title: '等级变更记录', icon: 'DocumentCopy', adminOnly: true }
      },
      {
        path: 'transfer',
        name: 'Transfer',
        component: () => import('@/views/admin/Transfer.vue'),
        meta: { title: '移机操作', icon: 'Sort', adminOnly: true }
      },
      {
        path: 'transfer-codes',
        name: 'TransferCodes',
        component: () => import('@/views/admin/TransferCodes.vue'),
        meta: { title: '移机码管理', icon: 'Ticket', adminOnly: true }
      },
      {
        path: 'codes',
        name: 'Codes',
        component: () => import('@/views/Codes.vue'),
        meta: { title: '激活码管理', icon: 'Key' }
      },
      {
        path: 'pc-codes',
        name: 'PcCodes',
        component: () => import('@/views/admin/PcCodes.vue'),
        meta: { title: 'PC端激活码', icon: 'Monitor', adminOnly: true }
      },
      {
        path: 'activation-logs',
        name: 'ActivationLogs',
        component: () => import('@/views/ActivationLogs.vue'),
        meta: { title: '激活记录', icon: 'List', hidden: true }
      },
      {
        path: 'quota-logs',
        name: 'QuotaLogs',
        component: () => import('@/views/QuotaLogs.vue'),
        meta: { title: '配额记录', icon: 'Document', hidden: true }
      },
      {
        path: 'operation-logs',
        name: 'OperationLogs',
        component: () => import('@/views/OperationLogs.vue'),
        meta: { title: '操作日志', icon: 'Notebook' }
      },
      {
        path: 'users',
        name: 'Users',
        component: () => import('@/views/admin/Users.vue'),
        meta: { title: '用户管理', icon: 'Tickets', adminOnly: true }
      },
      {
        path: 'stream-ip',
        name: 'StreamIpConfig',
        component: () => import('@/views/admin/StreamIpConfig.vue'),
        meta: { title: '推流IP管理', icon: 'Connection', adminOnly: true }
      },
      {
        path: 'messages',
        name: 'Messages',
        component: () => import('@/views/admin/Messages.vue'),
        meta: { title: '留言管理', icon: 'ChatLineRound', adminOnly: true }
      },
      {
        path: 'burst-control',
        name: 'BurstControl',
        component: () => import('@/views/admin/BurstControl.vue'),
        meta: { title: '网速测试', icon: 'Lightning', adminOnly: true, parentMenu: 'speed-test' }
      },
      {
        path: 'burst-schedules',
        name: 'BurstSchedules',
        component: () => import('@/views/admin/BurstSchedules.vue'),
        meta: { title: '定时测试', icon: 'Timer', adminOnly: true, parentMenu: 'speed-test' }
      },
      {
        path: 'inactive-android',
        name: 'InactiveAndroid',
        component: () => import('@/views/admin/InactiveAccounts.vue'),
        meta: { title: 'Android未激活', icon: 'Cellphone', adminOnly: true, parentMenu: 'inactive', platform: 'android' }
      },
      {
        path: 'inactive-ios',
        name: 'InactiveIos',
        component: () => import('@/views/admin/InactiveAccounts.vue'),
        meta: { title: 'iOS未激活', icon: 'Iphone', adminOnly: true, parentMenu: 'inactive', platform: 'ios' }
      },
      {
        path: 'process-names',
        name: 'ProcessNames',
        component: () => import('@/views/admin/ProcessNames.vue'),
        meta: { title: '进程名称管理', icon: 'Cpu', adminOnly: true }
      },
      {
        path: 'system-config',
        name: 'SystemConfig',
        component: () => import('@/views/admin/SystemConfig.vue'),
        meta: { title: '系统配置', icon: 'Setting', adminOnly: true }
      },
      {
        // PC 账号：每个账号最多电脑数、二级密码名称 / 默认值
        path: 'pc-settings',
        name: 'PcSettings',
        component: () => import('@/views/admin/PcSettings.vue'),
        meta: { title: 'PC设置', icon: 'Monitor', adminOnly: true }
      },
      {
        path: 'trial-config',
        name: 'TrialConfig',
        component: () => import('@/views/admin/TrialConfig.vue'),
        meta: { title: '试用配置', icon: 'Clock', adminOnly: true }
      },
      {
        path: 'app-config',
        name: 'AppConfig',
        component: () => import('@/views/admin/AppConfig.vue'),
        meta: { title: 'App配置', icon: 'Iphone', adminOnly: true }
      },
      {
        // §134/§137 SRT管理 → 参数设置：全局默认 + 按账号覆盖
        path: 'srt-direct',
        name: 'SrtDirect',
        component: () => import('@/views/admin/SrtDirect.vue'),
        meta: { title: 'SRT参数设置', icon: 'Setting', adminOnly: true }
      },
      {
        // §137 SRT管理 → 节点管理：MediaMTX 节点列表 + 实时状态 + 账号指定节点
        path: 'srt-nodes',
        name: 'SrtNodes',
        component: () => import('@/views/admin/SrtNodes.vue'),
        meta: { title: 'SRT节点管理', icon: 'Connection', adminOnly: true }
      },
      {
        // §137 SRT管理 → 流量统计：实时（每路流/连接）+ 节点·日 + 按流·日
        path: 'srt-traffic',
        name: 'SrtTraffic',
        component: () => import('@/views/admin/SrtTraffic.vue'),
        meta: { title: 'SRT流量统计', icon: 'DataLine', adminOnly: true }
      },
      {
        path: 'login-ad',
        name: 'LoginAd',
        component: () => import('@/views/admin/LoginAd.vue'),
        meta: { title: '广告管理', icon: 'Promotion', adminOnly: true }
      },
      {
        path: 'referral',
        name: 'Referral',
        component: () => import('@/views/admin/Referral.vue'),
        meta: { title: '邀请活动', icon: 'Present', adminOnly: true }
      },
      {
        path: 'p2p-logs',
        name: 'P2PLogs',
        component: () => import('@/views/admin/P2PLogs.vue'),
        meta: { title: 'P2P日志', icon: 'Document', adminOnly: true }
      },
      {
        path: 'log-files',
        name: 'LogFiles',
        component: () => import('@/views/admin/LogFiles.vue'),
        meta: { title: '日志文件', icon: 'FolderOpened', adminOnly: true }
      },
      {
        path: 'net-diag',
        name: 'NetDiag',
        component: () => import('@/views/admin/NetDiag.vue'),
        meta: { title: '网络诊断报告', icon: 'Connection', adminOnly: true }
      },
      {
        // OTG设置：4 个会员等级的分辨率上限（PC-OTG 按等级限制可选档位）
        path: 'otg-settings',
        name: 'OtgSettings',
        component: () => import('@/views/admin/OtgSettings.vue'),
        meta: { title: 'OTG设置', icon: 'Cpu', adminOnly: true }
      },
      {
        // SRT管理 → 流量 / SRT全码：档位流量消耗、每日赠送、调代理&用户流量、开通 SRT全码、给代理加配额、时长配置、流水
        path: 'srt-points',
        name: 'SrtPoints',
        component: () => import('@/views/admin/SrtPoints.vue'),
        meta: { title: '流量/SRT全码', icon: 'Coin', adminOnly: true }
      },
      {
        // SRT管理 → SRT账户：已开通 SRT全码 / 有流量的账户，剩余 GB、用量、充值开通、个人流水
        path: 'srt-accounts',
        name: 'SrtAccounts',
        component: () => import('@/views/admin/SrtAccounts.vue'),
        meta: { title: 'SRT账户', icon: 'User', adminOnly: true }
      },
      {
        // §143 SRT管理 → SRT日志：上报开关 + 按推流ID浏览/在线查看/下载（Android-srt + pc-srt）
        path: 'srt-logs',
        name: 'SrtLogs',
        component: () => import('@/views/admin/SrtLogs.vue'),
        meta: { title: 'SRT日志', icon: 'Document', adminOnly: true }
      },
      {
        path: 'otg-logs',
        name: 'OtgLogs',
        component: () => import('@/views/admin/OtgLogs.vue'),
        meta: { title: 'OTG日志', icon: 'VideoCamera', adminOnly: true }
      },
      {
        path: 'login-record-logs',
        name: 'LoginRecordLogs',
        component: () => import('@/views/admin/LoginRecordLogs.vue'),
        meta: { title: 'Android登录记录', icon: 'Iphone', adminOnly: true }
      },
      {
        path: 'pc-login-logs',
        name: 'PcLoginLogs',
        component: () => import('@/views/admin/PcLoginLogs.vue'),
        meta: { title: 'PC登录日志', icon: 'Tickets', adminOnly: true }
      },
      {
        path: 'password-audit',
        name: 'PasswordAuditLogs',
        component: () => import('@/views/admin/PasswordAuditLogs.vue'),
        meta: { title: '密码变更日志', icon: 'Lock', adminOnly: true }
      },
      {
        path: 'zjc-worker',
        name: 'ZjcWorker',
        component: () => import('@/views/admin/ZjcWorker.vue'),
        meta: { title: '整形子进程', icon: 'SetUp', adminOnly: true }
      },
      {
        path: 'security',
        name: 'Security',
        component: () => import('@/views/admin/Security.vue'),
        meta: { title: '安全防护', icon: 'Lock', adminOnly: true }
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/Profile.vue'),
        meta: { title: '个人信息', hidden: true }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 路由守卫
router.beforeEach((to, from, next) => {
  const userStore = useUserStore()
  
  if (to.meta.requiresAuth !== false && !userStore.isLoggedIn) {
    next('/login')
    return
  }
  
  if (to.path === '/login' && userStore.isLoggedIn) {
    next('/dashboard')
    return
  }
  
  // 检查管理员权限
  if (to.meta.adminOnly && userStore.userType !== 'ADMIN') {
    next('/dashboard')
    return
  }
  
  next()
})

export default router
