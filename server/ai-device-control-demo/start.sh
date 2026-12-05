#!/bin/bash
# ai.jar 启动脚本

APP_NAME="ai.jar"
APP_PATH="/opt/ai.jar"
LOG_FILE="/opt/ai.log"
PID_FILE="/opt/ai.pid"

# 检查是否已经运行
if [ -f "$PID_FILE" ]; then
    PID=$(cat "$PID_FILE")
    if ps -p $PID > /dev/null 2>&1; then
        echo "⚠️  $APP_NAME 已经在运行中 (PID: $PID)"
        exit 1
    else
        rm -f "$PID_FILE"
    fi
fi

# 启动应用
echo "🚀 正在启动 $APP_NAME ..."
nohup java -jar $APP_PATH > $LOG_FILE 2>&1 &

# 保存PID
PID=$!
echo $PID > "$PID_FILE"

# 等待几秒检查是否启动成功
sleep 3
if ps -p $PID > /dev/null 2>&1; then
    echo "✅ $APP_NAME 启动成功 (PID: $PID)"
    echo "📄 日志文件: $LOG_FILE"
    echo "📌 查看日志: tail -f $LOG_FILE"
else
    echo "❌ $APP_NAME 启动失败，请查看日志: $LOG_FILE"
    rm -f "$PID_FILE"
    exit 1
fi

