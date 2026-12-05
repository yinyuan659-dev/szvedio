package com.example.aidevicecontrol;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

public class PasswordTest {

    public static void main(String[] args) {
        PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        
        System.out.println(""+passwordEncoder.encode("123456"));
        // 测试密码
        String[] testPasswords = {"123456", "password", "admin123", "mySecret", "test2025"};
        
        System.out.println("=== BCrypt 密码加密测试 ===\n");
        
        for (String password : testPasswords) {
            System.out.println("原始密码: " + password);
            
            // 加密同一个密码多次，每次结果都不同
            String encoded1 = passwordEncoder.encode(password);
            String encoded2 = passwordEncoder.encode(password);
            String encoded3 = passwordEncoder.encode(password);
            
            System.out.println("加密结果1: " + encoded1);
            System.out.println("加密结果2: " + encoded2);
            System.out.println("加密结果3: " + encoded3);
            
            // 验证密码是否匹配
            boolean match1 = passwordEncoder.matches(password, encoded1);
            boolean match2 = passwordEncoder.matches(password, encoded2);
            boolean match3 = passwordEncoder.matches(password, encoded3);
            
            System.out.println("验证结果1: " + match1);
            System.out.println("验证结果2: " + match2);
            System.out.println("验证结果3: " + match3);
            
            // 测试错误密码
            boolean wrongMatch = passwordEncoder.matches("wrongpassword", encoded1);
            System.out.println("错误密码验证: " + wrongMatch);
            
            System.out.println("加密长度: " + encoded1.length() + " 字符");
            System.out.println("盐值部分: " + encoded1.substring(0, 29));
            System.out.println("哈希部分: " + encoded1.substring(29));
            
            System.out.println("-".repeat(80));
        }
        
        // 性能测试
        System.out.println("\n=== 性能测试 ===");
        String testPassword = "performance123";
        long startTime = System.currentTimeMillis();
        
        for (int i = 0; i < 100; i++) {
            passwordEncoder.encode(testPassword);
        }
        
        long endTime = System.currentTimeMillis();
        System.out.println("加密100次耗时: " + (endTime - startTime) + " 毫秒");
        
        // 验证性能测试
        String encoded = passwordEncoder.encode(testPassword);
        startTime = System.currentTimeMillis();
        
        for (int i = 0; i < 100; i++) {
            passwordEncoder.matches(testPassword, encoded);
        }
        
        endTime = System.currentTimeMillis();
        System.out.println("验证100次耗时: " + (endTime - startTime) + " 毫秒");
        
        // BCrypt 强度测试
        System.out.println("\n=== BCrypt 强度对比 ===");
        BCryptPasswordEncoder encoder4 = new BCryptPasswordEncoder(4);   // 弱
        BCryptPasswordEncoder encoder10 = new BCryptPasswordEncoder(10); // 默认
        BCryptPasswordEncoder encoder12 = new BCryptPasswordEncoder(12); // 强
        
        String testPwd = "strength123";
        
        startTime = System.currentTimeMillis();
        String weak = encoder4.encode(testPwd);
        long weakTime = System.currentTimeMillis() - startTime;
        
        startTime = System.currentTimeMillis();
        String normal = encoder10.encode(testPwd);
        long normalTime = System.currentTimeMillis() - startTime;
        
        startTime = System.currentTimeMillis();
        String strong = encoder12.encode(testPwd);
        long strongTime = System.currentTimeMillis() - startTime;
        
        System.out.println("强度4 (弱):   " + weak + " - 耗时: " + weakTime + "ms");
        System.out.println("强度10 (默认): " + normal + " - 耗时: " + normalTime + "ms");
        System.out.println("强度12 (强):   " + strong + " - 耗时: " + strongTime + "ms");
        
        System.out.println("\n=== 测试完成 ===");
    }
}