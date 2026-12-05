# AI Device Control Demo (Spring Boot)

> 统一规范：Envelope 信封、命令/事件路由、DTO 校验、REST + STOMP 双通道。

## 🎉 新功能更新（2024-11-25）

### ✨ 注册和绑定功能重构
- ✅ **设备端和控制端分离注册**：不再一键生成双账号
- ✅ **用户名手动输入**：用户自己输入6位用户名（字母或数字），系统验证唯一性
- ✅ **设备ID自动获取**：iOS自动获取IDFV，用户无感知，每个设备只能注册一次
- ✅ **二级密码保护**：设备端增加二级密码，用于绑定验证
- ✅ **密保问题找回**：支持通过3个密保问题找回二级密码
- ✅ **双向验证绑定**：扫码即创建绑定记录，双方各自验证二级密码，自动检测完成
- ✅ **无需轮询**：任意一方验证后自动检查是否双方都完成，立即生效
- ✅ **多控制端绑定**：一个设备端最多绑定N个控制端（默认5个，可配置）
- ✅ **系统配置管理**：动态配置绑定数量和密保问题

详细说明请查看：
- 📖 [**注册接口文档**](REGISTRATION_API.md) ⭐⭐⭐ **API参考手册**
- 📖 [**绑定流程最终版**](BINDING_FLOW_FINAL.md) ⭐⭐⭐ **最新，无轮询**
- 📖 [**最终注册流程说明**](FINAL_UPDATE_SUMMARY.md) ⭐⭐⭐ **必读**
- 📖 [API绑定功能文档](API_BINDING_GUIDE.md)
- 📖 [用户名注册方式说明](USERNAME_UPDATE.md)
- 📖 [设备ID自动获取指南](DEVICE_ID_GUIDE.md)
- 📖 [改造总结文档](REFACTORING_SUMMARY.md)

## 快速启动
```bash
mvn -v   # 需要 Maven 3.9+ / JDK 17+
mvn spring-boot:run
# 打开 http://localhost:9999/ 连接并订阅 demo
```

## 约定规范
- **WS 端点**：`/ws`（SockJS/原生均可）
- **应用前缀**：`/app`，**Topic**：`/topic`，**User**：`/user`
- **命令下发**：`/topic/device/{deviceId}/cmd`
- **设备上报**：设备发送到 `/app/device/{deviceId}/events`，后端转发到 `/topic/device/{deviceId}/events`
- **Envelope**：
```json
{
  "id":"uuid","deviceId":"ios-123","type":"PHOTO_APPLY",
  "payload":{"config":{...}},"ts":1724200000000
}
```
- **DTO 校验**：JSR-380 注解（范围/枚举）
- **REST**：
  - `POST /api/photo/apply?deviceId=` 下发拍照参数
  - `GET  /api/photo/current?deviceId=` 请求设备回传当前参数
  - `POST /api/stream/apply?deviceId=` 下发推流参数
  - `POST /api/stream/toggle?deviceId=&on=true|false` 推流开关
  - `POST /api/logs/upload?deviceId=` 上报日志并广播
  - `POST /api/ai/recognize?deviceId=` 上传图片（本 demo 直接回显，替换为真实 AI 调用即可）

## 新增 API 端点

### 注册相关
- `POST /api/auth/register/device` - 设备端注册（需要二级密码和密保）
  - ⚠️ **重要**：
    - `username`：用户手动输入6位用户名（字母或数字），必须唯一
    - `deviceId`：iOS自动获取（IDFV），必填，每个设备只能注册一次
  - 详见：[用户名注册方式说明](USERNAME_UPDATE.md) 和 [设备ID自动获取指南](DEVICE_ID_GUIDE.md)
- `POST /api/auth/register/control` - 控制端注册
  - ⚠️ **重要**：`username`由用户手动输入6位（字母或数字），必须唯一
- `POST /api/auth/reset-secondary-password` - 重置二级密码

### 绑定管理（双向验证，无轮询）
- `GET /api/binding/qrcode` - 获取控制端用户名（生成二维码）⭐ 控制端
- `POST /api/binding/create` - 创建绑定记录 ⭐ 设备端扫码后调用
- `POST /api/binding/verify-device` - 设备端验证二级密码 ⭐ 设备端
- `POST /api/binding/verify-control` - 控制端验证二级密码 ⭐ 控制端
- `GET /api/binding/status/{id}` - 查询绑定状态 ⭐ 任意端
- `GET /api/binding/list` - 获取绑定列表
- `DELETE /api/binding/unbind/{id}` - 解绑

### 系统配置
- `GET /api/config/security-questions` - 获取默认密保问题
- `GET /api/config/max-bind-count` - 获取最大绑定数量
- `PUT /api/config/{key}` - 更新配置

## 对接提示
- 设备需订阅 `cmd` 并在收到 Envelope 后应用设置，然后回 `ACK/SETTINGS_CURRENT/LOG/AI_RESULT` 到 `/app/device/{id}/events`。
- **新增**：设备端和控制端需要分别注册，通过扫码方式绑定。绑定时需要输入设备端的二级密码。
- 生产环境：加 JWT/HMAC 鉴权、令牌桶限流、幂等去重（基于 Envelope.id）、Prometheus 指标与审计日志。

## 扩展
- 接入 Python FastAPI/自研 Java DJL 模型时，只需在 `AiController` 内替换调用逻辑，并保持广播通路不变。
- 绑定码过期机制、推送通知、绑定审批等功能可根据需求进一步扩展。
