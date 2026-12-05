<template>
  <el-container class="main-layout">
    <!-- 侧边栏 -->
    <el-aside :width="isCollapse ? '64px' : '220px'" class="sidebar">
      <div class="logo">
        <el-icon size="24"><Setting /></el-icon>
        <span v-show="!isCollapse">管理后台</span>
      </div>
      
      <el-menu
        :default-active="route.path"
        :collapse="isCollapse"
        :router="true"
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#409eff"
      >
        <template v-for="item in menuItems" :key="item.path || item.id">
          <!-- 二级菜单 -->
          <el-sub-menu 
            v-if="item.children && (!item.adminOnly || userStore.isAdmin)"
            :index="item.id"
          >
            <template #title>
              <el-icon><component :is="item.icon" /></el-icon>
              <span>{{ item.title }}</span>
            </template>
            <el-menu-item
              v-for="child in item.children"
              :key="child.path"
              :index="child.path"
            >
              <el-icon><component :is="child.icon" /></el-icon>
              <template #title>{{ child.title }}</template>
            </el-menu-item>
          </el-sub-menu>
          <!-- 一级菜单 -->
          <el-menu-item 
            v-else-if="!item.children && !item.hidden && (!item.adminOnly || userStore.isAdmin)"
            :index="item.path"
          >
            <el-icon><component :is="item.icon" /></el-icon>
            <template #title>{{ item.title }}</template>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>

    <el-container>
      <!-- 顶部栏 -->
      <el-header class="header">
        <div class="header-left">
          <el-icon 
            class="collapse-btn" 
            @click="isCollapse = !isCollapse"
          >
            <Fold v-if="!isCollapse" />
            <Expand v-else />
          </el-icon>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item :to="{ path: '/' }">首页</el-breadcrumb-item>
            <el-breadcrumb-item v-if="route.meta.title">
              {{ route.meta.title }}
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        
        <div class="header-right">
          <span class="user-type">
            {{ userStore.isAdmin ? '管理员' : '客户' }}
          </span>
          <el-dropdown @command="handleCommand">
            <span class="user-info">
              <el-avatar :size="32" icon="User" />
              <span class="username">{{ userStore.userInfo.nickname || userStore.userInfo.username }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">个人信息</el-dropdown-item>
                <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 主内容区 -->
      <el-main class="main-content">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { ElMessageBox } from 'element-plus'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const isCollapse = ref(false)

// 菜单项
const menuItems = computed(() => [
  { path: '/dashboard', title: '仪表盘', icon: 'Odometer' },
  { path: '/agents', title: '客户管理', icon: 'User', adminOnly: true },
  { path: '/agent-operations', title: '操作运营', icon: 'DataAnalysis', adminOnly: true },
  { path: '/members', title: '会员管理', icon: 'Avatar', adminOnly: true },
  { path: '/users', title: '用户管理', icon: 'UserFilled', adminOnly: true },
  { path: '/stream-ip', title: 'SRS节点管理', icon: 'Connection', adminOnly: true },
  { path: '/messages', title: '留言管理', icon: 'ChatLineRound', adminOnly: true },
  { path: '/codes', title: '激活码管理', icon: 'Key' },
  { path: '/pc-codes', title: 'PC端激活码', icon: 'Monitor', adminOnly: true },
  { path: '/transfer-codes', title: '移机码管理', icon: 'Ticket', adminOnly: true },
  { path: '/transfer', title: '移机操作', icon: 'Sort', adminOnly: true },
  {
    id: 'speed-test',
    title: '网速测试',
    icon: 'Lightning',
    adminOnly: true,
    children: [
      { path: '/burst-control', title: '网速测试', icon: 'Lightning' },
      { path: '/burst-schedules', title: '定时测试', icon: 'Timer' }
    ]
  },
  {
    id: 'inactive',
    title: '未激活清理',
    icon: 'Delete',
    adminOnly: true,
    children: [
      { path: '/inactive-android', title: 'Android未激活', icon: 'Cellphone' },
      { path: '/inactive-ios', title: 'iOS未激活', icon: 'Iphone' }
    ]
  },
  { path: '/process-names', title: '进程名称管理', icon: 'Cpu', adminOnly: true },
  { path: '/operation-logs', title: '操作日志', icon: 'Notebook' },
  { path: '/security', title: '安全防护', icon: 'Lock', adminOnly: true },
  { path: '/system-config', title: '系统配置', icon: 'Setting', adminOnly: true },
  { path: '/pc-settings', title: 'PC设置', icon: 'Monitor', adminOnly: true },
  { path: '/trial-config', title: '试用配置', icon: 'Clock', adminOnly: true },
  // §62：邀请活动/广告管理/整形子进程/App配置 收进同一个子菜单（路由不变，直链仍可达）
  {
    id: 'app-ops',
    title: '运营配置',
    icon: 'Present',
    adminOnly: true,
    children: [
      { path: '/referral', title: '邀请活动', icon: 'Present' },
      { path: '/login-ad', title: '广告管理', icon: 'Promotion' },
      { path: '/zjc-worker', title: '整形子进程', icon: 'SetUp' },
      { path: '/app-config', title: 'App配置', icon: 'Iphone' }
    ]
  },
  // §137 SRT直推（Android → MediaMTX → PC 直拉）单独一个菜单：节点 / 流量 / 参数
  {
    id: 'srt-mgmt',
    title: 'SRT管理',
    icon: 'VideoCamera',
    adminOnly: true,
    children: [
      { path: '/srt-accounts', title: 'SRT账户', icon: 'User' },
      { path: '/srt-nodes', title: '节点管理', icon: 'Connection' },
      { path: '/srt-traffic', title: '流量统计', icon: 'DataLine' },
      { path: '/srt-direct', title: '参数设置', icon: 'Setting' },
      { path: '/srt-points', title: '流量/SRT全码', icon: 'Coin' },
      { path: '/srt-logs', title: 'SRT日志', icon: 'Document' }
    ]
  },
  { path: '/p2p-logs', title: 'P2P日志', icon: 'Document', adminOnly: true },
  { path: '/log-files', title: '日志文件', icon: 'FolderOpened', adminOnly: true },
  { path: '/net-diag', title: '网络诊断报告', icon: 'Connection', adminOnly: true },
  { path: '/otg-settings', title: 'OTG设置', icon: 'Cpu', adminOnly: true },
  { path: '/otg-logs', title: 'OTG日志', icon: 'VideoCamera', adminOnly: true },
  { path: '/login-record-logs', title: 'Android登录记录', icon: 'Iphone', adminOnly: true },
  { path: '/pc-login-logs', title: 'PC登录日志', icon: 'Tickets', adminOnly: true },
  { path: '/password-audit', title: '密码变更日志', icon: 'Lock', adminOnly: true }
])

const handleCommand = (command) => {
  if (command === 'logout') {
    ElMessageBox.confirm('确定要退出登录吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    }).then(() => {
      userStore.logout()
      router.push('/login')
    })
  } else if (command === 'profile') {
    router.push('/profile')
  }
}
</script>

<style lang="scss" scoped>
.main-layout {
  height: 100vh;
}

.sidebar {
  background: #304156;
  transition: width 0.3s;
  overflow-x: hidden;
  overflow-y: auto;
  
  .logo {
    height: 60px;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 10px;
    color: #fff;
    font-size: 18px;
    font-weight: bold;
    border-bottom: 1px solid #3d4a5c;
  }
  
  .el-menu {
    border-right: none;
  }
}

.header {
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.1);
  
  .header-left {
    display: flex;
    align-items: center;
    gap: 15px;
    
    .collapse-btn {
      font-size: 20px;
      cursor: pointer;
      color: #606266;
      
      &:hover {
        color: #409eff;
      }
    }
  }
  
  .header-right {
    display: flex;
    align-items: center;
    gap: 20px;
    
    .user-type {
      padding: 4px 12px;
      background: #ecf5ff;
      color: #409eff;
      border-radius: 4px;
      font-size: 12px;
    }
    
    .user-info {
      display: flex;
      align-items: center;
      gap: 8px;
      cursor: pointer;
      
      .username {
        color: #606266;
      }
    }
  }
}

.main-content {
  background: #f5f7fa;
  padding: 20px;
}

// 过渡动画
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.2s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>

