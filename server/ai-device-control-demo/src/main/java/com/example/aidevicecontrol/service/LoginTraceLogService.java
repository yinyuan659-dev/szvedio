package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 登录全量追踪日志（所有 /api/auth/login* 接口，成功/失败都记）。
 *
 * 由 {@link com.example.aidevicecontrol.filter.LoginTraceFilter} 在请求完成后调用，
 * 每次登录写一段多行文本：请求头、请求体（密码打码）、响应状态/响应体、库里该账号的
 * 绑定设备 / 会员 / 最后登录等快照。用于排查「账号与设备不匹配」「登录失败」这类问题。
 *
 * 存储: {uploadPath}/loginlog/login.txt（追加写）
 * 归档: 单文件超过 5MB → 改名为 login.yyyyMMdd_HHmmss.txt，重新开新文件；归档按 log.retention.days 由 LogRetentionTask 删除。
 * 开关: system_config key login.trace.log.enabled（默认 true）
 */
@Service
public class LoginTraceLogService {

    public static final String LOGIN_TRACE_LOG_ENABLED = "login.trace.log.enabled";

    private static final String DIR_NAME = "loginlog";
    private static final String ACTIVE_FILE_NAME = "login.txt";
    private static final String ARCHIVE_PREFIX = "login.";
    private static final String ARCHIVE_SUFFIX = ".txt";
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;

    private static final DateTimeFormatter ARCHIVE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final Object writeLock = new Object();

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Autowired
    private SystemConfigService systemConfigService;

    public boolean isEnabled() {
        return systemConfigService.getBoolean(LOGIN_TRACE_LOG_ENABLED, true);
    }

    public void setEnabled(boolean enabled) {
        systemConfigService.setBoolean(LOGIN_TRACE_LOG_ENABLED, enabled,
                "登录全量追踪日志开关：记录所有 /api/auth/login* 请求的完整参数与结果（5MB 自动归档）");
    }

    public String now() {
        return LocalDateTime.now().format(TS_FMT);
    }

    /**
     * 追加一条记录。超过 5MB 先归档再写。任何异常吞掉，绝不影响登录主流程。
     */
    public void append(String content) {
        if (content == null || content.isEmpty()) {
            return;
        }
        try {
            if (!isEnabled()) {
                return;
            }
            Path dir = Paths.get(uploadPath, DIR_NAME);
            Files.createDirectories(dir);
            Path file = dir.resolve(ACTIVE_FILE_NAME);

            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            synchronized (writeLock) {
                if (Files.exists(file) && Files.size(file) + bytes.length > MAX_FILE_BYTES) {
                    rotate(dir, file);
                }
                Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                if (bytes[bytes.length - 1] != '\n') {
                    Files.write(file, "\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
                }
            }
        } catch (Exception ignored) {
            // 写日志失败不影响登录
        }
    }

    /** login.txt → login.yyyyMMdd_HHmmss.txt；同一秒内多次归档则追加序号。 */
    private void rotate(Path dir, Path active) throws IOException {
        String stamp = LocalDateTime.now().format(ARCHIVE_FMT);
        Path target = dir.resolve(ARCHIVE_PREFIX + stamp + ARCHIVE_SUFFIX);
        int seq = 1;
        while (Files.exists(target)) {
            target = dir.resolve(ARCHIVE_PREFIX + stamp + "_" + (seq++) + ARCHIVE_SUFFIX);
        }
        Files.move(active, target, StandardCopyOption.ATOMIC_MOVE);
    }

    /** 列出目录下所有日志文件（当前 + 归档），按修改时间倒序。 */
    public List<Map<String, Object>> listFiles() throws IOException {
        Path dir = Paths.get(uploadPath, DIR_NAME);
        List<Map<String, Object>> files = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return files;
        }
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> sorted = s.filter(Files::isRegularFile)
                    .sorted(Comparator.comparingLong((Path p) -> {
                        try {
                            return Files.getLastModifiedTime(p).toMillis();
                        } catch (IOException e) {
                            return 0L;
                        }
                    }).reversed())
                    .toList();
            for (Path f : sorted) {
                Map<String, Object> fi = new HashMap<>();
                fi.put("name", f.getFileName().toString());
                fi.put("size", Files.size(f));
                fi.put("modifiedAt", Files.getLastModifiedTime(f).toMillis());
                fi.put("active", ACTIVE_FILE_NAME.equals(f.getFileName().toString()));
                files.add(fi);
            }
        }
        return files;
    }

    /** 解析待下载文件；只允许 login.txt 或 login.*.txt，防路径穿越。 */
    public Path resolveFile(String fileName) {
        String safe = sanitize(fileName);
        if (!safe.equals(fileName) || !isLogFileName(safe)) {
            return null;
        }
        Path file = Paths.get(uploadPath, DIR_NAME, safe);
        return Files.isRegularFile(file) ? file : null;
    }

    /** 删除一个归档文件（不允许删当前正在写的 login.txt）。 */
    public boolean deleteArchive(String fileName) throws IOException {
        if (ACTIVE_FILE_NAME.equals(fileName)) {
            return false;
        }
        Path file = resolveFile(fileName);
        if (file == null) {
            return false;
        }
        Files.delete(file);
        return true;
    }

    private boolean isLogFileName(String name) {
        return ACTIVE_FILE_NAME.equals(name)
                || (name.startsWith(ARCHIVE_PREFIX) && name.endsWith(ARCHIVE_SUFFIX)
                    && name.length() > ARCHIVE_PREFIX.length() + ARCHIVE_SUFFIX.length());
    }

    private String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
