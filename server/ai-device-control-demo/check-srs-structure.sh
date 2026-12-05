#!/bin/bash

# 快速检查 SRS 解压后的目录结构

SRS_INSTALL_DIR="/usr/local/src/srs"

echo "=========================================="
echo "检查 SRS 目录结构"
echo "=========================================="
echo ""

cd "$SRS_INSTALL_DIR" || exit 1

echo "当前目录: $(pwd)"
echo ""
echo "目录内容:"
ls -la
echo ""

# 查找 configure 文件
echo "查找 configure 文件:"
find . -name "configure" -type f 2>/dev/null
echo ""

# 查找可能的源码目录
echo "查找可能的源码目录:"
find . -maxdepth 2 -type d -name "*srs*" 2>/dev/null
echo ""

# 检查是否有 trunk 目录
if [ -d "trunk" ]; then
    echo "✅ 找到 trunk 目录"
    echo "trunk 目录内容:"
    ls -la trunk/ | head -10
    echo ""
    if [ -f "trunk/configure" ]; then
        echo "✅ 找到 configure 文件: trunk/configure"
    else
        echo "❌ trunk 目录中没有 configure 文件"
    fi
else
    echo "❌ 未找到 trunk 目录"
fi
