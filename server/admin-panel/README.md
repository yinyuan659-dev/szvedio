# 设备控制管理后台

基于 Vue 3 + Vite + Element Plus 构建的管理后台系统。

## 功能特性

### 总后台（管理员）
- 仪表盘统计
- 代理管理（创建、禁用、分配配额）
- 激活码管理（查看所有激活码）
- 激活记录查看
- 配额变动记录
- 用户管理

### 代理后台
- 查看配额余额
- 生成激活码
- 查看我的激活码
- 激活记录
- 配额变动记录

## 快速开始

### 安装依赖
```bash
cd admin-panel
npm install
```

### 启动开发服务器
```bash
npm run dev
```

访问 http://localhost:3000

### 构建生产版本
```bash
npm run build
```

## 默认账号

### 管理员
- 账号: admin
- 密码: admin123

## 目录结构

```
admin-panel/
├── src/
│   ├── api/           # API 接口
│   ├── layouts/       # 布局组件
│   ├── router/        # 路由配置
│   ├── stores/        # Pinia 状态管理
│   ├── styles/        # 全局样式
│   └── views/         # 页面组件
│       ├── admin/     # 管理员专用页面
│       └── ...        # 通用页面
├── index.html
├── vite.config.js
└── package.json
```

## 技术栈

- Vue 3
- Vite
- Vue Router
- Pinia
- Element Plus
- Axios
- Sass

