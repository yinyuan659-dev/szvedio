<template>
  <el-container class="layout-container">
    <el-aside width="200px" class="aside">
      <div class="logo">
        <h2>客户后台</h2>
      </div>
      <el-menu
        :default-active="$route.path"
        router
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#409EFF"
      >
        <template v-for="item in menuItems" :key="item.key">
          <el-sub-menu v-if="item.children" :index="item.key">
            <template #title>
              <el-icon><component :is="item.icon" /></el-icon>
              <span>{{ item.title }}</span>
            </template>
            <el-menu-item v-for="route in item.children" :key="route.path" :index="'/' + route.path">
              <el-icon><component :is="route.meta?.icon || 'Document'" /></el-icon>
              <span>{{ route.meta?.title || route.name }}</span>
            </el-menu-item>
          </el-sub-menu>
          <el-menu-item v-else :index="'/' + item.route.path">
            <el-icon><component :is="item.route.meta?.icon || 'Document'" /></el-icon>
            <span>{{ item.route.meta?.title || item.route.name }}</span>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>
    
    <el-container>
      <el-header class="header">
        <div class="header-left">
          <span class="welcome">欢迎，{{ userStore.nickname }}</span>
        </div>
        <div class="header-right">
          <el-dropdown @command="handleCommand">
            <span class="el-dropdown-link">
              <el-avatar :size="32" icon="UserFilled" />
              <span class="username">{{ userStore.username }}</span>
              <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人信息</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { getMyInfo } from '@/api/agent'
import { ElMessageBox } from 'element-plus'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

// 过滤出显示在菜单中的路由
const menuRoutes = computed(() => {
  const mainRoute = router.options.routes.find(r => r.path === '/')
  if (!mainRoute || !mainRoute.children) return []
  return mainRoute.children.filter(r => {
    if (r.meta?.hidden) return false
    // 需要管理权限的菜单项，只在有权限时显示
    if (r.meta?.requiresManagePermission && !userStore.canManageAgents) return false
    // §58 子代理隐藏的菜单项（我的激活码）。§94：与代理管理权限解绑，恒隐藏；canManageAgents 只控制代理管理逻辑
    if (r.meta?.hideForSubAgent) return false
    // §56.10 需要移机权限的菜单项（总后台可按代理关闭）
    if (r.meta?.requiresTransferPermission && !userStore.canTransfer) return false
    // §56.29 需要会员管理 / 操作日志权限的菜单项（总后台可按代理关闭）
    if (r.meta?.requiresMembersPermission && !userStore.canManageMembers) return false
    if (r.meta?.requiresLogsPermission && !userStore.canViewOperationLogs) return false
    if (r.meta?.perm && !r.meta.perm.some(k => userStore.hasPerm(k))) return false
    return true
  })
})

const MENU_GROUPS = {
  'app-ops': { title: '运营配置', icon: 'Present' },
  srt: { title: 'SRT管理', icon: 'VideoCamera' }
}

// 有 meta.group 的收进同一个子菜单（放在该组第一项的位置）
const menuItems = computed(() => {
  const items = []
  const groups = {}
  for (const r of menuRoutes.value) {
    const g = r.meta?.group
    if (!g) {
      items.push({ key: r.path, route: r })
      continue
    }
    if (!groups[g]) {
      groups[g] = { key: 'group-' + g, ...MENU_GROUPS[g], children: [] }
      items.push(groups[g])
    }
    groups[g].children.push(r)
  }
  return items
})

onMounted(async () => {
  try {
    userStore.refreshExtraPerms(await getMyInfo())
  } catch (e) {
    // 刷新失败沿用登录时的权限
  }
})

const handleCommand = (command) => {
  if (command === 'logout') {
    ElMessageBox.confirm('确定要退出登录吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    }).then(() => {
      userStore.logout()
      router.push('/login')
    }).catch(() => {})
  } else if (command === 'profile') {
    router.push('/profile')
  }
}
</script>

<style scoped lang="scss">
.layout-container {
  height: 100vh;
}

.aside {
  background-color: #304156;
  
  .logo {
    height: 60px;
    display: flex;
    align-items: center;
    justify-content: center;
    background-color: #263445;
    
    h2 {
      color: #fff;
      margin: 0;
      font-size: 18px;
    }
  }
  
  .el-menu {
    border-right: none;
  }
}

.header {
  background-color: #fff;
  box-shadow: 0 1px 4px rgba(0, 21, 41, 0.08);
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 20px;
  
  .header-left {
    .welcome {
      color: #606266;
    }
  }
  
  .header-right {
    .el-dropdown-link {
      display: flex;
      align-items: center;
      cursor: pointer;
      
      .username {
        margin-left: 8px;
        color: #606266;
      }
    }
  }
}

.main {
  background-color: #f0f2f5;
  overflow-y: auto;
}
</style>

