// MongoDB 初始化脚本
// 创建应用用户

// 切换到 admin 数据库
db = db.getSiblingDB('admin');

// 创建应用用户（如果不存在）
try {
    // 检查用户是否已存在
    var user = db.getUser('aiuser');
    if (user) {
        print('用户 aiuser 已存在，跳过创建');
    } else {
        // 创建用户
        db.createUser({
            user: 'aiuser',
            pwd: process.env.MONGO_PASSWORD || 'ChangeMe_MongoDB_Password_2025',
            roles: [
                {
                    role: 'readWrite',
                    db: 'device_control'
                },
                {
                    role: 'readWrite',
                    db: 'admin'
                }
            ]
        });
        print('✅ 应用用户 aiuser 创建成功');
    }
} catch (e) {
    print('❌ 创建用户失败: ' + e);
}

// 切换到应用数据库
db = db.getSiblingDB('device_control');
print('✅ 切换到数据库: device_control');
