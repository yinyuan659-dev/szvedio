#!/bin/bash

# ============================================
# SRS 流媒体服务器一键安装脚本
# 适用于 CentOS 7/8 (x86_64 / aarch64)
# 🔥 修复 ARM64 + GCC 4.8.5 opus NEON 编译问题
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

# 服务器 IP（从配置文件读取或使用默认值）
SERVER_IP="8.162.11.163"
SRS_VERSION="6.0-r0"
SRS_VERSION_FULL="6.0.184"
SRS_INSTALL_DIR="/usr/local/src/srs"
SRS_CONFIG_DIR="$SRS_INSTALL_DIR/trunk/conf"
SRS_OBJS_DIR="$SRS_INSTALL_DIR/trunk/objs"
SRS_CONFIG_FILE="$SRS_CONFIG_DIR/srs.conf"

info "=========================================="
info "SRS 流媒体服务器一键安装"
info "=========================================="
info "服务器 IP: $SERVER_IP"
info "SRS 版本: $SRS_VERSION ($SRS_VERSION_FULL)"
info "系统架构: $(uname -m)"
info "GCC 版本: $(gcc --version 2>/dev/null | head -1 || echo '未安装')"
echo ""

# 1. 安装依赖
info "步骤 1/7: 安装依赖..."
info "安装编译工具和基础依赖..."
yum install -y gcc gcc-c++ make git wget unzip || {
    error "基础依赖安装失败"
    exit 1
}

info "安装开发库..."
yum install -y pcre-devel openssl-devel zlib-devel || {
    error "开发库安装失败"
    exit 1
}

info "安装构建工具..."
# 先安装/更新 libarchive（cmake 依赖）
yum install -y libarchive libarchive-devel || {
    warn "libarchive 安装失败，继续..."
}

# 安装 cmake（如果失败，尝试重新安装）
if ! yum install -y cmake cmake3; then
    warn "cmake 安装失败，尝试重新安装..."
    yum reinstall -y cmake cmake3 || yum install -y cmake cmake3
fi

yum install -y automake autoconf libtool || {
    error "构建工具安装失败"
    exit 1
}

info "安装 SRS 编译所需工具..."
yum install -y tcl tcl-devel || {
    error "SRS 编译工具安装失败"
    exit 1
}

info "安装其他可能需要的依赖..."
yum install -y perl perl-devel python3 python3-devel || {
    warn "部分可选依赖安装失败，继续安装..."
}

# 验证关键依赖
info "验证关键依赖..."
for cmd in gcc g++ make cmake tclsh; do
    if ! command -v $cmd &> /dev/null; then
        error "$cmd 未安装或不在 PATH 中"
        if [ "$cmd" = "cmake" ]; then
            warn "尝试安装 cmake3..."
            yum install -y cmake3 || yum install -y cmake
            # 创建软链接（如果 cmake3 存在但 cmake 不存在）
            if command -v cmake3 &> /dev/null && ! command -v cmake &> /dev/null; then
                ln -sf $(which cmake3) /usr/local/bin/cmake
            fi
        fi
    else
        info "✅ $cmd 已安装: $(which $cmd)"
    fi
done

info "✅ 所有依赖安装完成"

# 2. 检查是否已安装 SRS
if [ -f "$SRS_OBJS_DIR/srs" ]; then
    warn "检测到 SRS 已安装，是否重新安装？(y/n)"
    read -r response
    if [[ ! "$response" =~ ^[Yy]$ ]]; then
        info "取消安装"
        exit 0
    fi
    info "停止现有 SRS 服务..."
    if [ -f "$SRS_OBJS_DIR/srs.pid" ]; then
        kill $(cat "$SRS_OBJS_DIR/srs.pid") 2>/dev/null || true
        sleep 2
    fi
fi

# 3. 创建安装目录
info "步骤 2/7: 创建安装目录..."
mkdir -p "$SRS_INSTALL_DIR"
cd "$SRS_INSTALL_DIR"

# 4. 检查是否有本地安装包
info "步骤 3/7: 检查安装包..."

# 首先检查是否已存在正确的 trunk 目录
if [ -d "trunk" ] && [ -f "trunk/configure" ]; then
    info "已存在 trunk 目录且包含 configure 文件"
    # 检查是否有嵌套的 trunk/trunk
    if [ -d "trunk/trunk" ] && [ -f "trunk/trunk/configure" ]; then
        warn "检测到嵌套 trunk 目录，正在修复..."
        mv trunk/trunk trunk_new
        rm -rf trunk
        mv trunk_new trunk
        info "✅ 已修复嵌套目录结构"
    else
        info "✅ trunk 目录结构正常，跳过解压步骤"
    fi
# 支持多种文件名格式
elif [ -f "srs-server-${SRS_VERSION}.tar.gz" ]; then
    info "找到本地安装包: srs-server-${SRS_VERSION}.tar.gz"
    info "解压安装包..."
    tar -xzf "srs-server-${SRS_VERSION}.tar.gz"
    
    # 检查解压后的目录结构
    if [ -d "srs-server-${SRS_VERSION}" ]; then
        info "检测到目录: srs-server-${SRS_VERSION}"
        
        # 如果 trunk 目录已存在，先备份或删除
        if [ -d "trunk" ]; then
            warn "trunk 目录已存在，先备份..."
            if [ -d "trunk_backup" ]; then
                rm -rf trunk_backup
            fi
            mv trunk trunk_backup
        fi
        
        # 检查是否有嵌套的 trunk 目录（srs-server-6.0-r0/trunk/trunk）
        if [ -d "srs-server-${SRS_VERSION}/trunk/trunk" ] && [ -f "srs-server-${SRS_VERSION}/trunk/trunk/configure" ]; then
            info "检测到嵌套 trunk 目录结构，提取内层 trunk..."
            mv "srs-server-${SRS_VERSION}/trunk/trunk" trunk
            rm -rf "srs-server-${SRS_VERSION}"
        # 检查是否有 trunk 子目录
        elif [ -d "srs-server-${SRS_VERSION}/trunk" ] && [ -f "srs-server-${SRS_VERSION}/trunk/configure" ]; then
            info "找到 trunk 子目录，移动到根目录..."
            mv "srs-server-${SRS_VERSION}/trunk" trunk
            rm -rf "srs-server-${SRS_VERSION}"
        elif [ -f "srs-server-${SRS_VERSION}/configure" ]; then
            info "configure 文件在根目录，重命名为 trunk..."
            mv "srs-server-${SRS_VERSION}" trunk
        else
            # 查找包含 configure 的目录
            CONFIGURE_DIR=$(find "srs-server-${SRS_VERSION}" -name "configure" -type f | head -1 | xargs dirname)
            if [ -n "$CONFIGURE_DIR" ]; then
                info "找到 configure 文件在: $CONFIGURE_DIR"
                # 如果找到的是嵌套的 trunk/trunk，提取内层
                if [[ "$CONFIGURE_DIR" == *"/trunk/trunk" ]]; then
                    info "检测到嵌套 trunk 结构，提取内层..."
                    mv "$(dirname "$CONFIGURE_DIR")/trunk" trunk
                    rm -rf "srs-server-${SRS_VERSION}"
                else
                    mv "$CONFIGURE_DIR" trunk
                    rm -rf "srs-server-${SRS_VERSION}"
                fi
            else
                error "无法找到 configure 文件，请检查安装包"
                error "当前目录内容："
                ls -la "srs-server-${SRS_VERSION}/" | head -10
                exit 1
            fi
        fi
        
        # 清理备份（如果新 trunk 正常）
        if [ -d "trunk" ] && [ -f "trunk/configure" ] && [ -d "trunk_backup" ]; then
            info "清理旧备份..."
            rm -rf trunk_backup
        fi
    else
        error "解压后未找到 srs-server-${SRS_VERSION} 目录"
        error "当前目录内容："
        ls -la
        exit 1
    fi
elif [ -f "srs-${SRS_VERSION}.tar.gz" ]; then
    info "找到本地安装包: srs-${SRS_VERSION}.tar.gz"
    tar -xzf "srs-${SRS_VERSION}.tar.gz"
    # 如果 trunk 已存在，先备份
    if [ -d "trunk" ]; then
        warn "trunk 目录已存在，先备份..."
        [ -d "trunk_backup" ] && rm -rf trunk_backup
        mv trunk trunk_backup
    fi
    # 检查是否需要重命名
    if [ -d "srs-${SRS_VERSION}" ]; then
        if [ -f "srs-${SRS_VERSION}/configure" ]; then
            mv "srs-${SRS_VERSION}" trunk
        elif [ -d "srs-${SRS_VERSION}/trunk" ]; then
            mv "srs-${SRS_VERSION}/trunk" trunk
            rm -rf "srs-${SRS_VERSION}"
        fi
    fi
    # 清理备份
    if [ -d "trunk" ] && [ -f "trunk/configure" ] && [ -d "trunk_backup" ]; then
        rm -rf trunk_backup
    fi
else
    error "未找到 SRS 安装包！"
    error "请将以下任一文件上传到 $SRS_INSTALL_DIR/ 目录："
    error "  - srs-server-${SRS_VERSION}.tar.gz (推荐)"
    error "  - srs-${SRS_VERSION}.tar.gz"
    error "或者将 SRS 源码目录上传到 $SRS_INSTALL_DIR/trunk/"
    error ""
    error "下载地址："
    error "  https://github.com/ossrs/srs/releases/download/v${SRS_VERSION}/srs-server-${SRS_VERSION}.tar.gz"
    error "  或国内镜像："
    error "  https://gitee.com/ossrs/srs/releases/download/v${SRS_VERSION}/srs-server-${SRS_VERSION}.tar.gz"
    exit 1
fi

# 验证 trunk 目录和 configure 文件
if [ ! -d "trunk" ]; then
    error "未找到 trunk 目录"
    error "当前目录内容："
    ls -la
    exit 1
fi

# 检查是否有嵌套的 trunk/trunk 结构
if [ -d "trunk/trunk" ] && [ -f "trunk/trunk/configure" ]; then
    warn "检测到嵌套 trunk/trunk 目录结构，正在修复..."
    mv trunk/trunk trunk_temp
    rm -rf trunk
    mv trunk_temp trunk
    info "✅ 已修复嵌套目录结构"
fi

if [ ! -f "trunk/configure" ]; then
    error "未找到 configure 文件"
    error "trunk 目录内容："
    ls -la trunk/ | head -20
    error ""
    error "尝试查找 configure 文件："
    find trunk -name "configure" -type f 2>/dev/null | head -5
    exit 1
fi

info "✅ 验证通过：找到 configure 文件: trunk/configure"

# 5. 编译安装
info "步骤 4/7: 编译安装 SRS..."
cd "$SRS_INSTALL_DIR/trunk" || {
    error "无法进入 trunk 目录"
    exit 1
}

info "当前目录: $(pwd)"
info "检查 configure 文件..."
ls -lh configure

# 清理之前的编译残留
info "清理之前的编译残留..."
make clean 2>/dev/null || true

# 在运行 configure 之前，再次验证 cmake
info "验证 cmake 是否可用..."

# 修复 cmake 符号错误（如果存在）
if command -v cmake &> /dev/null; then
    if ! cmake --version &> /dev/null; then
        warn "cmake 存在但无法运行，可能是库依赖问题..."
        info "尝试更新 libarchive..."
        yum update -y libarchive libarchive-devel || yum install -y libarchive libarchive-devel
        # 如果还是不行，尝试使用 cmake3
        if command -v cmake3 &> /dev/null; then
            if cmake3 --version &> /dev/null; then
                info "使用 cmake3 替代 cmake..."
                ln -sf $(which cmake3) /usr/local/bin/cmake
            fi
        fi
    fi
fi

if ! command -v cmake &> /dev/null; then
    warn "cmake 不在 PATH 中，尝试查找..."
    
    # 查找 cmake
    CMAKE_PATH=$(find /usr -name "cmake" -type f 2>/dev/null | head -1)
    CMAKE3_PATH=$(find /usr -name "cmake3" -type f 2>/dev/null | head -1)
    
    if [ -n "$CMAKE3_PATH" ]; then
        info "找到 cmake3: $CMAKE3_PATH"
        # 创建软链接到 /usr/local/bin（通常在 PATH 中）
        ln -sf "$CMAKE3_PATH" /usr/local/bin/cmake
        info "✅ 已创建 cmake 软链接"
    elif [ -n "$CMAKE_PATH" ]; then
        info "找到 cmake: $CMAKE_PATH"
        # 确保在 PATH 中
        if [[ ":$PATH:" != *":$(dirname $CMAKE_PATH):"* ]]; then
            export PATH="$(dirname $CMAKE_PATH):$PATH"
            info "✅ 已添加到 PATH"
        fi
    else
        error "未找到 cmake，尝试重新安装..."
        yum install -y cmake cmake3
        if ! command -v cmake &> /dev/null && command -v cmake3 &> /dev/null; then
            ln -sf $(which cmake3) /usr/local/bin/cmake
        fi
    fi
    
    # 再次验证
    if ! command -v cmake &> /dev/null; then
        error "cmake 仍然不可用，请手动安装："
        error "  yum install -y cmake"
        error "  或: yum install -y cmake3 && ln -sf \$(which cmake3) /usr/local/bin/cmake"
        exit 1
    fi
fi

# 验证 cmake 是否能正常运行
if ! cmake --version &> /dev/null; then
    error "cmake 命令存在但无法运行（可能是库依赖问题）"
    error "尝试修复..."
    
    # 更新 libarchive
    yum update -y libarchive libarchive-devel 2>/dev/null || yum install -y libarchive libarchive-devel
    
    # 如果还是不行，尝试使用 cmake3
    if command -v cmake3 &> /dev/null && cmake3 --version &> /dev/null; then
        info "使用 cmake3 替代 cmake..."
        rm -f /usr/local/bin/cmake
        ln -sf $(which cmake3) /usr/local/bin/cmake
    else
        error "cmake 和 cmake3 都无法使用"
        error "请手动修复："
        error "  yum update -y libarchive libarchive-devel"
        error "  或: yum reinstall -y cmake"
        exit 1
    fi
fi

CMAKE_VERSION=$(cmake --version 2>/dev/null | head -1 || echo "未知版本")
info "✅ cmake 可用: $CMAKE_VERSION"

# ============================================================
# 🔥🔥🔥 ARM64 + GCC < 9 修复：opus NEON intrinsics 编译报错
# 问题：GCC 4.8.5 编译 opus-1.3.1 的 celt_neon_intr.c 时
#       ARM NEON 内联汇编类型不兼容导致编译失败
# 方案：在 SRS 构建脚本中找到 opus 的 ./configure 并加 --disable-intrinsics
#       仅关闭 NEON 硬件加速指令，对音频编码性能几乎无影响
# ============================================================
ARCH=$(uname -m)
GCC_MAJOR=$(gcc -dumpversion 2>/dev/null | cut -d. -f1)

if [ "$ARCH" = "aarch64" ] && [ -n "$GCC_MAJOR" ] && [ "$GCC_MAJOR" -lt 9 ] 2>/dev/null; then
    info "🔧 检测到 ARM64 + GCC ${GCC_MAJOR}.x，修复 opus NEON 编译兼容性..."
    
    OPUS_PATCHED=false
    
    # 方法1：在 auto/ 目录中搜索包含 opus configure 的脚本
    for auto_file in $(find auto/ -name "*.sh" -type f 2>/dev/null); do
        if grep -q "opus" "$auto_file" && grep -q "\./configure" "$auto_file"; then
            if grep -q "disable-intrinsics" "$auto_file"; then
                info "  ✅ $auto_file 已包含 --disable-intrinsics，跳过"
                OPUS_PATCHED=true
            else
                info "  📝 在 $auto_file 中修补 opus configure..."
                # 匹配 opus 目录下的 ./configure 行，添加 --disable-intrinsics
                sed -i '/opus.*\.\/configure/s|\.\/configure|./configure --disable-intrinsics|g' "$auto_file"
                # 也匹配反过来的情况: ./configure 在 opus 上下文中
                sed -i '/cd.*opus/,/make/{s|\.\/configure |./configure --disable-intrinsics |}' "$auto_file"
                if grep -q "disable-intrinsics" "$auto_file"; then
                    info "  ✅ 已修补: $auto_file"
                    OPUS_PATCHED=true
                fi
            fi
        fi
    done
    
    # 方法2：如果 auto/ 里没找到，搜索 3rdparty 目录
    if [ "$OPUS_PATCHED" = false ]; then
        for build_file in $(find . -maxdepth 3 -name "Makefile" -o -name "*.sh" 2>/dev/null | xargs grep -l "opus" 2>/dev/null); do
            if grep -q "\./configure" "$build_file" && ! grep -q "disable-intrinsics" "$build_file"; then
                info "  📝 在 $build_file 中修补 opus configure..."
                sed -i '/opus/,/configure/{s|\.\/configure|./configure --disable-intrinsics|}' "$build_file"
                if grep -q "disable-intrinsics" "$build_file"; then
                    info "  ✅ 已修补: $build_file"
                    OPUS_PATCHED=true
                fi
            fi
        done
    fi
    
    # 方法3：如果以上都没找到，直接修改 opus 源码的 configure（如果已解压）
    if [ "$OPUS_PATCHED" = false ]; then
        OPUS_DIRS=$(find . -type d -name "opus-*" 2>/dev/null)
        if [ -n "$OPUS_DIRS" ]; then
            info "  📝 找到 opus 源码目录，尝试预配置..."
            for opus_dir in $OPUS_DIRS; do
                if [ -f "$opus_dir/configure" ]; then
                    info "  发现 $opus_dir/configure"
                    # 在 opus 的 configure 中禁用 intrinsics 检测
                    # 修改 enable_intrinsics 默认值为 no
                    sed -i 's|enable_intrinsics=yes|enable_intrinsics=no|g' "$opus_dir/configure"
                    if grep -q "enable_intrinsics=no" "$opus_dir/configure"; then
                        info "  ✅ 已直接修改 opus configure 默认禁用 intrinsics"
                        OPUS_PATCHED=true
                    fi
                fi
            done
        fi
    fi
    
    if [ "$OPUS_PATCHED" = true ]; then
        info "🔧 ✅ opus NEON 兼容性修复完成"
    else
        warn "🔧 未找到 opus 构建配置，将尝试通过环境变量修复..."
        # 最后的兜底方案：通过 CFLAGS 禁用 NEON intrinsics 宏
        export CFLAGS="${CFLAGS} -DOPUS_ARM_MAY_HAVE_NEON_INTR=0 -DOPUS_ARM_PRESUME_NEON_INTR=0"
        export CXXFLAGS="${CXXFLAGS} -DOPUS_ARM_MAY_HAVE_NEON_INTR=0 -DOPUS_ARM_PRESUME_NEON_INTR=0"
        info "  已设置 CFLAGS 禁用 opus NEON intrinsics 宏"
    fi
    echo ""
else
    if [ "$ARCH" = "aarch64" ]; then
        info "ARM64 架构 + GCC ${GCC_MAJOR}.x（>=9），无需修复 opus"
    else
        info "x86_64 架构，无需修复 opus"
    fi
fi

# 配置编译选项
info "运行 configure..."
./configure --prefix="$SRS_OBJS_DIR" --with-ssl --with-hls --with-http-callback --with-http-server --with-http-api --with-rtc || {
    error "configure 失败"
    error "请检查错误信息，可能需要安装额外的依赖"
    exit 1
}

# 编译
make -j$(nproc)

# 安装
make install

info "✅ SRS 编译安装完成"

# 6. 创建配置目录和文件
info "步骤 5/7: 创建配置文件..."
mkdir -p "$SRS_CONFIG_DIR"
mkdir -p "$SRS_OBJS_DIR/nginx/html"

# 创建配置文件
cat > "$SRS_CONFIG_FILE" <<EOF
#-------------------- 全局 --------------------

listen              1935;
max_connections     2000;
pid                 $SRS_OBJS_DIR/srs.pid;
srs_log_tank        file;
srs_log_file        $SRS_OBJS_DIR/srs.log;
srs_log_level       warn;
daemon              off;

# ⚡ 性能优化：多线程处理
threads             4;

#-------------------- HTTP API（管理） --------------------
http_api {
    enabled on;
    listen 1985;
    crossdomain on;
}

#-------------------- 静态文件 / HTTP 服务 --------------------
http_server {
    enabled on;
    listen 7001;
    dir $SRS_OBJS_DIR/nginx/html;
    crossdomain on;
}

#-------------------- WebRTC 服务 --------------------
rtc_server {
    enabled on;
    listen 7999;
    candidate $SERVER_IP;
}

#-------------------- 默认虚拟主机（200ms缓冲 + 低延迟） --------------------
vhost __defaultVhost__ {
    min_latency on;
    tcp_nodelay on;
    mix_correct on;
    chunk_size 60000;
    
    # ========================================
    # WebRTC配置
    # ========================================
    rtc {
        enabled on;
        rtmp_to_rtc off;
        stun_timeout 30;
        stun_strict_check off;
        nack on;
        nack_no_copy off;
    }
    
    # ========================================
    # 播放配置（200ms缓冲优化）
    # ========================================
    play {
        gop_cache off;
        gop_cache_max_frames 5;
        queue_length 30;
        mw_latency 150;
        send_min_interval 4.0;
        reduce_sequence_header off;
    }
    
    # ========================================
    # 发布配置
    # ========================================
    publish {
        mr off;
        mr_latency 0;
        firstpkt_timeout 20000;
        normal_timeout 10000;
    }
    
    # ========================================
    # HLS（关闭）
    # ========================================
    hls {
        enabled off;
        hls_path $SRS_OBJS_DIR/nginx/html;
        hls_fragment 1;
        hls_window 3;
        hls_wait_keyframe on;
        hls_cleanup on;
    }
    
    # ========================================
    # HTTP-FLV（关闭）
    # ========================================
    http_remux {
        enabled off;
        mount [vhost]/[app]/[stream].flv;
        hstrs on;
    }
}
EOF

info "✅ 配置文件已创建: $SRS_CONFIG_FILE"

# 7. 创建 systemd 服务文件
info "步骤 6/7: 创建 systemd 服务..."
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

systemctl daemon-reload
systemctl enable srs.service

info "✅ systemd 服务已创建"

# 8. 创建启动脚本
info "步骤 7/7: 创建管理脚本..."
cat > /usr/local/bin/srs-start.sh <<'SCRIPT_EOF'
#!/bin/bash
SRS_OBJS_DIR="/usr/local/src/srs/trunk/objs"
SRS_CONFIG_FILE="/usr/local/src/srs/trunk/conf/srs.conf"

if [ -f "$SRS_OBJS_DIR/srs.pid" ]; then
    PID=$(cat "$SRS_OBJS_DIR/srs.pid")
    if ps -p $PID > /dev/null 2>&1; then
        echo "SRS 已在运行 (PID: $PID)"
        exit 0
    fi
fi

cd "$SRS_OBJS_DIR"
nohup ./srs -c "$SRS_CONFIG_FILE" > /dev/null 2>&1 &
echo "SRS 启动中..."
sleep 2
if [ -f "$SRS_OBJS_DIR/srs.pid" ]; then
    PID=$(cat "$SRS_OBJS_DIR/srs.pid")
    echo "✅ SRS 已启动 (PID: $PID)"
else
    echo "❌ SRS 启动失败，请查看日志: $SRS_OBJS_DIR/srs.log"
fi
SCRIPT_EOF

cat > /usr/local/bin/srs-stop.sh <<'SCRIPT_EOF'
#!/bin/bash
SRS_OBJS_DIR="/usr/local/src/srs/trunk/objs"

if [ ! -f "$SRS_OBJS_DIR/srs.pid" ]; then
    echo "SRS 未运行"
    exit 0
fi

PID=$(cat "$SRS_OBJS_DIR/srs.pid")
if ps -p $PID > /dev/null 2>&1; then
    kill $PID
    sleep 2
    if ps -p $PID > /dev/null 2>&1; then
        kill -9 $PID
    fi
    echo "✅ SRS 已停止 (PID: $PID)"
    rm -f "$SRS_OBJS_DIR/srs.pid"
else
    echo "SRS 进程不存在，清理 PID 文件"
    rm -f "$SRS_OBJS_DIR/srs.pid"
fi
SCRIPT_EOF

chmod +x /usr/local/bin/srs-start.sh
chmod +x /usr/local/bin/srs-stop.sh

info "✅ 管理脚本已创建"

# 验证安装
echo ""
info "=========================================="
info "安装完成！"
info "=========================================="
info "SRS 安装目录: $SRS_OBJS_DIR"
info "配置文件: $SRS_CONFIG_FILE"
info "日志文件: $SRS_OBJS_DIR/srs.log"
echo ""
info "服务端口:"
info "  RTMP: 1935"
info "  HTTP API: 1985"
info "  HTTP Server: 7001"
info "  WebRTC: 7999"
echo ""
info "管理命令:"
info "  启动: systemctl start srs 或 /usr/local/bin/srs-start.sh"
info "  停止: systemctl stop srs 或 /usr/local/bin/srs-stop.sh"
info "  状态: systemctl status srs"
info "  查看日志: tail -f $SRS_OBJS_DIR/srs.log"
echo ""
info "现在可以启动 SRS 服务了！"
info "=========================================="
