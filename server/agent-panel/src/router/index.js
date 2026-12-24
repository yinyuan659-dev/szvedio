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
        meta: { title: '我的配额', icon: 'Odometer' }
      },
      {
        path: 'generate',
        name: 'Generate',
        component: () => import('@/views/Generate.vue'),
        // §58 子代理隐藏（生成激活码入口在「我的激活码」里，一并收掉）
        meta: { title: '生成激活码', icon: 'Plus', hidden: true, hideForSubAgent: true }
      },
      {
        path: 'codes',
        name: 'Codes',
        component: () => import('@/views/Codes.vue'),
        // §58 子代理隐藏「我的激活码」（菜单 + 路由拦截；会员开通走会员管理的后台激活）
        meta: { title: '我的激活码', icon: 'Key', hideForSubAgent: true }
      },
      {
        path: 'pc-codes',
        name: 'PcCodes',
        component: () => import('@/views/PcCodes.vue'),
        meta: { title: 'PC端激活码', icon: 'Monitor' }
      },
      {
        path: 'transfer-codes',
        name: 'TransferCodes',
        component: () => import('@/views/TransferCodes.vue'),
        meta: { title: '我的移机码', icon: 'Switch', hidden: true, requiresTransferPermission: true }
      },
      {
        path: 'transfer',
        name: 'Transfer',
        component: () => import('@/views/Transfer.vue'),
        // §56.10 移机权限：总后台按代理开关，关闭则菜单隐藏 + 路由拦截
        meta: { title: '执行移机', icon: 'Sort', requiresTransferPermission: true }
      },
      {
        path: 'members',
        name: 'Members',
        component: () => import('@/views/Members.vue'),
        // §56.29 会员管理权限：总后台按代理开关，关闭则菜单隐藏 + 路由拦截
        meta: { title: '会员管理', icon: 'User', requiresMembersPermission: true }
      },
      {
        path: 'agent-manage',
        name: 'AgentManage',
        component: () => import('@/views/AgentManage.vue'),
        meta: { title: '代理管理', icon: 'UserFilled', requiresManagePermission: true }
      },
      {
        path: 'sub-accounts',
        name: 'SubAccounts',
        component: () => import('@/views/SubAccounts.vue'),
        // 默认开启，总后台「客户管理→权限→子帐户管理」可按代理关掉
        meta: { title: '子帐户', icon: 'Avatar', perm: ['canManageSubAccounts'] }
      },
      {
        // 流量 / SRT全码：给名下会员充值流量、开 SRT全码、我的流水（受会员管理权限控制）
        path: 'srt-points',
        name: 'SrtPoints',
        component: () => import('@/views/SrtPoints.vue'),
        meta: { title: '流量/SRT全码', icon: 'Coin', requiresMembersPermission: true }
      },
      {
        path: 'logs',
        name: 'Logs',
        component: () => import('@/views/Logs.vue'),
        meta: { title: '激活记录', icon: 'List', hidden: true }
      },
      {
        path: 'operation-logs',
        name: 'OperationLogs',
        component: () => import('@/views/OperationLogs.vue'),
        // §56.29 操作日志权限：总后台按代理开关，关闭则菜单隐藏 + 路由拦截
        meta: { title: '操作日志', icon: 'Notebook', requiresLogsPermission: true }
      },
      // 总后台功能下放：meta.perm = 任一权限有即可见（总后台「客户管理→权限」开通）；meta.group = 侧边栏分组
      {
        path: 'user-nodes',
        name: 'UserNodes',
        component: () => import('@/views/UserNodes.vue'),
        // 菜单名带上「设备重置」：原来只叫「用户节点」，代理找不到重置设备覆盖的入口
        meta: { title: '用户节点/设备重置', icon: 'Position', perm: ['permResetOverride', 'permStreamNode'] }
      },
      {
        path: 'messages',
        name: 'Messages',
        component: () => import('@/views/admin/Messages.vue'),
        meta: { title: '留言管理', icon: 'ChatLineRound', perm: ['permMessages'] }
      },
      {
        path: 'stream-ip',
        name: 'StreamIpConfig',
        component: () => import('@/views/admin/StreamIpConfig.vue'),
        meta: { title: 'SRS节点管理', icon: 'Connection', perm: ['permSrsNodes'] }
      },
      {
        path: 'referral',
        name: 'Referral',
        component: () => import('@/views/admin/Referral.vue'),
        meta: { title: '邀请活动', icon: 'Present', perm: ['permAppOps'], group: 'app-ops' }
      },
      {
        path: 'login-ad',
        name: 'LoginAd',
        component: () => import('@/views/admin/LoginAd.vue'),
        meta: { title: '广告管理', icon: 'Promotion', perm: ['permAppOps'], group: 'app-ops' }
      },
      {
        path: 'zjc-worker',
        name: 'ZjcWorker',
        component: () => import('@/views/admin/ZjcWorker.vue'),
        meta: { title: '整形子进程', icon: 'SetUp', perm: ['permAppOps'], group: 'app-ops' }
      },
      {
        path: 'app-config',
        name: 'AppConfig',
        component: () => import('@/views/admin/AppConfig.vue'),
        meta: { title: 'App配置', icon: 'Iphone', perm: ['permAppOps'], group: 'app-ops' }
      },
      {
        path: 'login-publish-mode',
        name: 'LoginPublishMode',
        component: () => import('@/views/LoginPublishMode.vue'),
        meta: { title: '登录推流方式', icon: 'VideoPlay', perm: ['permLoginMode'], group: 'app-ops' }
      },
      {
        path: 'srt-nodes',
        name: 'SrtNodes',
        component: () => import('@/views/admin/SrtNodes.vue'),
        meta: { title: '节点管理', icon: 'Connection', perm: ['permSrtNodes'], group: 'srt' }
      },
      {
        path: 'srt-direct',
        name: 'SrtDirect',
        component: () => import('@/views/admin/SrtDirect.vue'),
        meta: { title: '参数设置', icon: 'Setting', perm: ['permSrtParams'], group: 'srt' }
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
  
  // 需要管理代理权限的页面
  if (to.meta.requiresManagePermission && !userStore.canManageAgents) {
    next('/dashboard')
    return
  }

  // §58 子代理隐藏的页面（我的激活码/生成激活码）。§94：与代理管理权限解绑，恒拦截
  if (to.meta.hideForSubAgent) {
    next('/dashboard')
    return
  }

  // §56.10 需要移机权限的页面（总后台可按代理关闭）
  if (to.meta.requiresTransferPermission && !userStore.canTransfer) {
    next('/dashboard')
    return
  }

  // §56.29 需要会员管理 / 操作日志权限的页面（总后台可按代理关闭）
  if (to.meta.requiresMembersPermission && !userStore.canManageMembers) {
    next('/dashboard')
    return
  }
  if (to.meta.requiresLogsPermission && !userStore.canViewOperationLogs) {
    next('/dashboard')
    return
  }
  if (to.meta.perm && !to.meta.perm.some(k => userStore.hasPerm(k))) {
    next('/dashboard')
    return
  }
  
  next()
})

export default router
