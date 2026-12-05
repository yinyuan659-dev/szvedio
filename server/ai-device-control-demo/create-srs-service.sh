#!/bin/bash

# ============================================
# 创建 SRS systemd 服务
# ============================================

set -e

# 颜色定义
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m' # No Color

info() {
    echo -e "${GREEN}[INFO]${NC} $1"
}

warn() {
    echo -e "${YELLOW}[WARN]${NC} $1"
}

error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

# 检查是否为 root 用户
if [ "$EUID" -ne 0 ]; then 
    error "请使用 root 用户运行此脚本"
    exit 1
fi

SRS_OBJS_DIR="/usr/local/src/srs/trunk/objs"
SRS_CONFIG_FILE="/usr/local/src/srs/trunk/conf/my.conf"

# 如果 my.conf 不存在，使用 srs.conf
if [ ! -f "$SRS_CONFIG_FILE" ]; then
    SRS_CONFIG_FILE="/usr/local/src/srs/trunk/conf/srs.conf"
fi

info "=========================================="
info "创建 SRS systemd 服务"
info "=========================================="
echo ""

# 检查配置文件
if [ ! -f "$SRS_CONFIG_FILE" ]; then
    error "配置文件不存在: $SRS_CONFIG_FILE"
    exit 1
fi

info "使用配置文件: $SRS_CONFIG_FILE"

# 创建 systemd 服务文件
info "创建 systemd 服务文件..."
cat > /etc/systemd/system/srs.service <<EOF
[Unit]
Description=SRS Streaming Server
After=network.target

[Service]
Type=forking
PIDFile=$SRS_OBJS_DIR/srs.pid
ExecStart=$SRS_OBJS_DIR/srs -c $SRS_CONFIG_FILE
ExecReload=/bin/kill -HUP \$MAINPID
ExecStop=/bin/kill -QUIT \$MAINPID
Restart=always
RestartSec=5
User=root
WorkingDirectory=$SRS_OBJS_DIR

[Install]
WantedBy=multi-user.target
EOF

info "✅ systemd 服务文件已创建: /etc/systemd/system/srs.service"

# 重新加载 systemd
info "重新加载 systemd..."
systemctl daemon-reload

# 启用服务（开机自启）
info "启用 SRS 服务（开机自启）..."
systemctl enable srs.service

echo ""
info "=========================================="
info "服务创建完成！"
info "=========================================="
echo ""
info "管理命令:"
info "  启动: systemctl start srs"
info "  停止: systemctl stop srs"
info "  重启: systemctl restart srs"
info "  状态: systemctl status srs"
info "  查看日志: journalctl -u srs -f"
echo ""
info "注意："
info "  如果 SRS 正在运行，请先停止: ./srs-stop.sh"
info "  然后使用 systemctl start srs 启动"
info "=========================================="
