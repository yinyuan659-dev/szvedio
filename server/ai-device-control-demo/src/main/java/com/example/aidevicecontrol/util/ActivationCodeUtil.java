package com.example.aidevicecontrol.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 激活码工具类
 * 安全设计：
 * 1. 使用环境变量中的主密钥(MASTER_SECRET)进行HMAC签名
 * 2. 激活码存储在数据库中，伪造的码查不到直接拒绝
 * 3. 即使源码泄露，没有主密钥也无法生成有效激活码
 */
@Component
public class ActivationCodeUtil {
    
    // 激活码字符集（排除容易混淆的字符：0O1lI）
    private static final String CODE_CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    
    private static final SecureRandom secureRandom = new SecureRandom();
    
    @Value("${activation.master-secret:DEFAULT_SECRET_CHANGE_ME_IN_PRODUCTION}")
    private String masterSecret;
    
    /**
     * 生成激活码
     * 格式: XXXX-XXXX-XXXX-XXXX (16位)
     * 
     * @param agentId 代理ID
     * @param level 等级 (1=标清, 2=高清, 3=超清, 4=4K)
     * @return 激活码
     */
    public String generateCode(Long agentId, Integer level) {
        return generateCode(agentId, level, 1);  // 默认普通激活码
    }
    
    /**
     * 生成激活码（支持码类型）
     * 格式: XXXX-XXXX-XXXX-XXXX (16位)
     * 
     * @param agentId 代理ID
     * @param level 等级 (1=标清, 2=高清, 3=超清, 4=4K)
     * @param codeType 码类型 (1=普通激活码, 2=升级码, 3=日试用码)
     * @return 激活码
     */
    public String generateCode(Long agentId, Integer level, Integer codeType) {
        // 生成10位随机字符
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append(CODE_CHARS.charAt(secureRandom.nextInt(CODE_CHARS.length())));
        }
        
        // 添加码类型标识 (N=普通, U=升级, D=日试用)
        String typeCode = getTypeCode(codeType);
        
        // 添加等级标识 (SD=标清, HD=高清, FH=超清, K4=4K)
        String levelCode = getLevelCode(level);
        
        // 计算校验位
        String checksum = calculateChecksum(sb.toString() + typeCode + levelCode);
        
        // 组合: 随机10位 + 类型1位 + 等级2位 + 校验3位 = 16位
        String rawCode = sb.toString() + typeCode + levelCode + checksum;
        
        // 格式化为 XXXX-XXXX-XXXX-XXXX
        return formatCode(rawCode);
    }
    
    /**
     * 获取码类型标识
     */
    private String getTypeCode(Integer codeType) {
        switch (codeType) {
            case 2: return "U";  // Upgrade 升级码
            case 3: return "D";  // Daily 日试用码
            case 4: return "O";  // Otg   OTG开通码（§57.4）
            case 5: return "S";  // Srt   SRT码（开通 SRT全码，srtapp）
            case 6: return "T";  // oTg upgrade  OTG升级码
            default: return "N"; // Normal 普通激活码
        }
    }
    
    /**
     * 获取等级标识
     */
    private String getLevelCode(Integer level) {
        switch (level) {
            case 1: return "SD";  // Standard Definition 标清
            case 2: return "HD";  // High Definition 高清
            case 3: return "FH";  // Full HD 超清
            case 4: return "K4";  // 4K
            case 5: return "U5";  // 第 5 级（超超高帧）
            default: return "SD";
        }
    }
    
    /**
     * 生成HMAC签名
     * 用于存储在数据库中验证激活码真实性
     */
    public String generateSignature(String code, Long agentId, Integer level) {
        return generateSignature(code, agentId, level, 1);
    }
    
    /**
     * 生成HMAC签名（支持码类型）
     */
    public String generateSignature(String code, Long agentId, Integer level, Integer codeType) {
        try {
            String data = code + "|" + agentId + "|" + level + "|" + codeType;
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(masterSecret.getBytes(), "HmacSHA256");
            mac.init(secretKey);
            byte[] hash = mac.doFinal(data.getBytes());
            return Base64.getEncoder().encodeToString(hash).substring(0, 32);
        } catch (Exception e) {
            throw new RuntimeException("生成签名失败", e);
        }
    }
    
    /**
     * 验证签名
     */
    public boolean verifySignature(String code, Long agentId, Integer level, String signature) {
        return verifySignature(code, agentId, level, 1, signature);
    }
    
    /**
     * 验证签名（支持码类型）
     */
    public boolean verifySignature(String code, Long agentId, Integer level, Integer codeType, String signature) {
        String expectedSignature = generateSignature(code, agentId, level, codeType);
        return expectedSignature.equals(signature);
    }
    
    /**
     * 计算校验位 (3位)
     */
    private String calculateChecksum(String data) {
        int sum = 0;
        for (char c : data.toCharArray()) {
            sum += c;
        }
        int checkValue = sum % (CODE_CHARS.length() * CODE_CHARS.length() * CODE_CHARS.length());
        return "" + CODE_CHARS.charAt((checkValue / (CODE_CHARS.length() * CODE_CHARS.length())) % CODE_CHARS.length())
                  + CODE_CHARS.charAt((checkValue / CODE_CHARS.length()) % CODE_CHARS.length()) 
                  + CODE_CHARS.charAt(checkValue % CODE_CHARS.length());
    }
    
    /**
     * 格式化激活码为 XXXX-XXXX-XXXX-XXXX
     */
    private String formatCode(String rawCode) {
        if (rawCode.length() != 16) {
            throw new IllegalArgumentException("激活码长度必须为16位");
        }
        return rawCode.substring(0, 4) + "-" + 
               rawCode.substring(4, 8) + "-" + 
               rawCode.substring(8, 12) + "-" + 
               rawCode.substring(12, 16);
    }
    
    /**
     * 去除格式化（移除横杠）
     */
    public String unformatCode(String formattedCode) {
        return formattedCode.replace("-", "").toUpperCase();
    }
    
    /**
     * 从激活码中提取等级
     * @return 1=标清, 2=高清, 3=超清, 4=4K, null=无效
     */
    public Integer extractLevel(String code) {
        String rawCode = unformatCode(code);
        if (rawCode.length() != 16) return null;
        
        // 新格式: 等级在11-12位
        String levelCode = rawCode.substring(11, 13);
        switch (levelCode) {
            case "SD": return 1;
            case "HD": return 2;
            case "FH": return 3;
            case "K4": return 4;
            case "U5": return 5;
        }
        
        // 兼容旧格式 (SL/GL 在 12-14位)
        String oldLevelCode = rawCode.substring(12, 14);
        if ("SL".equals(oldLevelCode)) return 2;  // 旧高清 -> 新高清
        if ("GL".equals(oldLevelCode)) return 4;  // 旧4K -> 新4K
        
        return null;
    }
    
    /**
     * 从激活码中提取码类型
     * @return 1=普通, 2=升级, 3=日试用, null=无效
     */
    public Integer extractCodeType(String code) {
        String rawCode = unformatCode(code);
        if (rawCode.length() != 16) return 1;  // 默认普通
        
        // 类型标识在第10位
        char typeChar = rawCode.charAt(10);
        switch (typeChar) {
            case 'N': return 1;  // 普通激活码
            case 'U': return 2;  // 升级码
            case 'D': return 3;  // 日试用码
        }
        
        return 1;  // 默认普通（兼容旧格式）
    }
    
    /**
     * 基本格式验证
     */
    public boolean isValidFormat(String code) {
        String rawCode = unformatCode(code);
        if (rawCode.length() != 16) return false;
        
        // 检查字符是否都在允许范围内
        for (char c : rawCode.toCharArray()) {
            if (CODE_CHARS.indexOf(c) < 0) return false;
        }
        
        // 检查等级标识（新格式）
        String levelCode = rawCode.substring(11, 13);
        boolean validNewLevel = "SD".equals(levelCode) || "HD".equals(levelCode) 
                             || "FH".equals(levelCode) || "K4".equals(levelCode) || "U5".equals(levelCode);
        
        // 兼容旧格式
        String oldLevelCode = rawCode.substring(12, 14);
        boolean validOldLevel = "SL".equals(oldLevelCode) || "GL".equals(oldLevelCode);
        
        return validNewLevel || validOldLevel;
    }
    
    /**
     * 获取等级名称
     */
    public static String getLevelName(Integer level) {
        if (level == null) return "未知";
        // 1=高清 2=超清 3=超高清 4=超高帧 5=超超高帧（第 5 级名字总后台可改）
        return LevelNames.name(level);
    }
    
    /**
     * 获取码类型名称
     */
    public static String getCodeTypeName(Integer codeType) {
        if (codeType == null) return "普通激活码";
        switch (codeType) {
            case 1: return "普通激活码";
            case 2: return "升级码";
            case 3: return "日试用码";
            case 4: return "OTG码";
            case 5: return "SRT码";
            case 6: return "OTG升级码";
            default: return "未知";
        }
    }
}

