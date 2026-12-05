#!/bin/bash

# AI Device Control - 绑定功能测试脚本
# 使用方法: bash test_binding_api.sh

BASE_URL="http://localhost:9999"

echo "============================================"
echo "  AI Device Control - 绑定功能测试"
echo "============================================"
echo ""

# 颜色定义
GREEN='\033[0;32m'
RED='\033[0;31m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# 测试1：获取默认密保问题
echo -e "${BLUE}[测试1] 获取默认密保问题${NC}"
curl -s "${BASE_URL}/api/config/security-questions" | jq .
echo ""
echo ""

# 测试2：设备端注册
echo -e "${BLUE}[测试2] 设备端注册${NC}"
echo "注意："
echo "  - username: 用户手动输入6位（字母或数字），必须唯一"
echo "  - deviceId: iOS自动获取（IDFV），必填"
RANDOM_USERNAME="dev$(printf "%03d" $((RANDOM % 1000)))"
DEVICE_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/device" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${RANDOM_USERNAME}\",
    \"deviceId\": \"test-ios-device-001\",
    \"password\": \"testPass123\",
    \"secondaryPassword\": \"secondPass456\",
    \"securityQuestion1\": \"您的出生年月日是？\",
    \"securityAnswer1\": \"19900101\",
    \"securityQuestion2\": \"您的老家是哪里？\",
    \"securityAnswer2\": \"北京\",
    \"securityQuestion3\": \"您最喜欢干的事是？\",
    \"securityAnswer3\": \"旅游\"
  }")
echo "$DEVICE_RESPONSE" | jq .
DEVICE_USERNAME=$(echo "$DEVICE_RESPONSE" | jq -r '.username')
ACTUAL_DEVICE_ID=$(echo "$DEVICE_RESPONSE" | jq -r '.deviceId')
echo -e "${GREEN}设备端账号: $DEVICE_USERNAME${NC}"
echo -e "${GREEN}实际设备ID: $ACTUAL_DEVICE_ID${NC}"
echo ""
echo ""

# 测试3：控制端注册
echo -e "${BLUE}[测试3] 控制端注册${NC}"
echo "注意：username由用户手动输入6位（字母或数字），必须唯一"
RANDOM_CONTROL="ctl$(printf "%03d" $((RANDOM % 1000)))"
CONTROL_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/register/control" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"${RANDOM_CONTROL}\",
    \"password\": \"testPass123\"
  }")
echo "$CONTROL_RESPONSE" | jq .
CONTROL_USERNAME=$(echo "$CONTROL_RESPONSE" | jq -r '.username')
echo -e "${GREEN}控制端账号: $CONTROL_USERNAME${NC}"
echo ""
echo ""

# 测试4：设备端登录
echo -e "${BLUE}[测试4] 设备端登录${NC}"
DEVICE_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$DEVICE_USERNAME\",
    \"password\": \"testPass123\"
  }")
echo "$DEVICE_LOGIN" | jq .
DEVICE_TOKEN=$(echo "$DEVICE_LOGIN" | jq -r '.token')
echo -e "${GREEN}设备端Token: ${DEVICE_TOKEN:0:30}...${NC}"
echo ""
echo ""

# 测试5：控制端登录
echo -e "${BLUE}[测试5] 控制端登录${NC}"
CONTROL_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$CONTROL_USERNAME\",
    \"password\": \"testPass123\"
  }")
echo "$CONTROL_LOGIN" | jq .
CONTROL_TOKEN=$(echo "$CONTROL_LOGIN" | jq -r '.token')
echo -e "${GREEN}控制端Token: ${CONTROL_TOKEN:0:30}...${NC}"
echo ""
echo ""

# 测试6：控制端生成绑定码
echo -e "${BLUE}[测试6] 控制端生成绑定码${NC}"
BIND_CODE_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/generate-code" \
  -H "Authorization: Bearer $CONTROL_TOKEN")
echo "$BIND_CODE_RESPONSE" | jq .
BIND_CODE=$(echo "$BIND_CODE_RESPONSE" | jq -r '.bindCode')
echo -e "${GREEN}绑定码: $BIND_CODE${NC}"
echo ""
echo ""

# 测试7：设备端扫码绑定
echo -e "${BLUE}[测试7] 设备端扫码绑定${NC}"
BIND_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/binding/bind" \
  -H "Authorization: Bearer $DEVICE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"bindCode\": \"$BIND_CODE\",
    \"secondaryPassword\": \"secondPass456\"
  }")
echo "$BIND_RESPONSE" | jq .
echo ""
echo ""

# 测试8：获取绑定列表
echo -e "${BLUE}[测试8] 获取绑定列表${NC}"
curl -s -X GET "${BASE_URL}/api/binding/list" \
  -H "Authorization: Bearer $DEVICE_TOKEN" | jq .
echo ""
echo ""

# 测试9：获取最大绑定数量
echo -e "${BLUE}[测试9] 获取最大绑定数量${NC}"
curl -s "${BASE_URL}/api/config/max-bind-count" | jq .
echo ""
echo ""

# 测试10：重置二级密码（测试密保问题）
echo -e "${BLUE}[测试10] 重置二级密码${NC}"
curl -s -X POST "${BASE_URL}/api/auth/reset-secondary-password" \
  -H "Content-Type: application/json" \
  -d "{
    \"username\": \"$DEVICE_USERNAME\",
    \"securityAnswer1\": \"19900101\",
    \"securityAnswer2\": \"北京\",
    \"securityAnswer3\": \"旅游\",
    \"newSecondaryPassword\": \"newSecondPass789\"
  }" | jq .
echo ""
echo ""

echo -e "${GREEN}============================================${NC}"
echo -e "${GREEN}  所有测试完成！${NC}"
echo -e "${GREEN}============================================${NC}"
echo ""
echo "测试账号信息："
echo "  设备端账号: $DEVICE_USERNAME / testPass123"
echo "  设备ID: $ACTUAL_DEVICE_ID (iOS自动获取)"
echo "  控制端账号: $CONTROL_USERNAME / testPass123"
echo "  二级密码已重置为: newSecondPass789"
echo ""
echo "⚠️  重要提示："
echo "  【用户名】"
echo "    - 用户手动输入6位（字母或数字）"
echo "    - 必须唯一"
echo "    - 设备端和控制端都需要用户输入"
echo ""
echo "  【设备ID】"
echo "    - 必填字段，不能为空"
echo "    - iOS自动获取（IDFV）"
echo "    - 用户无感知"
echo "    - 每个设备只能注册一次"
echo ""
echo "  详见：USERNAME_UPDATE.md 和 DEVICE_ID_GUIDE.md"
echo ""

