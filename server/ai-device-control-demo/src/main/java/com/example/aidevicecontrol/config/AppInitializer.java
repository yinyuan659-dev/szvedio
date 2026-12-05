package com.example.aidevicecontrol.config;

import com.example.aidevicecontrol.service.AdminService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 应用初始化
 */
@Component
public class AppInitializer implements CommandLineRunner {
    
    private static final Logger logger = LoggerFactory.getLogger(AppInitializer.class);
    
    @Autowired
    private AdminService adminService;
    
    @Override
    public void run(String... args) throws Exception {
        logger.info("应用初始化开始...");
        
        // 初始化默认管理员
        try {
            adminService.initDefaultAdmin();
            logger.info("默认管理员初始化完成");
        } catch (Exception e) {
            logger.error("默认管理员初始化失败", e);
        }
        
        logger.info("应用初始化完成");
    }
}

