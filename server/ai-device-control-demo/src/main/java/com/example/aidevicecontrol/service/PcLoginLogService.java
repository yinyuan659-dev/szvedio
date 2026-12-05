package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.stream.Stream;

/**
 * PC 端登录诊断日志服务
 *
 * 专门记录「控制端(PC)登录」/api/auth/login/control 的完整流程，用于排查
 * 「登录密码不正确」等问题：前端传来的账号/密码/PC设备号 + 服务器逐步验证过程 + 最终结果。
 *
 * 与 P2P 日志相互独立：这里日志由服务端在登录时直接写盘（不依赖客户端上报），
 * 按日期分文件，总后台可按日期浏览、下载、删除。
 *
 * 存储结构: {uploadPath}/pclogin/{yyyy-MM-dd}/pc-login.log （追加写）
 * 开关存 system_config: pc.login.log.enabled（默认 true，开箱即用；排查完可关闭）
 */
@Service
public class PcLoginLogService {

    /** PC 登录日志开关（system_config key）。默认开启，保证复现时能立即抓到。 */
    public static final String PC_LOGIN_LOG_ENABLED = "pc.login.log.enabled";

    /** 固定日志文件名（每天一个文件，防注入无需白名单前缀）。 */
    private static final String LOG_FILE_NAME = "pc-login.log";

    /** 单个日志文件上限 50MB，超过后停止追加（防磁盘打爆）。 */
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Autowired
    private SystemConfigService systemConfigService;

    /** 日志开关是否打开（默认 true）。 */
    public boolean isEnabled() {
        return systemConfigService.getBoolean(PC_LOGIN_LOG_ENABLED, true);
    }

    /** 设置日志开关。 */
    public void setEnabled(boolean enabled) {
        systemConfigService.setBoolean(PC_LOGIN_LOG_ENABLED, enabled,
                "PC登录诊断日志开关：打开后服务端把每次PC(控制端)登录的完整验证流程写入日志");
    }

    /**
     * 追加一条 PC 登录流程日志（多行文本，调用方已排好版）。开关关闭时静默忽略。
     * 任何异常都吞掉：日志失败绝不影响登录主流程。
     */
    public void append(String content) {
        if (content == null || content.isEmpty()) {
            return;
        }
        try {
            if (!isEnabled()) {
                return;
            }
            String dateStr = LocalDate.now().format(DATE_FMT);
            Path dir = Paths.get(uploadPath, "pclogin", dateStr);
            Files.createDirectories(dir);
            Path file = dir.resolve(LOG_FILE_NAME);

            if (Files.exists(file) && Files.size(file) >= MAX_FILE_BYTES) {
                return; // 文件已达上限，静默丢弃
            }

            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (bytes.length > 0 && bytes[bytes.length - 1] != '\n') {
                Files.write(file, "\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
            }
        } catch (Exception ignored) {
            // 写日志失败不影响登录
        }
    }

    /** 当前时间戳（供调用方拼装日志用）。 */
    public String now() {
        return LocalDateTime.now().format(TS_FMT);
    }

    /** 列出有日志的日期（倒序）。 */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, "pclogin");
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

    /** 列出某日期下的日志文件概要（通常只有 pc-login.log 一个）。 */
    public List<Map<String, Object>> listFiles(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, "pclogin", sanitize(date));
        List<Map<String, Object>> files = new ArrayList<>();
        if (!Files.isDirectory(dayDir)) {
            return files;
        }
        try (Stream<Path> fs = Files.list(dayDir)) {
            for (Path f : fs.filter(Files::isRegularFile).sorted().toList()) {
                Map<String, Object> fi = new HashMap<>();
                fi.put("name", f.getFileName().toString());
                fi.put("size", Files.size(f));
                fi.put("modifiedAt", Files.getLastModifiedTime(f).toMillis());
                files.add(fi);
            }
        }
        return files;
    }

    /** 解析待下载文件（带路径穿越防护），不存在返回 null。 */
    public Path resolveFile(String date, String fileName) {
        String safeDate = sanitize(date);
        // 只允许固定日志文件名
        if (!LOG_FILE_NAME.equals(fileName)) {
            return null;
        }
        Path file = Paths.get(uploadPath, "pclogin", safeDate, LOG_FILE_NAME);
        return Files.isRegularFile(file) ? file : null;
    }

    /** 删除某日期的全部登录日志。 */
    public void delete(String date) throws IOException {
        Path target = Paths.get(uploadPath, "pclogin", sanitize(date));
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

    /** 只保留 字母/数字/下划线/连字符/点，防路径穿越。 */
    private String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
