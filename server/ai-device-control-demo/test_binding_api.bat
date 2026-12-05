@echo off
REM AI Device Control - 绑定功能测试脚本 (Windows版本)
REM 使用方法: test_binding_api.bat

setlocal enabledelayedexpansion

set BASE_URL=http://localhost:9999

echo ============================================
echo   AI Device Control - 绑定功能测试
echo ============================================
echo.

REM 测试1：获取默认密保问题
echo [测试1] 获取默认密保问题
curl -s "%BASE_URL%/api/config/security-questions"
echo.
echo.

REM 测试2：设备端注册
echo [测试2] 设备端注册
curl -s -X POST "%BASE_URL%/api/auth/register/device" ^
  -H "Content-Type: application/json" ^
  -d "{\"deviceId\":\"test-ios-device-001\",\"password\":\"testPass123\",\"secondaryPassword\":\"secondPass456\",\"securityQuestion1\":\"您的出生年月日是？\",\"securityAnswer1\":\"19900101\",\"securityQuestion2\":\"您的老家是哪里？\",\"securityAnswer2\":\"北京\",\"securityQuestion3\":\"您最喜欢干的事是？\",\"securityAnswer3\":\"旅游\"}"
echo.
echo 请手动记录设备端账号（v开头）
set /p DEVICE_USERNAME="请输入设备端账号: "
echo.

REM 测试3：控制端注册
echo [测试3] 控制端注册
curl -s -X POST "%BASE_URL%/api/auth/register/control" ^
  -H "Content-Type: application/json" ^
  -d "{\"password\":\"testPass123\"}"
echo.
echo 请手动记录控制端账号（c开头）
set /p CONTROL_USERNAME="请输入控制端账号: "
echo.

REM 测试4：设备端登录
echo [测试4] 设备端登录
curl -s -X POST "%BASE_URL%/api/auth/login" ^
  -H "Content-Type: application/json" ^
  -d "{\"username\":\"%DEVICE_USERNAME%\",\"password\":\"testPass123\"}"
echo.
echo 请手动记录设备端Token
set /p DEVICE_TOKEN="请输入设备端Token: "
echo.

REM 测试5：控制端登录
echo [测试5] 控制端登录
curl -s -X POST "%BASE_URL%/api/auth/login" ^
  -H "Content-Type: application/json" ^
  -d "{\"username\":\"%CONTROL_USERNAME%\",\"password\":\"testPass123\"}"
echo.
echo 请手动记录控制端Token
set /p CONTROL_TOKEN="请输入控制端Token: "
echo.

REM 测试6：控制端生成绑定码
echo [测试6] 控制端生成绑定码
curl -s -X POST "%BASE_URL%/api/binding/generate-code" ^
  -H "Authorization: Bearer %CONTROL_TOKEN%"
echo.
echo 请手动记录绑定码
set /p BIND_CODE="请输入绑定码: "
echo.

REM 测试7：设备端扫码绑定
echo [测试7] 设备端扫码绑定
curl -s -X POST "%BASE_URL%/api/binding/bind" ^
  -H "Authorization: Bearer %DEVICE_TOKEN%" ^
  -H "Content-Type: application/json" ^
  -d "{\"bindCode\":\"%BIND_CODE%\",\"secondaryPassword\":\"secondPass456\"}"
echo.
echo.

REM 测试8：获取绑定列表
echo [测试8] 获取绑定列表
curl -s -X GET "%BASE_URL%/api/binding/list" ^
  -H "Authorization: Bearer %DEVICE_TOKEN%"
echo.
echo.

REM 测试9：获取最大绑定数量
echo [测试9] 获取最大绑定数量
curl -s "%BASE_URL%/api/config/max-bind-count"
echo.
echo.

REM 测试10：重置二级密码
echo [测试10] 重置二级密码
curl -s -X POST "%BASE_URL%/api/auth/reset-secondary-password" ^
  -H "Content-Type: application/json" ^
  -d "{\"username\":\"%DEVICE_USERNAME%\",\"securityAnswer1\":\"19900101\",\"securityAnswer2\":\"北京\",\"securityAnswer3\":\"旅游\",\"newSecondaryPassword\":\"newSecondPass789\"}"
echo.
echo.

echo ============================================
echo   所有测试完成！
echo ============================================
echo.
echo 测试账号信息：
echo   设备端账号: %DEVICE_USERNAME% / testPass123
echo   控制端账号: %CONTROL_USERNAME% / testPass123
echo   二级密码已重置为: newSecondPass789
echo.

pause

