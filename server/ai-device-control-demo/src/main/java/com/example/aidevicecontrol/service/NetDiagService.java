package com.example.aidevicecontrol.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * PC 网络诊断报告（netdiag.exe 上传）：查同行软件把电脑网络搞乱的手法（系统代理指向死端口、hosts、DNS、LSP 等）。
 *
 * 存储: {uploadPath}/netdiag/{yyyy-MM-dd}/{HHmmss}_{rand}.txt，同名 + ".meta" 记账号 / 电脑名 / 摘要 / IP / 时间；
 * 按日期目录由 LogRetentionTask 统一清理。
 */
@Service
public class NetDiagService {

    static final String DIR = "netdiag";
    private static final int MAX_CONTENT_CHARS = 2 * 1024 * 1024;
    private static final int MAX_FILES_PER_DAY = 500;
    private static final int MAX_FIELD_LEN = 100;
    private static final int MAX_SUMMARY_LEN = 2000;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public Map<String, Object> save(String content, String account, String pcName, String summary,
                                    String toolVersion, String ip) throws IOException {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("报告为空");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw new IllegalArgumentException("报告超过 2MB");
        }
        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        Path dir = Paths.get(uploadPath, DIR, dateStr);
        Files.createDirectories(dir);
        try (Stream<Path> s = Files.list(dir)) {
            if (s.filter(p -> !p.getFileName().toString().endsWith(".meta")).count() >= MAX_FILES_PER_DAY) {
                throw new IllegalArgumentException("今日上传数已达上限，请联系管理员");
            }
        }
        String storedName = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"))
                + "_" + String.format("%04d", ThreadLocalRandom.current().nextInt(10000)) + ".txt";
        Path target = dir.resolve(storedName);
        Files.writeString(target, content, StandardCharsets.UTF_8);

        Map<String, Object> meta = new HashMap<>();
        meta.put("account", cut(account, MAX_FIELD_LEN));
        meta.put("pcName", cut(pcName, MAX_FIELD_LEN));
        meta.put("summary", cut(summary, MAX_SUMMARY_LEN));
        meta.put("toolVersion", cut(toolVersion, MAX_FIELD_LEN));
        meta.put("ip", ip == null ? "" : ip);
        meta.put("size", Files.size(target));
        meta.put("uploadedAt", System.currentTimeMillis());
        Files.writeString(dir.resolve(storedName + ".meta"), objectMapper.writeValueAsString(meta), StandardCharsets.UTF_8);

        Map<String, Object> result = new HashMap<>();
        result.put("date", dateStr);
        result.put("name", storedName);
        return result;
    }

    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, DIR);
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(root)) {
            return s.filter(Files::isDirectory).map(p -> p.getFileName().toString())
                    .sorted(Comparator.reverseOrder()).toList();
        }
    }

    public List<Map<String, Object>> list(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, DIR, sanitize(date));
        List<Map<String, Object>> result = new ArrayList<>();
        if (!Files.isDirectory(dayDir)) {
            return result;
        }
        try (Stream<Path> fs = Files.list(dayDir)) {
            for (Path f : fs.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().endsWith(".meta"))
                    .sorted(Comparator.comparing(Path::getFileName).reversed()).toList()) {
                String name = f.getFileName().toString();
                Map<String, Object> item = new HashMap<>();
                item.put("name", name);
                item.put("size", Files.size(f));
                item.put("uploadedAt", Files.getLastModifiedTime(f).toMillis());
                item.put("account", "");
                item.put("pcName", "");
                item.put("summary", "");
                item.put("toolVersion", "");
                item.put("ip", "");
                Path metaFile = dayDir.resolve(name + ".meta");
                if (Files.isRegularFile(metaFile)) {
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> meta = objectMapper.readValue(
                                Files.readString(metaFile, StandardCharsets.UTF_8), Map.class);
                        for (String k : List.of("account", "pcName", "summary", "toolVersion", "ip", "uploadedAt")) {
                            if (meta.get(k) != null) item.put(k, meta.get(k));
                        }
                    } catch (Exception ignored) {
                    }
                }
                result.add(item);
            }
        }
        return result;
    }

    /** 不存在返回 null（带路径穿越防护） */
    public Path resolveFile(String date, String name) {
        String safeName = sanitize(name);
        if (safeName.isEmpty() || safeName.endsWith(".meta")) {
            return null;
        }
        Path file = Paths.get(uploadPath, DIR, sanitize(date), safeName);
        return Files.isRegularFile(file) ? file : null;
    }

    public void delete(String date, String name) throws IOException {
        String safeDate = sanitize(date);
        if (safeDate.isEmpty()) {
            return;
        }
        if (name == null || name.isEmpty()) {
            Path dayDir = Paths.get(uploadPath, DIR, safeDate);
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
        String safeName = sanitize(name);
        Files.deleteIfExists(Paths.get(uploadPath, DIR, safeDate, safeName));
        Files.deleteIfExists(Paths.get(uploadPath, DIR, safeDate, safeName + ".meta"));
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
