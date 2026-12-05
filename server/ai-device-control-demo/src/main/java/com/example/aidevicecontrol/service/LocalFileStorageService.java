package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 本地文件存储服务
 * 替代 MinIO，使用本地磁盘 + Nginx 提供静态文件访问
 */
@Service
public class LocalFileStorageService {

    // 文件存储根目录
    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    // 访问URL前缀
    @Value("${file.upload.url-prefix:http://47.99.177.3:10003/uploads}")
    private String urlPrefix;

    /**
     * 上传文件
     */
    public String uploadFile(MultipartFile file, String username) {
        try {
            // 验证文件
            validateFile(file);

            // 生成文件名
            String fileName = generateFileName(file.getOriginalFilename(), username);

            // 确保目录存在
            Path avatarDir = Paths.get(uploadPath, "avatars");
            if (!Files.exists(avatarDir)) {
                Files.createDirectories(avatarDir);
            }

            // 保存文件
            Path targetPath = avatarDir.resolve(fileName);
            Files.copy(file.getInputStream(), targetPath, StandardCopyOption.REPLACE_EXISTING);

            System.out.println("✅ 文件上传成功: " + targetPath);

            // 返回访问URL
            return urlPrefix + "/avatars/" + fileName;

        } catch (IOException e) {
            throw new RuntimeException("文件上传失败: " + e.getMessage(), e);
        }
    }

    /**
     * 上传图片到 chain 目录（按日期/设备号分文件夹）
     * 目录结构: /chain/2026-01-27/deviceId/xxx.jpg
     * 
     * 优化：一次性读取文件到内存，减少IO开销
     */
    public String uploadChainImage(MultipartFile file, String deviceId) {
        try {
            // 基础校验
            if (file.isEmpty()) {
                throw new IllegalArgumentException("文件不能为空");
            }
            
            // 检查文件大小（限制为10MB）
            long maxSize = 10 * 1024 * 1024;
            if (file.getSize() > maxSize) {
                throw new IllegalArgumentException("文件大小不能超过10MB");
            }

            // 一次性读取文件内容到内存（避免多次读取流）
            byte[] fileBytes = file.getBytes();
            
            // 验证文件头
            if (!isValidImageHeader(fileBytes)) {
                throw new IllegalArgumentException("文件内容不是有效的图片");
            }

            // 清理设备ID，防止路径穿越
            String safeDeviceId = sanitizeDeviceId(deviceId);
            if (safeDeviceId.isEmpty()) {
                throw new IllegalArgumentException("设备ID不能为空");
            }

            // 获取当前日期
            String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));

            // 生成文件名
            String extension = getExtension(file.getOriginalFilename()).toLowerCase();
            if (!ALLOWED_EXTENSIONS.contains(extension)) {
                extension = ".jpg";
            }
            String fileName = UUID.randomUUID().toString().substring(0, 12) + "_" + System.currentTimeMillis() + extension;

            // 构建目录路径: /chain/日期/设备号/
            Path chainDir = Paths.get(uploadPath, "chain", dateStr, safeDeviceId);
            if (!Files.exists(chainDir)) {
                Files.createDirectories(chainDir);
            }

            // 直接写入字节数组（比 Files.copy 更快）
            Path targetPath = chainDir.resolve(fileName);
            Files.write(targetPath, fileBytes);

            System.out.println("✅ Chain图片上传成功: " + targetPath + " (" + (fileBytes.length / 1024) + "KB)");

            // 返回访问URL
            return urlPrefix + "/chain/" + dateStr + "/" + safeDeviceId + "/" + fileName;

        } catch (IOException e) {
            throw new RuntimeException("文件上传失败: " + e.getMessage(), e);
        }
    }

    /**
     * 清理设备ID，防止路径穿越
     */
    private String sanitizeDeviceId(String deviceId) {
        if (deviceId == null) {
            return "";
        }
        // 只保留字母、数字、下划线、连字符
        return deviceId.replaceAll("[^a-zA-Z0-9_\\-]", "");
    }

    /**
     * 删除文件
     */
    public void deleteFile(String fileUrl) {
        try {
            if (fileUrl == null || !fileUrl.startsWith(urlPrefix)) {
                return;
            }

            // 从URL提取相对路径
            String relativePath = fileUrl.substring(urlPrefix.length());
            Path filePath = Paths.get(uploadPath, relativePath);

            if (Files.exists(filePath)) {
                Files.delete(filePath);
                System.out.println("✅ 文件删除成功: " + filePath);
            }
        } catch (IOException e) {
            System.err.println("❌ 删除文件失败: " + e.getMessage());
        }
    }

    // 允许的图片扩展名白名单
    private static final java.util.Set<String> ALLOWED_EXTENSIONS = java.util.Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".webp"
    );

    // 图片文件魔数（文件头）
    private static final byte[] JPEG_MAGIC = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
    private static final byte[] GIF_MAGIC = new byte[]{0x47, 0x49, 0x46};
    private static final byte[] WEBP_MAGIC = new byte[]{0x52, 0x49, 0x46, 0x46}; // RIFF

    /**
     * 验证文件（安全加固版）
     */
    private void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        // 1. 检查文件大小（限制为10MB）
        long maxSize = 10 * 1024 * 1024;
        if (file.getSize() > maxSize) {
            throw new IllegalArgumentException("文件大小不能超过10MB");
        }

        // 2. 检查扩展名白名单（不信任 Content-Type）
        String originalFilename = file.getOriginalFilename();
        String extension = getExtension(originalFilename).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("只支持 jpg/jpeg/png/gif/webp 图片格式");
        }

        // 3. 检查文件头魔数（真正验证文件内容）
        try {
            byte[] header = new byte[12];
            file.getInputStream().read(header);
            if (!isValidImageHeader(header)) {
                throw new IllegalArgumentException("文件内容不是有效的图片");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("无法读取文件内容");
        }
    }

    /**
     * 检查文件头是否为有效图片
     */
    private boolean isValidImageHeader(byte[] data) {
        if (data == null || data.length < 12) {
            return false;
        }
        // JPEG: FF D8 FF
        if (data[0] == JPEG_MAGIC[0] && data[1] == JPEG_MAGIC[1] && data[2] == JPEG_MAGIC[2]) {
            return true;
        }
        // PNG: 89 50 4E 47
        if (data[0] == PNG_MAGIC[0] && data[1] == PNG_MAGIC[1] && 
            data[2] == PNG_MAGIC[2] && data[3] == PNG_MAGIC[3]) {
            return true;
        }
        // GIF: 47 49 46 (GIF)
        if (data[0] == GIF_MAGIC[0] && data[1] == GIF_MAGIC[1] && data[2] == GIF_MAGIC[2]) {
            return true;
        }
        // WEBP: RIFF....WEBP
        if (data[0] == WEBP_MAGIC[0] && data[1] == WEBP_MAGIC[1] && 
            data[2] == WEBP_MAGIC[2] && data[3] == WEBP_MAGIC[3] &&
            data[8] == 0x57 && data[9] == 0x45 && data[10] == 0x42 && data[11] == 0x50) {
            return true;
        }
        return false;
    }

    /**
     * 获取安全的扩展名
     */
    private String getExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf("."));
    }

    /**
     * 清理用户名，防止路径穿越
     */
    private String sanitizeUsername(String username) {
        if (username == null) {
            return "unknown";
        }
        // 只保留字母、数字、下划线，其他字符全部去除
        return username.replaceAll("[^a-zA-Z0-9_]", "");
    }

    /**
     * 生成文件名（强制使用安全扩展名 + 防路径穿越）
     */
    private String generateFileName(String originalFilename, String username) {
        // 清理用户名，防止路径穿越攻击
        String safeUsername = sanitizeUsername(username);
        if (safeUsername.isEmpty()) {
            safeUsername = "user";
        }
        
        // 获取原始扩展名，转小写
        String extension = getExtension(originalFilename).toLowerCase();
        
        // 再次验证扩展名（双重保险）
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            extension = ".jpg"; // 默认 jpg
        }
        
        // 文件名: 安全用户名_随机UUID.扩展名（纯粹的文件名，无路径）
        return safeUsername + "_" + UUID.randomUUID().toString().substring(0, 8) + extension;
    }
}

