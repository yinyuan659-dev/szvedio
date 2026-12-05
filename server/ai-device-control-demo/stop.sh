#!/bin/bash
# ai.jar 停止脚本

APP_NAME="ai.jar"
PID_FILE="/opt/ai.pid"

# 通过PID文件停止
if [ -f "$PID_FILE" ]; then
    PID=$(cat "$PID_FILE")
    if ps -p $PID > /dev/null 2>&1; then
        echo "🛑 正在停止 $APP_NAME (PID: $PID) ..."
        kill $PID
        
        # 等待进程结束
        for i in {1..10}; do
            if ! ps -p $PID > /dev/null 2>&1; then
                echo "✅ $APP_NAME 已停止"
                rm -f "$PID_FILE"
                exit 0
            fi
            sleep 1
        done
        
        # 强制杀死
        echo "⚠️  进程未响应，强制终止..."
        kill -9 $PID 2>/dev/null
        rm -f "$PID_FILE"
        echo "✅ $APP_NAME 已强制停止"
    else
        echo "⚠️  PID文件存在但进程不存在，清理PID文件"
        rm -f "$PID_FILE"
    fi
else
    # 尝试通过进程名查找并停止
    PID=$(pgrep -f "java -jar.*ai.jar")
    if [ -n "$PID" ]; then
        echo "🛑 正在停止 $APP_NAME (PID: $PID) ..."
        kill $PID
        sleep 2
        if ps -p $PID > /dev/null 2>&1; then
            kill -9 $PID 2>/dev/null
        fi
        echo "✅ $APP_NAME 已停止"
    else
        echo "ℹ️  $APP_NAME 未在运行"
    fi
fi

