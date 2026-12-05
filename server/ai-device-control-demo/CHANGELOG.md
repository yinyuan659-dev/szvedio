# 更新日志

## 2026-04-02 — 子进程带宽爆发控制模块

### 🆕 后端新增

#### 实体 & 数据层
- **`entity/BurstSchedule.java`** — 爆发定时任务 JPA 实体，自动建表 `burst_schedule`
  - 字段：任务名称、目标类型(single/all)、目标设备、起止小时、触发次数、爆发秒数、启用状态
- **`repository/BurstScheduleRepository.java`** — 定时任务数据访问，支持按当前小时查询活跃任务

#### 服务层
- **`service/BurstService.java`** — 爆发控制核心服务
  - Redis 管理子进程心跳状态（`subprocess:status:{pcDeviceId}`）
  - 单点爆发：STOMP 推送到 `/topic/pc/{pcDeviceId}/burst`
  - 广播爆发：STOMP 推送到 `/topic/burst/all`
  - 爆发结果存储与更新
  - 定时调度执行逻辑（基于 Redis 计数器按时段均匀触发）

#### 控制器
- **`controller/BurstAdminController.java`** — 管理后台 REST 接口
  - `GET /api/admin/burst/devices` — 子进程设备列表（含在线状态、最近爆发速率）
  - `POST /api/admin/burst/send` — 单设备爆发指令
  - `POST /api/admin/burst/broadcast` — 全设备广播爆发
  - `GET /api/admin/burst/schedules` — 定时任务列表
  - `POST /api/admin/burst/schedules` — 新增定时任务
  - `PUT /api/admin/burst/schedules/{id}` — 修改定时任务
  - `DELETE /api/admin/burst/schedules/{id}` — 删除定时任务

#### WebSocket
- **`ws/SubprocessWsController.java`** — 子进程 STOMP 消息处理
  - `/app/subprocess/status` — 子进程心跳状态上报
  - `/app/subprocess/burst-result` — 爆发结果上报

#### 定时任务
- **`scheduler/BurstSchedulerTask.java`** — 每分钟检查并触发定时爆发任务

### ✏️ 后端修改

- **`dto/LoginRequest.java`** — 新增 `clientType` 字段，前端登录时传 `"main"` / `"subprocess"` 区分身份
- **`controller/AuthController.java`** — `login/control` 登录时写入 Redis `pc:online:{pcDeviceId}` = clientType（不再写 "1"）
- **`ws/AuthHandshakeInterceptor.java`** — 握手时提取 `pcDeviceId` + `clientType`，**连接成功时写入 Redis** `pc:online` 在线标记
- **`ws/WebSocketDisconnectListener.java`** — **主进程和子进程断线都清除** `pc:online:{pcDeviceId}`，子进程同时清除 `subprocess:status`
- **`service/BurstService.java`** — 在线判断改为读 `pc:online:{pcDeviceId}` 的值（`"main"` / `"subprocess"`）；心跳上报同步刷新 `pc:online`
- **`controller/BurstAdminController.java`** — 返回格式增加 `mainOnlineCount`、`subOnlineCount`、`offlineCount` 统计；设备列表接口支持服务端分页（`page`、`size`、`status`、`keyword`），返回 `filteredTotal`
- **`service/BurstService.java`** — 查询设备列表时同步返回用户 `remark`（备注）字段

### 🆕 前端新增（admin-panel）

- **`src/api/burst.js`** — 爆发控制 API 封装
- **`src/views/admin/BurstControl.vue`** — 设备列表 & 即时爆发控制页面
- **`src/views/admin/BurstSchedules.vue`** — 定时爆发任务管理页面

### ✏️ 前端修改（admin-panel）

- **`src/router/index.js`** — 新增 `BurstControl`、`BurstSchedules` 路由
- **`src/layouts/MainLayout.vue`** — 侧边栏新增「爆发指令控制」「爆发定时任务」菜单项
- **`src/views/admin/BurstControl.vue`** — 移除自动刷新定时器（改为手动刷新）；分页改为服务端分页；表格新增「备注」列