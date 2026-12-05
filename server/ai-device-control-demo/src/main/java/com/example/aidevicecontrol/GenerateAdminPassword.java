package com.example.aidevicecontrol;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.security.SecureRandom;

/**
 * 生成管理员密码 - 可直接运行
 */
public class GenerateAdminPassword {
    
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";
    private static final String SPECIAL = "!@#$%^&*()_+-=[]{}|;:,.<>?";
    private static final String ALL_CHARS = UPPER + LOWER + DIGITS + SPECIAL;
    
    private static final SecureRandom random = new SecureRandom();
    
    public static String generatePassword() {
        StringBuilder password = new StringBuilder(12);
        
        // 确保至少包含每种类型的字符
        password.append(UPPER.charAt(random.nextInt(UPPER.length())));
        password.append(LOWER.charAt(random.nextInt(LOWER.length())));
        password.append(DIGITS.charAt(random.nextInt(DIGITS.length())));
        password.append(SPECIAL.charAt(random.nextInt(SPECIAL.length())));
        
        // 填充剩余8位
        for (int i = 4; i < 12; i++) {
            password.append(ALL_CHARS.charAt(random.nextInt(ALL_CHARS.length())));
        }
        
        // 打乱顺序
        char[] chars = password.toString().toCharArray();
        for (int i = chars.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char temp = chars[i];
            chars[i] = chars[j];
            chars[j] = temp;
        }
        
        return new String(chars);
    }
    
    public static void main(String[] args) {
        System.out.println("==========================================");
        System.out.println("管理员密码生成工具");
        System.out.println("==========================================");
        System.out.println();
        
        // 生成密码
        String password = generatePassword();
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        String encoded = encoder.encode(password);
        
        System.out.println("✅ 生成的12位随机密码:");
        System.out.println("   原始密码: " + password);
        System.out.println();
        System.out.println("✅ BCrypt 加密后的密码:");
        System.out.println("   " + encoded);
        System.out.println();
        System.out.println("==========================================");
        System.out.println("使用说明:");
        System.out.println("==========================================");
        System.out.println("1. 将原始密码保存到安全的地方");
        System.out.println("2. 将加密后的密码复制到 AdminService.java 第55行");
        System.out.println("3. 修改代码:");
        System.out.println("   原代码: admin.setPassword(passwordEncoder.encode(\"admin123\"));");
        System.out.println("   新代码: admin.setPassword(\"" + encoded + "\");");
        System.out.println("==========================================");
        
        // 验证密码
        System.out.println();
        System.out.println("验证密码匹配:");
        boolean matches = encoder.matches(password, encoded);
        System.out.println("   验证结果: " + (matches ? "✅ 匹配成功" : "❌ 匹配失败"));
        System.out.println();
    }
}
