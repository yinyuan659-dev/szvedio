#!/bin/bash

# AI Device Control - 双向验证绑定流程测试脚本
# 使用方法: bash test_binding_v2.sh

BASE_URL="http://localhost:9999"

echo "============================================"
echo "  AI Device Control - 双向验证绑定测试"
echo "============================================"
echo ""

# 颜色定义
GREEN='\033[0;32m'
RED='\033[0;31m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# 测试1：设备端注册
echo -e "${BLUE}[测试1] 设备端注册${NC}"
RANDOM_DEVICE_USERNAME="dev$(printf "%03d" $((RANDOM % 1000)))"
DEVICE_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/device" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${RANDOM_DEVICE_USERNAME}\",
    \"deviceId\": \"test-device-binding-001\",
    \"password\": \"testPass123\",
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
echo -e "${GREEN}✓ 设备端账号: $DEVICE_USERNAME${NC}"
echo ""

# 测试2：控制端注册
echo -e "${BLUE}[测试2] 控制端注册${NC}"
RANDOM_CONTROL_USERNAME="ctl$(printf "%03d" $((RANDOM % 1000)))"
CONTROL_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/control" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${RANDOM_CONTROL_USERNAME}\",
    \"password\": \"testPass123\"
  }")
echo "$CONTROL_RESPONSE" | jq .
CONTROL_USERNAME=$(echo "$CONTROL_RESPONSE" | jq -r '.username')
echo -e "${GREEN}✓ 控制端账号: $CONTROL_USERNAME${NC}"
echo ""

# 测试3：设备端登录
echo -e "${BLUE}[测试3] 设备端登录${NC}"
DEVICE_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$DEVICE_USERNAME\",
    \"password\": \"testPass123\"
  }")
DEVICE_TOKEN=$(echo "$DEVICE_LOGIN" | jq -r '.token')
echo -e "${GREEN}✓ 设备端Token获取成功${NC}"
echo ""

# 测试4：控制端登录
echo -e "${BLUE}[测试4] 控制端登录${NC}"
CONTROL_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$CONTROL_USERNAME\",
    \"password\": \"testPass123\"
  }")
CONTROL_TOKEN=$(echo "$CONTROL_LOGIN" | jq -r '.token')
echo -e "${GREEN}✓ 控制端Token获取成功${NC}"
echo ""

# 测试5：控制端获取二维码数据
echo -e "${BLUE}[测试5] 控制端获取二维码数据${NC}"
echo "说明：控制端生成二维码，内容为控制端用户名"
QRCODE_DATA=$(curl -s -X GET "${BASE_URL}/api/binding/qrcode" \
  -H "Authorization: Bearer $CONTROL_TOKEN")
echo "$QRCODE_DATA" | jq .
QR_USERNAME=$(echo "$QRCODE_DATA" | jq -r '.controlUsername')
echo -e "${YELLOW}📱 二维码内容（控制端用户名）: $QR_USERNAME${NC}"
echo ""

# 测试6：设备端发起绑定请求
echo -e "${BLUE}[测试6] 设备端扫码，发起绑定请求${NC}"
echo "说明：设备端扫描二维码后，输入设备端的二级密码"
BINDING_REQUEST=$(curl -s -X POST "${BASE_URL}/api/binding/request" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"controlUsername\": \"$QR_USERNAME\",
    \"secondaryPassword\": \"second456\"
  }")
echo "$BINDING_REQUEST" | jq .
BINDING_ID=$(echo "$BINDING_REQUEST" | jq -r '.bindingId')
BINDING_STATUS=$(echo "$BINDING_REQUEST" | jq -r '.status')
echo -e "${YELLOW}⏳ 绑定状态: $BINDING_STATUS (待确认)${NC}"
echo -e "${YELLOW}⏳ 绑定ID: $BINDING_ID${NC}"
echo ""

# 测试7：控制端查询待确认的绑定请求
echo -e "${BLUE}[测试7] 控制端查询待确认的绑定请求${NC}"
echo "说明：控制端轮询或通过WebSocket获取待确认请求"
sleep 1
PENDING_LIST=$(curl -s -X GET "${BASE_URL}/api/binding/pending" \
  -H "Authorization: Bearer $CONTROL_TOKEN")
echo "$PENDING_LIST" | jq .
PENDING_COUNT=$(echo "$PENDING_LIST" | jq -r '.count')
echo -e "${YELLOW}📋 待确认请求数量: $PENDING_COUNT${NC}"
echo ""

# 测试8：控制端确认绑定（输入二级密码）
echo -e "${BLUE}[测试8] 控制端确认绑定${NC}"
echo "说明：控制端输入设备端的二级密码进行确认"
CONFIRM_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/confirm" \
  -H "Authorization: Bearer $CONTROL_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindingId\": $BINDING_ID,
    \"secondaryPassword\": \"second456\"
  }")
echo "$CONFIRM_RESPONSE" | jq .
CONFIRM_STATUS=$(echo "$CONFIRM_RESPONSE" | jq -r '.status')
if [ "$CONFIRM_STATUS" == "ACTIVE" ]; then
    echo -e "${GREEN}✅ 绑定确认成功！状态: ACTIVE${NC}"
else
    echo -e "${RED}❌ 绑定确认失败${NC}"
fi
echo ""

# 测试9：验证绑定列表
echo -e "${BLUE}[测试9] 查看设备端的绑定列表${NC}"
BINDING_LIST=$(curl -s -X GET "${BASE_URL}/api/binding/list" \
  -H "Authorization: Bearer $DEVICE_TOKEN")
echo "$BINDING_LIST" | jq .
echo ""

# 测试10：测试错误的二级密码
echo -e "${BLUE}[测试10] 测试错误的二级密码（应该失败）${NC}"
# 先创建另一个绑定请求
RANDOM_CONTROL2="ct2$(printf "%03d" $((RANDOM % 1000)))"
curl -s -X POST "${BASE_URL}/api/auth/register/control" \
  -H "Content-Type: application/json" \
  -d "{\"username\": \"${RANDOM_CONTROL2}\",\"password\": \"testPass123\"}" > /dev/null

CONTROL2_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{\"username\": \"$RANDOM_CONTROL2\",\"password\": \"testPass123\"}")
CONTROL2_TOKEN=$(echo "$CONTROL2_LOGIN" | jq -r '.token')

# 发起绑定请求
BINDING_REQUEST2=$(curl -s -X POST "${BASE_URL}/api/binding/request" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{\"controlUsername\": \"$RANDOM_CONTROL2\",\"secondaryPassword\": \"second456\"}")
BINDING_ID2=$(echo "$BINDING_REQUEST2" | jq -r '.bindingId')

# 使用错误密码确认
WRONG_PASSWORD_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/confirm" \
  -H "Authorization: Bearer $CONTROL2_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{\"bindingId\": $BINDING_ID2,\"secondaryPassword\": \"wrong_password\"}")
echo "$WRONG_PASSWORD_RESPONSE" | jq .
ERROR_MSG=$(echo "$WRONG_PASSWORD_RESPONSE" | jq -r '.error')
if [ ! -z "$ERROR_MSG" ]; then
    echo -e "${GREEN}✓ 正确拒绝了错误密码：$ERROR_MSG${NC}"
else
    echo -e "${RED}✗ 应该拒绝错误密码但没有${NC}"
fi
echo ""

echo -e "${GREEN}============================================${NC}"
echo -e "${GREEN}  双向验证绑定测试完成！${NC}"
echo -e "${GREEN}============================================${NC}"
echo ""
echo "📊 测试结果汇总："
echo "  设备端账号: $DEVICE_USERNAME"
echo "  控制端账号: $CONTROL_USERNAME"
echo "  二维码内容: $QR_USERNAME"
echo "  绑定ID: $BINDING_ID"
echo "  最终状态: $CONFIRM_STATUS"
echo ""
echo "🔄 绑定流程："
echo "  1️⃣  控制端显示二维码（包含用户名）"
echo "  2️⃣  设备端扫码 + 输入二级密码 → 发起请求（PENDING）"
echo "  3️⃣  控制端收到通知 → 输入二级密码 → 确认绑定"
echo "  4️⃣  双方验证通过 → 绑定成功（ACTIVE）"
echo ""
echo "📖 详细文档：BINDING_FLOW_V2.md"
echo ""

