#!/bin/bash

# AI Device Control - 绑定流程最终版测试（无轮询）
# 使用方法: bash test_binding_final.sh

BASE_URL="http://localhost:9999"

echo "======================================================="
echo "  AI Device Control - 绑定流程最终版测试（无轮询）"
echo "======================================================="
echo ""

GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m'

# 1. 设备端注册
echo -e "${BLUE}[步骤1] 设备端注册${NC}"
DEVICE_USERNAME="dv$(printf "%03d" $((RANDOM % 1000)))"
DEVICE_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/device" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${DEVICE_USERNAME}\",
    \"deviceId\": \"test-final-device-001\",
    \"password\": \"pass123\",
    \"secondaryPassword\": \"second456\",
    \"securityQuestion1\": \"您的出生年月日是？\",
    \"securityAnswer1\": \"19900101\",
    \"securityQuestion2\": \"您的老家是哪里？\",
    \"securityAnswer2\": \"北京\",
    \"securityQuestion3\": \"您最喜欢干的事是？\",
    \"securityAnswer3\": \"旅游\"
  }")
echo "$DEVICE_RESPONSE" | jq .
DEVICE_USERNAME=$(echo "$DEVICE_RESPONSE" | jq -r '.username')
echo -e "${GREEN}✓ 设备端用户名: $DEVICE_USERNAME${NC}"
echo ""

# 2. 控制端注册
echo -e "${BLUE}[步骤2] 控制端注册${NC}"
CONTROL_USERNAME="ct$(printf "%03d" $((RANDOM % 1000)))"
CONTROL_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/control" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${CONTROL_USERNAME}\",
    \"password\": \"pass123\"
  }")
echo "$CONTROL_RESPONSE" | jq .
CONTROL_USERNAME=$(echo "$CONTROL_RESPONSE" | jq -r '.username')
echo -e "${GREEN}✓ 控制端用户名: $CONTROL_USERNAME${NC}"
echo ""

# 3. 设备端登录
echo -e "${BLUE}[步骤3] 设备端登录${NC}"
DEVICE_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{\"username\": \"$DEVICE_USERNAME\",\"password\": \"pass123\"}")
DEVICE_TOKEN=$(echo "$DEVICE_LOGIN" | jq -r '.token')
echo -e "${GREEN}✓ 设备端Token获取成功${NC}"
echo ""

# 4. 控制端登录
echo -e "${BLUE}[步骤4] 控制端登录${NC}"
CONTROL_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{\"username\": \"$CONTROL_USERNAME\",\"password\": \"pass123\"}")
CONTROL_TOKEN=$(echo "$CONTROL_LOGIN" | jq -r '.token')
echo -e "${GREEN}✓ 控制端Token获取成功${NC}"
echo ""

# 5. 控制端获取二维码数据
echo -e "${BLUE}[步骤5] 控制端获取二维码数据${NC}"
echo "说明：控制端显示二维码（内容为控制端用户名）"
QRCODE=$(curl -s -X GET "${BASE_URL}/api/binding/qrcode" \
  -H "Authorization: Bearer $CONTROL_TOKEN")
echo "$QRCODE" | jq .
QR_USERNAME=$(echo "$QRCODE" | jq -r '.controlUsername')
echo -e "${YELLOW}📱 二维码内容: $QR_USERNAME${NC}"
echo ""

# 6. 设备端扫码，创建绑定记录
echo -e "${BLUE}[步骤6] 设备端扫码，创建绑定记录${NC}"
echo "说明：扫码后立即创建绑定记录，无需验证"
CREATE_BINDING=$(curl -s -X POST "${BASE_URL}/api/binding/create" \
  -H "Content-Type: application/json" \
  -d "{
    \"deviceUsername\": \"$DEVICE_USERNAME\",
    \"controlUsername\": \"$QR_USERNAME\"
  }")
echo "$CREATE_BINDING" | jq .
BINDING_ID=$(echo "$CREATE_BINDING" | jq -r '.bindingId')
echo -e "${YELLOW}📝 绑定记录已创建，ID: $BINDING_ID${NC}"
echo -e "${YELLOW}   状态: PENDING (deviceVerified=false, controlVerified=false)${NC}"
echo ""

# 7. 设备端验证二级密码
echo -e "${BLUE}[步骤7] 设备端输入二级密码验证${NC}"
DEVICE_VERIFY=$(curl -s -X POST "${BASE_URL}/api/binding/verify-device" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindingId\": $BINDING_ID,
    \"secondaryPassword\": \"second456\"
  }")
echo "$DEVICE_VERIFY" | jq .
DEVICE_VERIFIED=$(echo "$DEVICE_VERIFY" | jq -r '.deviceVerified')
CONTROL_VERIFIED=$(echo "$DEVICE_VERIFY" | jq -r '.controlVerified')
STATUS=$(echo "$DEVICE_VERIFY" | jq -r '.status')
echo -e "${YELLOW}   设备端已验证: $DEVICE_VERIFIED${NC}"
echo -e "${YELLOW}   控制端已验证: $CONTROL_VERIFIED${NC}"
echo -e "${YELLOW}   当前状态: $STATUS${NC}"
echo ""

# 8. 查询绑定状态
echo -e "${BLUE}[步骤8] 查询绑定状态${NC}"
echo "说明：任意一方都可以查询当前绑定状态"
BINDING_STATUS=$(curl -s -X GET "${BASE_URL}/api/binding/status/$BINDING_ID")
echo "$BINDING_STATUS" | jq .
echo ""

# 9. 控制端验证二级密码（完成绑定）
echo -e "${BLUE}[步骤9] 控制端输入二级密码验证（完成绑定）${NC}"
echo "说明：控制端输入设备端的二级密码"
CONTROL_VERIFY=$(curl -s -X POST "${BASE_URL}/api/binding/verify-control" \
  -H "Authorization: Bearer $CONTROL_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindingId\": $BINDING_ID,
    \"secondaryPassword\": \"second456\"
  }")
echo "$CONTROL_VERIFY" | jq .
FINAL_STATUS=$(echo "$CONTROL_VERIFY" | jq -r '.status')
MESSAGE=$(echo "$CONTROL_VERIFY" | jq -r '.message')

if [ "$FINAL_STATUS" == "ACTIVE" ]; then
    echo -e "${GREEN}✅ $MESSAGE${NC}"
    echo -e "${GREEN}✅ 双方都已验证，绑定成功！${NC}"
else
    echo -e "${YELLOW}⏳ 状态: $FINAL_STATUS${NC}"
fi
echo ""

# 10. 最终查询绑定状态
echo -e "${BLUE}[步骤10] 最终绑定状态${NC}"
FINAL_BINDING_STATUS=$(curl -s -X GET "${BASE_URL}/api/binding/status/$BINDING_ID")
echo "$FINAL_BINDING_STATUS" | jq .
echo ""

echo -e "${GREEN}=======================================================${NC}"
echo -e "${GREEN}  测试完成！${NC}"
echo -e "${GREEN}=======================================================${NC}"
echo ""
echo "📊 测试总结："
echo "  设备端用户名: $DEVICE_USERNAME"
echo "  控制端用户名: $CONTROL_USERNAME"
echo "  绑定ID: $BINDING_ID"
echo "  最终状态: $FINAL_STATUS"
echo ""
echo "🔄 完整流程："
echo "  1️⃣  控制端显示二维码（用户名）"
echo "  2️⃣  设备端扫码 → 创建绑定记录（PENDING）"
echo "  3️⃣  设备端输入二级密码 → deviceVerified=true"
echo "  4️⃣  控制端输入二级密码 → controlVerified=true"
echo "  5️⃣  自动检测双方都验证 → 绑定成功（ACTIVE）✅"
echo ""
echo "✨ 特点："
echo "  ✅ 无需轮询"
echo "  ✅ 扫码即创建记录"
echo "  ✅ 双方独立验证"
echo "  ✅ 自动检测完成"
echo ""
echo "📖 详细文档：BINDING_FLOW_FINAL.md"
echo ""

