package com.example.aidevicecontrol.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * §93 手动日志文件上传/下载服务
 *
 * 场景：客户排查问题时把 phoenix_log.txt 等日志「微信传文件」→ 改为打开上传页
 * （/logupload.html，免登录）直接传到服务器，总后台「日志文件」页面统一浏览/下载/删除。
 *
 * 存储结构: {uploadPath}/logfiles/{yyyy-MM-dd}/{HHmmss}_{rand}.{ext}
 *          同名 + ".meta" 的 JSON 侧车文件记录 原始文件名/备注/来源IP/大小/时间
 *          （原始文件名可能含中文，不能直接当磁盘文件名，统一用生成名+meta 保真）
 */
@Service
public class LogFileService {

    /** 允许上传的扩展名（含常见压缩格式，客户大日志建议压缩后传） */
    private static final Set<String> ALLOWED_EXTS = Set.of(
            "txt", "log", "zip", "rar", "7z", "gz", "json", "xml");

    /** 单文件上限 200MB（multipart 全局上限一致，双保险） */
    private static final long MAX_FILE_BYTES = 200L * 1024 * 1024;

    /** 单日文件数上限（上传接口免登录，防恶意刷盘） */
    private static final int MAX_FILES_PER_DAY = 300;

    /** 备注长度上限 */
    private static final int MAX_NOTE_LEN = 500;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 保存一个上传的日志文件
     *
     * @param file 上传文件
     * @param note 备注（客户名/联系方式/问题描述，可空）
     * @param ip   来源 IP
     * @return 保存结果（storedName / originalName / size / date）
     */
    public Map<String, Object> save(MultipartFile file, String note, String ip) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件为空");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("文件超过 200MB 上限，请压缩后上传");
        }
        String originalName = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        // 只取文件名部分（防止浏览器带路径），再取扩展名做白名单校验
        originalName = Paths.get(originalName).getFileName().toString();
        String ext = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0 && dot < originalName.length() - 1) {
            ext = originalName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        if (!ALLOWED_EXTS.contains(ext)) {
            throw new IllegalArgumentException("只允许上传 " + String.join("/", ALLOWED_EXTS) + " 文件");
        }
        if (note != null && note.length() > MAX_NOTE_LEN) {
            note = note.substring(0, MAX_NOTE_LEN);
        }

        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        Path dir = Paths.get(uploadPath, "logfiles", dateStr);
        Files.createDirectories(dir);

        // 免登录接口：限制单日文件数，防刷
        try (Stream<Path> s = Files.list(dir)) {
            long count = s.filter(p -> !p.getFileName().toString().endsWith(".meta")).count();
            if (count >= MAX_FILES_PER_DAY) {
                throw new IllegalArgumentException("今日上传数已达上限，请联系管理员");
            }
        }

        // 生成磁盘安全的存储名：HHmmss_随机4位.ext
        String storedName = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"))
                + "_" + String.format("%04d", ThreadLocalRandom.current().nextInt(10000))
                + "." + ext;
        Path target = dir.resolve(storedName);
        try (var in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }

        // 侧车 meta（JSON）
        Map<String, Object> meta = new HashMap<>();
        meta.put("originalName", originalName);
        meta.put("note", note == null ? "" : note);
        meta.put("ip", ip == null ? "" : ip);
        meta.put("size", Files.size(target));
        meta.put("uploadedAt", System.currentTimeMillis());
        Files.writeString(dir.resolve(storedName + ".meta"),
                objectMapper.writeValueAsString(meta), StandardCharsets.UTF_8);

        Map<String, Object> result = new HashMap<>();
        result.put("storedName", storedName);
        result.put("originalName", originalName);
        result.put("size", Files.size(target));
        result.put("date", dateStr);
        return result;
    }

    /** 列出有文件的日期（倒序） */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, "logfiles");
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(root)) {
            return s.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .sorted(Comparator.reverseOrder())
                    .toList();
        }
    }

    /** 列出某日期下所有文件（按上传时间倒序），meta 缺失时以文件属性兜底 */
    public List<Map<String, Object>> listFiles(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, "logfiles", sanitize(date));
        List<Map<String, Object>> result = new ArrayList<>();
        if (!Files.isDirectory(dayDir)) {
            return result;
        }
        try (Stream<Path> fs = Files.list(dayDir)) {
            for (Path f : fs.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().endsWith(".meta"))
                    .sorted(Comparator.comparing(Path::getFileName).reversed()).toList()) {
                Map<String, Object> item = new HashMap<>();
                String storedName = f.getFileName().toString();
                item.put("name", storedName);
                item.put("size", Files.size(f));
                item.put("uploadedAt", Files.getLastModifiedTime(f).toMillis());
                item.put("originalName", storedName);
                item.put("note", "");
                item.put("ip", "");
                Path metaFile = dayDir.resolve(storedName + ".meta");
                if (Files.isRegularFile(metaFile)) {
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> meta = objectMapper.readValue(
                                Files.readString(metaFile, StandardCharsets.UTF_8), Map.class);
                        if (meta.get("originalName") != null) item.put("originalName", meta.get("originalName"));
                        if (meta.get("note") != null) item.put("note", meta.get("note"));
                        if (meta.get("ip") != null) item.put("ip", meta.get("ip"));
                        if (meta.get("uploadedAt") != null) item.put("uploadedAt", meta.get("uploadedAt"));
                    } catch (Exception ignored) {
                        // meta 损坏时用兜底值
                    }
                }
                result.add(item);
            }
        }
        return result;
    }

    /** 解析待下载文件（带路径穿越防护），不存在返回 null */
    public Path resolveFile(String date, String storedName) {
        String safeDate = sanitize(date);
        String safeName = sanitize(storedName);
        if (safeName.isEmpty() || safeName.endsWith(".meta")) {
            return null;
        }
        Path file = Paths.get(uploadPath, "logfiles", safeDate, safeName);
        return Files.isRegularFile(file) ? file : null;
    }

    /** 读取某文件的原始文件名（下载时用），meta 缺失回退存储名 */
    public String originalNameOf(String date, String storedName) {
        Path metaFile = Paths.get(uploadPath, "logfiles", sanitize(date), sanitize(storedName) + ".meta");
        if (Files.isRegularFile(metaFile)) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = objectMapper.readValue(
                        Files.readString(metaFile, StandardCharsets.UTF_8), Map.class);
                Object n = meta.get("originalName");
                if (n != null && !String.valueOf(n).isEmpty()) {
                    return String.valueOf(n);
                }
            } catch (Exception ignored) {
            }
        }
        return storedName;
    }

    /** 删除单个文件（连同 meta）；storedName 为空时删除整天 */
    public void delete(String date, String storedName) throws IOException {
        String safeDate = sanitize(date);
        if (storedName == null || storedName.isEmpty()) {
            Path dayDir = Paths.get(uploadPath, "logfiles", safeDate);
            if (!Files.exists(dayDir)) {
                return;
            }
            try (Stream<Path> walk = Files.walk(dayDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.delete(p);
                    } catch (IOException ignored) {
                    }
                });
            }
            return;
        }
        String safeName = sanitize(storedName);
        Files.deleteIfExists(Paths.get(uploadPath, "logfiles", safeDate, safeName));
        Files.deleteIfExists(Paths.get(uploadPath, "logfiles", safeDate, safeName + ".meta"));
    }

    /** 只保留 字母/数字/下划线/连字符/点，防路径穿越（与 P2PLogService 同构） */
    private String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
