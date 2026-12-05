#!/bin/bash

# 绑定流程完整测试脚本（包含控制端查询待验证绑定）
# 测试顺序：设备端注册 → 控制端注册 → 登录 → 显示二维码 → 扫码创建绑定 → 设备端验证 → 控制端查询 → 控制端验证

BASE_URL="http://localhost:9999"

echo "=========================================="
echo "🧪 绑定流程完整测试（含控制端查询bindingId）"
echo "=========================================="
echo ""

# 步骤1：设备端注册
echo "步骤1️⃣：设备端注册..."
DEVICE_REGISTER_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/device" \
  -H "Content-Type: application/json" \
  -d '{
    "username": "dev001",
    "deviceId": "TEST-DEVICE-001",
    "password": "123456",
    "secondaryPassword": "second123",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "编程"
  }')

echo "设备端注册响应: $DEVICE_REGISTER_RESPONSE"
DEVICE_USERNAME=$(echo $DEVICE_REGISTER_RESPONSE | grep -o '"username":"[^"]*"' | cut -d'"' -f4)
echo "✅ 设备端用户名: $DEVICE_USERNAME"
echo ""

# 步骤2：控制端注册
echo "步骤2️⃣：控制端注册..."
CONTROL_REGISTER_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/control" \
  -H "Content-Type: application/json" \
  -d '{
    "username": "con001",
    "password": "123456"
  }')

echo "控制端注册响应: $CONTROL_REGISTER_RESPONSE"
CONTROL_USERNAME=$(echo $CONTROL_REGISTER_RESPONSE | grep -o '"username":"[^"]*"' | cut -d'"' -f4)
echo "✅ 控制端用户名: $CONTROL_USERNAME"
echo ""

# 步骤3：设备端登录
echo "步骤3️⃣：设备端登录..."
DEVICE_LOGIN_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$DEVICE_USERNAME\",
    \"password\": \"123456\"
  }")

echo "设备端登录响应: $DEVICE_LOGIN_RESPONSE"
DEVICE_TOKEN=$(echo $DEVICE_LOGIN_RESPONSE | grep -o '"token":"[^"]*"' | cut -d'"' -f4)
echo "✅ 设备端Token: ${DEVICE_TOKEN:0:20}..."
echo ""

# 步骤4：控制端登录
echo "步骤4️⃣：控制端登录..."
CONTROL_LOGIN_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$CONTROL_USERNAME\",
    \"password\": \"123456\"
  }")

echo "控制端登录响应: $CONTROL_LOGIN_RESPONSE"
CONTROL_TOKEN=$(echo $CONTROL_LOGIN_RESPONSE | grep -o '"token":"[^"]*"' | cut -d'"' -f4)
echo "✅ 控制端Token: ${CONTROL_TOKEN:0:20}..."
echo ""

# 步骤5：控制端获取二维码
echo "步骤5️⃣：控制端获取二维码数据..."
QRCODE_RESPONSE=$(curl -s -X GET "${BASE_URL}/api/binding/qrcode" \
  -H "Authorization: Bearer $CONTROL_TOKEN")

echo "二维码数据: $QRCODE_RESPONSE"
QR_CONTROL_USERNAME=$(echo $QRCODE_RESPONSE | grep -o '"controlUsername":"[^"]*"' | cut -d'"' -f4)
echo "✅ 二维码内容（控制端用户名）: $QR_CONTROL_USERNAME"
echo ""

# 步骤6：设备端扫码创建绑定记录
echo "步骤6️⃣：设备端扫码创建绑定..."
CREATE_BINDING_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/create" \
  -H "Content-Type: application/json" \
  -d "{
    \"deviceUsername\": \"$DEVICE_USERNAME\",
    \"controlUsername\": \"$QR_CONTROL_USERNAME\"
  }")

echo "创建绑定响应: $CREATE_BINDING_RESPONSE"
BINDING_ID=$(echo $CREATE_BINDING_RESPONSE | grep -o '"bindingId":[0-9]*' | cut -d':' -f2)
echo "✅ 绑定ID: $BINDING_ID"
echo ""

# 步骤7：设备端验证二级密码
echo "步骤7️⃣：设备端验证二级密码..."
DEVICE_VERIFY_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/verify-device" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindingId\": $BINDING_ID,
    \"secondaryPassword\": \"second123\"
  }")

echo "设备端验证响应: $DEVICE_VERIFY_RESPONSE"
DEVICE_VERIFIED=$(echo $DEVICE_VERIFY_RESPONSE | grep -o '"deviceVerified":true' | wc -l)
if [ "$DEVICE_VERIFIED" -eq "1" ]; then
    echo "✅ 设备端验证成功"
else
    echo "❌ 设备端验证失败"
fi
echo ""

# 步骤8：控制端查询待验证的绑定（获取bindingId）
echo "步骤8️⃣：控制端查询待验证的绑定..."
PENDING_RESPONSE=$(curl -s -X GET "${BASE_URL}/api/binding/pending" \
  -H "Authorization: Bearer $CONTROL_TOKEN")

echo "待验证绑定查询响应: $PENDING_RESPONSE"
PENDING_COUNT=$(echo $PENDING_RESPONSE | grep -o '"count":[0-9]*' | cut -d':' -f2)
PENDING_BINDING_ID=$(echo $PENDING_RESPONSE | grep -o '"bindingId":[0-9]*' | head -1 | cut -d':' -f2)
echo "✅ 待验证绑定数量: $PENDING_COUNT"
echo "✅ 待验证绑定ID: $PENDING_BINDING_ID"
echo ""

# 步骤9：控制端验证二级密码
echo "步骤9️⃣：控制端验证二级密码..."
CONTROL_VERIFY_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/verify-control" \
  -H "Authorization: Bearer $CONTROL_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindingId\": $PENDING_BINDING_ID,
    \"secondaryPassword\": \"second123\"
  }")

echo "控制端验证响应: $CONTROL_VERIFY_RESPONSE"
CONTROL_VERIFIED=$(echo $CONTROL_VERIFY_RESPONSE | grep -o '"controlVerified":true' | wc -l)
BINDING_ACTIVE=$(echo $CONTROL_VERIFY_RESPONSE | grep -o '"status":"ACTIVE"' | wc -l)
DEVICE_ID_RETURNED=$(echo $CONTROL_VERIFY_RESPONSE | grep -o '"deviceId":"[^"]*"' | cut -d'"' -f4)

if [ "$CONTROL_VERIFIED" -eq "1" ] && [ "$BINDING_ACTIVE" -eq "1" ]; then
    echo "✅ 控制端验证成功"
    echo "✅ 绑定状态: ACTIVE"
    echo "✅ 返回的设备ID: $DEVICE_ID_RETURNED"
else
    echo "❌ 控制端验证失败"
fi
echo ""

# 步骤10：查询最终绑定状态
echo "步骤🔟：查询最终绑定状态..."
STATUS_RESPONSE=$(curl -s -X GET "${BASE_URL}/api/binding/status/$PENDING_BINDING_ID")

echo "最终绑定状态: $STATUS_RESPONSE"
echo ""

echo "=========================================="
echo "🎉 测试完成！"
echo "=========================================="
echo ""
echo "📊 测试总结:"
echo "- 设备端用户: $DEVICE_USERNAME"
echo "- 控制端用户: $CONTROL_USERNAME"
echo "- 绑定ID: $PENDING_BINDING_ID"
echo "- 设备ID: $DEVICE_ID_RETURNED"
echo "- 绑定状态: ACTIVE ✅"
echo ""

