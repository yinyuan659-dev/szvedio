package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Android 登录记录日志服务（§114）—— 仿 {@link OtgLogService}，排查「设备id 在变化」。
 *
 * 与 OTG/P2P 日志的两点差异：
 *  1. 无开关：上传由用户在登录页手动触发，始终接收。
 *  2. 客户端传的是**全量累积快照**，所以每次上传**另写一个带时间戳的新文件**（不 append），避免重复堆叠。
 *
 * 存储结构: {uploadPath}/loginrecord/{yyyy-MM-dd}/{账号_设备id}/Android-login_{HHmmssSSS}.log
 */
@Service
public class LoginLogService {

    /** 允许的日志前缀白名单（同时用作文件名前缀，防注入） */
    private static final Set<String> ALLOWED_PREFIXES = Set.of("Android-login");

    /** 单次上报内容上限 2MB（登录记录是纯文本累积快照，留足余量） */
    private static final int MAX_CONTENT_BYTES = 2 * 1024 * 1024;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    /**
     * 保存一次上传（写新文件）
     *
     * @param prefix   端前缀（白名单内）
     * @param streamId 设备id（按它 + 账号分目录）
     * @param content  日志全文（客户端累积快照）
     * @param username 登录账号（可空）：非空时目录名为「账号_设备id」，总后台一眼看出是谁
     * @return 实际写入字节数
     */
    public long save(String prefix, String streamId, String content, String username) throws IOException {
        if (prefix == null || !ALLOWED_PREFIXES.contains(prefix)) {
            throw new IllegalArgumentException("非法日志前缀: " + prefix);
        }
        String safeStreamId = sanitize(streamId);
        if (safeStreamId.isEmpty()) {
            safeStreamId = "unknown";
        }
        String safeUser = sanitize(username);
        if (!safeUser.isEmpty()) {
            safeStreamId = safeUser + "_" + safeStreamId;
        }
        if (content == null || content.isEmpty()) {
            return 0;
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_CONTENT_BYTES) {
            throw new IllegalArgumentException("单次上报内容超过2MB上限");
        }

        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        Path dir = Paths.get(uploadPath, "loginrecord", dateStr, safeStreamId);
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmssSSS"));
        Path file = dir.resolve(prefix + "_" + stamp + ".log");

        String header = "===== [server-recv " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) +
                "] =====\n";
        Files.write(file, header.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        Files.write(file, bytes, StandardOpenOption.APPEND);
        return bytes.length;
    }

    /** 列出有日志的日期（倒序） */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, "loginrecord");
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

    /** 列出某日期下所有 账号_设备id 及其文件概要 */
    public List<Map<String, Object>> listStreams(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, "loginrecord", sanitize(date));
        List<Map<String, Object>> result = new ArrayList<>();
        if (!Files.isDirectory(dayDir)) {
            return result;
        }
        try (Stream<Path> streams = Files.list(dayDir)) {
            for (Path streamDir : streams.filter(Files::isDirectory).sorted().toList()) {
                Map<String, Object> item = new HashMap<>();
                item.put("streamId", streamDir.getFileName().toString());
                List<Map<String, Object>> files = new ArrayList<>();
                long total = 0;
                try (Stream<Path> fs = Files.list(streamDir)) {
                    for (Path f : fs.filter(Files::isRegularFile).sorted().toList()) {
                        long size = Files.size(f);
                        total += size;
                        Map<String, Object> fi = new HashMap<>();
                        fi.put("name", f.getFileName().toString());
                        fi.put("size", size);
                        fi.put("modifiedAt", Files.getLastModifiedTime(f).toMillis());
                        files.add(fi);
                    }
                }
                item.put("files", files);
                item.put("totalSize", total);
                result.add(item);
            }
        }
        return result;
    }

    /** 解析待下载文件（带路径穿越防护），不存在返回 null */
    public Path resolveFile(String date, String streamId, String fileName) {
        String safeDate = sanitize(date);
        String safeStream = sanitize(streamId);
        String safeName = sanitize(fileName);
        // 文件名必须 白名单前缀开头 且 .log 结尾
        if (!safeName.endsWith(".log")) {
            return null;
        }
        boolean allowed = ALLOWED_PREFIXES.stream().anyMatch(safeName::startsWith);
        if (!allowed) {
            return null;
        }
        Path file = Paths.get(uploadPath, "loginrecord", safeDate, safeStream, safeName);
        return Files.isRegularFile(file) ? file : null;
    }

    /** 删除某日期（或某日期下某 账号_设备id）的日志 */
    public void delete(String date, String streamId) throws IOException {
        Path target = (streamId == null || streamId.isEmpty())
                ? Paths.get(uploadPath, "loginrecord", sanitize(date))
                : Paths.get(uploadPath, "loginrecord", sanitize(date), sanitize(streamId));
        if (!Files.exists(target)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(target)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException ignored) {
                }
            });
        }
    }

    /** 只保留 字母/数字/下划线/连字符/点，防路径穿越 */
    private String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
