package com.example.aidevicecontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import jakarta.annotation.PostConstruct;
import java.util.TimeZone;

@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        // JVM 全局时区设置为北京时间（最早生效，影响所有 LocalDateTime.now()）
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(Application.class, args);
    }

    @PostConstruct
    public void init() {
        // Spring 容器初始化后再次确保时区正确
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }
}



