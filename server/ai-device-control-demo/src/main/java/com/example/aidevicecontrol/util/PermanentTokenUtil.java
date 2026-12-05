package com.example.aidevicecontrol.util;

import org.springframework.stereotype.Component;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Random;
import java.util.UUID;

@Component
public class PermanentTokenUtil {

    private static final String PREFIX = "VID_";
    private static final Random random = new Random();

    /**
     * 生成32位永久token
     * 格式: VID_(4位) + UUID哈希(28位)
     * 总长度: 32位
     */
    public String generatePermanentToken(String deviceId) {
        try {
            // 1. 前缀 (4位)
            StringBuilder token = new StringBuilder(PREFIX);

            // 2. 生成唯一标识符：设备ID + 当前纳秒时间戳 + 随机UUID
            String uniqueInput = deviceId + System.nanoTime() + UUID.randomUUID().toString();

            // 3. 计算MD5哈希并取前28位
            String hash = getMD5Hash(uniqueInput).substring(0, 28).toUpperCase();
            token.append(hash);

            return token.toString();

        } catch (Exception e) {
            // 如果生成失败，使用备用方案
            return generateFallbackToken(deviceId);
        }
    }

    /**
     * 验证token格式是否正确
     */
    public boolean isValidTokenFormat(String token) {
        if (token == null || token.length() != 32) {
            return false;
        }

        return token.startsWith(PREFIX) &&
                token.matches("^VID_[A-F0-9]{28}$");
    }

    /**
     * 计算字符串的MD5哈希
     */
    private String getMD5Hash(String input) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(input.getBytes());
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * 备用token生成方案
     */
    private String generateFallbackToken(String deviceId) {
        StringBuilder token = new StringBuilder(PREFIX);

        // 使用多重随机源确保唯一性
        String uniqueInput = deviceId + System.nanoTime() + Math.random() + Thread.currentThread().getId();
        int hash = Math.abs(uniqueInput.hashCode());

        // 生成28位十六进制字符串
        String hashStr = String.format("%028X", hash * System.nanoTime()).substring(0, 28);
        token.append(hashStr);

        return token.toString();
    }
}