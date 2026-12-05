import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src')
    }
  },
  server: {
    port: 3001,  // 代理后台用3001端口
    proxy: {
      '/api': {
        target: 'http://api.147258yql.cn/',
        changeOrigin: true
      }
    }
  }
})

