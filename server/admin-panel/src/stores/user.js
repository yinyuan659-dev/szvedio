import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useUserStore = defineStore('user', () => {
  // 状态
  const token = ref(localStorage.getItem('token') || '')
  const userInfo = ref(JSON.parse(localStorage.getItem('userInfo') || '{}'))
  const userType = ref(localStorage.getItem('userType') || '')  // ADMIN 或 AGENT
  
  // 计算属性
  const isLoggedIn = computed(() => !!token.value)
  const isAdmin = computed(() => userType.value === 'ADMIN')
  const isAgent = computed(() => userType.value === 'AGENT')
  
  // 方法
  function setLogin(data, type) {
    token.value = data.token
    userInfo.value = data
    userType.value = type
    
    localStorage.setItem('token', data.token)
    localStorage.setItem('userInfo', JSON.stringify(data))
    localStorage.setItem('userType', type)
  }
  
  function logout() {
    token.value = ''
    userInfo.value = {}
    userType.value = ''
    
    localStorage.removeItem('token')
    localStorage.removeItem('userInfo')
    localStorage.removeItem('userType')
  }
  
  function updateUserInfo(data) {
    userInfo.value = { ...userInfo.value, ...data }
    localStorage.setItem('userInfo', JSON.stringify(userInfo.value))
  }
  
  return {
    token,
    userInfo,
    userType,
    isLoggedIn,
    isAdmin,
    isAgent,
    setLogin,
    logout,
    updateUserInfo
  }
})

