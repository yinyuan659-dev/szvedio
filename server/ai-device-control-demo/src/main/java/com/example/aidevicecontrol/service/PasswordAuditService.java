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
 * ⭐ 第五十章：密码变更审计日志。
 *
 * 背景：用户报「iOS 账号的密码/绑定码不知道被什么东西改了，后台 Vue 显示的还是旧值，
 * 照着填就提示密码不对」。问题不在某一条改密接口本身，而在于**没人知道是谁改的**——
 * 能改到 User.password / secondaryPassword 的路径有六七条（本人改密、PC 端改设备密码、
 * 密保重置、管理员重置、代理重置、子进程账号自愈校准），出了事无从追溯。
 *
 * 所以照 §44「PC登录日志」的成熟做法，给所有改密路径挂一条统一审计日志：
 * 什么时间、谁、通过哪个接口、把哪个账号的哪种密码、从什么改成了什么。
 * **只加日志，不改任何判定逻辑。**
 *
 * 存储结构: {uploadPath}/pwdaudit/{yyyy-MM-dd}/password-audit.log （追加写）
 * 开关存 system_config: password.audit.log.enabled（默认 true）
 *
 * ⚠️ 日志含明文密码，排查完请在总后台关掉开关并删除历史文件。
 */
@Service
public class PasswordAuditService {

    public static final String PASSWORD_AUDIT_ENABLED = "password.audit.log.enabled";

    private static final String LOG_FILE_NAME = "password-audit.log";
    private static final String SUB_DIR = "pwdaudit";

    /** 单个日志文件上限 50MB，超过后停止追加（防磁盘打爆）。 */
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Autowired
    private SystemConfigService systemConfigService;

    public boolean isEnabled() {
        return systemConfigService.getBoolean(PASSWORD_AUDIT_ENABLED, true);
    }

    public void setEnabled(boolean enabled) {
        systemConfigService.setBoolean(PASSWORD_AUDIT_ENABLED, enabled,
                "密码变更审计日志开关：记录谁在什么时候、通过哪个接口改了哪个账号的密码/绑定码");
    }

    /**
     * 记一条密码变更。任何异常都吞掉——审计失败绝不能影响改密主流程。
     *
     * @param targetUsername 被改的账号
     * @param field          改的是什么（"登录密码" / "绑定码(二级密码)" / "登录密码+绑定码"）
     * @param via            触发接口/来源，写清楚路径，方便直接定位代码
     * @param operator       操作者（PC 控制端账号 / 管理员 / 代理 / 本人 / 系统自愈）
     * @param oldPlain       旧明文（可能为 null）
     * @param newPlain       新明文
     */
    public void append(String targetUsername, String field, String via,
                       String operator, String oldPlain, String newPlain) {
        appendWithContext(targetUsername, field, via, operator, oldPlain, newPlain, null, null);
    }

    /** 带 IP / User-Agent 的版本（HTTP 入口能拿到时用这个，追溯更准）。 */
    public void appendWithContext(String targetUsername, String field, String via,
                                  String operator, String oldPlain, String newPlain,
                                  String ip, String userAgent) {
        try {
            if (!isEnabled()) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("========== ").append(now()).append(" ==========\n");
            sb.append("  被改账号   = [").append(nvl(targetUsername)).append("]\n");
            sb.append("  改动内容   = ").append(nvl(field)).append("\n");
            sb.append("  触发来源   = ").append(nvl(via)).append("\n");
            sb.append("  操作者     = [").append(nvl(operator)).append("]\n");
            if (ip != null || userAgent != null) {
                sb.append("  IP/UA      = ").append(nvl(ip)).append(" | ").append(nvl(userAgent)).append("\n");
            }
            sb.append("  旧值(明文) = [").append(nvl(oldPlain)).append("]\n");
            sb.append("  新值(明文) = [").append(nvl(newPlain)).append("]\n");
            writeLine(sb.toString());
        } catch (Exception ignored) {
            // 审计失败不影响主流程
        }
    }

    private void writeLine(String content) throws IOException {
        String dateStr = LocalDate.now().format(DATE_FMT);
        Path dir = Paths.get(uploadPath, SUB_DIR, dateStr);
        Files.createDirectories(dir);
        Path file = dir.resolve(LOG_FILE_NAME);

        if (Files.exists(file) && Files.size(file) >= MAX_FILE_BYTES) {
            return;
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    public String now() {
        return LocalDateTime.now().format(TS_FMT);
    }

    private String nvl(String s) {
        return (s == null || s.isEmpty()) ? "null" : s;
    }

    /** 列出有日志的日期（倒序）。 */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, SUB_DIR);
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

    /** 列出某日期下的日志文件概要。 */
    public List<Map<String, Object>> listFiles(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, SUB_DIR, sanitize(date));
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
        if (!LOG_FILE_NAME.equals(fileName)) {
            return null;
        }
        Path file = Paths.get(uploadPath, SUB_DIR, sanitize(date), LOG_FILE_NAME);
        return Files.isRegularFile(file) ? file : null;
    }

    /** 删除某日期的全部审计日志。 */
    public void delete(String date) throws IOException {
        Path target = Paths.get(uploadPath, SUB_DIR, sanitize(date));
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

    private String sanitize(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
