#!/bin/bash
#
# 数据库自动备份脚本
# 每天早上8点执行，备份 MySQL 和 MongoDB 数据库
# 备份文件存放在 /opt/yql/www/soft 目录下
#

# ==================== 配置区域（请填写） ====================

# MySQL 配置
MYSQL_HOST="localhost"
MYSQL_PORT="3306"
MYSQL_USER="root"
MYSQL_PASSWORD="你的MySQL密码"
MYSQL_DATABASE="ai_device_control"

# MongoDB 配置
MONGO_HOST="localhost"
MONGO_PORT="27017"
MONGO_USER="root"
MONGO_PASSWORD="你的MongoDB密码"
MONGO_DATABASE="ai_device_control"
MONGO_AUTH_DB="admin"

# 备份目录
BACKUP_DIR="/opt/yql/www/soft"

# 保留最近N天的备份（自动清理旧备份）
KEEP_DAYS=7

# ==================== 脚本逻辑 ====================

# 日期格式
DATE=$(date +%Y%m%d_%H%M%S)
DATE_SHORT=$(date +%Y%m%d)

# 创建备份目录（如果不存在）
mkdir -p ${BACKUP_DIR}

# 日志函数
log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] $1"
}

log "=========================================="
log "开始数据库备份..."
log "=========================================="

# ==================== MySQL 备份 ====================
log "正在备份 MySQL 数据库..."

MYSQL_BACKUP_FILE="${BACKUP_DIR}/mysql_backup_${DATE}.sql.gz"

# 使用 docker exec 备份 MySQL（如果运行在Docker中）
if docker ps | grep -q "ai-device-mysql"; then
    log "检测到 MySQL 运行在 Docker 中..."
    docker exec ai-device-mysql mysqldump \
        -u${MYSQL_USER} \
        -p${MYSQL_PASSWORD} \
        --single-transaction \
        --routines \
        --triggers \
        ${MYSQL_DATABASE} | gzip > ${MYSQL_BACKUP_FILE}
else
    # 直接使用 mysqldump（如果MySQL在本地运行）
    mysqldump \
        -h${MYSQL_HOST} \
        -P${MYSQL_PORT} \
        -u${MYSQL_USER} \
        -p${MYSQL_PASSWORD} \
        --single-transaction \
        --routines \
        --triggers \
        ${MYSQL_DATABASE} | gzip > ${MYSQL_BACKUP_FILE}
fi

if [ $? -eq 0 ]; then
    MYSQL_SIZE=$(du -h ${MYSQL_BACKUP_FILE} | cut -f1)
    log "MySQL 备份成功: ${MYSQL_BACKUP_FILE} (${MYSQL_SIZE})"
else
    log "MySQL 备份失败!"
fi

# ==================== MongoDB 备份 ====================
log "正在备份 MongoDB 数据库..."

MONGO_BACKUP_DIR="${BACKUP_DIR}/mongo_backup_${DATE}"
MONGO_BACKUP_FILE="${BACKUP_DIR}/mongo_backup_${DATE}.tar.gz"

# 使用 docker exec 备份 MongoDB（如果运行在Docker中）
if docker ps | grep -q "ai-device-mongodb"; then
    log "检测到 MongoDB 运行在 Docker 中..."
    docker exec ai-device-mongodb mongodump \
        --host=${MONGO_HOST} \
        --port=${MONGO_PORT} \
        --username=${MONGO_USER} \
        --password=${MONGO_PASSWORD} \
        --authenticationDatabase=${MONGO_AUTH_DB} \
        --db=${MONGO_DATABASE} \
        --out=/tmp/mongo_backup_${DATE}
    
    # 从容器复制到宿主机
    docker cp ai-device-mongodb:/tmp/mongo_backup_${DATE} ${MONGO_BACKUP_DIR}
    
    # 清理容器内的临时文件
    docker exec ai-device-mongodb rm -rf /tmp/mongo_backup_${DATE}
else
    # 直接使用 mongodump（如果MongoDB在本地运行）
    mongodump \
        --host=${MONGO_HOST} \
        --port=${MONGO_PORT} \
        --username=${MONGO_USER} \
        --password=${MONGO_PASSWORD} \
        --authenticationDatabase=${MONGO_AUTH_DB} \
        --db=${MONGO_DATABASE} \
        --out=${MONGO_BACKUP_DIR}
fi

# 压缩 MongoDB 备份
if [ -d "${MONGO_BACKUP_DIR}" ]; then
    tar -czf ${MONGO_BACKUP_FILE} -C ${BACKUP_DIR} mongo_backup_${DATE}
    rm -rf ${MONGO_BACKUP_DIR}
    
    if [ $? -eq 0 ]; then
        MONGO_SIZE=$(du -h ${MONGO_BACKUP_FILE} | cut -f1)
        log "MongoDB 备份成功: ${MONGO_BACKUP_FILE} (${MONGO_SIZE})"
    else
        log "MongoDB 备份压缩失败!"
    fi
else
    log "MongoDB 备份失败!"
fi

# ==================== 创建最新备份的软链接 ====================
log "创建最新备份的软链接..."

# MySQL 最新备份链接
ln -sf ${MYSQL_BACKUP_FILE} ${BACKUP_DIR}/mysql_backup_latest.sql.gz

# MongoDB 最新备份链接
ln -sf ${MONGO_BACKUP_FILE} ${BACKUP_DIR}/mongo_backup_latest.tar.gz

# 创建备份信息文件（供HTML页面读取）
cat > ${BACKUP_DIR}/backup_info.json << EOF
{
    "lastBackupTime": "$(date '+%Y-%m-%d %H:%M:%S')",
    "lastBackupDate": "${DATE_SHORT}",
    "mysqlFile": "mysql_backup_${DATE}.sql.gz",
    "mongoFile": "mongo_backup_${DATE}.tar.gz",
    "mysqlLatest": "mysql_backup_latest.sql.gz",
    "mongoLatest": "mongo_backup_latest.tar.gz"
}
EOF

# ==================== 清理旧备份 ====================
log "清理 ${KEEP_DAYS} 天前的旧备份..."

find ${BACKUP_DIR} -name "mysql_backup_*.sql.gz" -mtime +${KEEP_DAYS} -delete
find ${BACKUP_DIR} -name "mongo_backup_*.tar.gz" -mtime +${KEEP_DAYS} -delete

log "=========================================="
log "数据库备份完成！"
log "=========================================="

# 列出当前备份文件
log "当前备份文件:"
ls -lh ${BACKUP_DIR}/*.gz 2>/dev/null | while read line; do
    log "  $line"
done
