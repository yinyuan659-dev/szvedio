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
import java.util.Set;
import java.util.stream.Stream;

/**
 * P2P 诊断日志服务
 *
 * 各端（Android-p2p / ios-p2p / pc-gstream-p2p / pc-web-p2p / zj-p2p）在「P2P日志开关」
 * 打开时把本地 P2P 诊断日志批量上报到后端，按 日期/推流ID/前缀 分流落盘，
 * 总后台可按推流ID浏览并下载，用于卡顿等问题的离线定位。
 *
 * 存储结构: {uploadPath}/p2plog/{yyyy-MM-dd}/{streamId}/{prefix}.log （追加写）
 * 开关存 system_config: p2p.log.enabled（默认 false）
 */
@Service
public class P2PLogService {

    /** P2P 日志上报总开关（system_config key） */
    public static final String P2P_LOG_ENABLED = "p2p.log.enabled";

    /** 允许的日志前缀白名单（同时用作文件名，防注入）。-h265 后缀 = H265 会话日志（与 H264 分文件，便于分开下载分析卡顿） */
    private static final Set<String> ALLOWED_PREFIXES = Set.of(
            "Android-p2p", "ios-p2p", "pc-gstream-p2p", "pc-web-p2p", "zj-p2p",
            "Android-p2p-h265", "ios-p2p-h265", "pc-gstream-p2p-h265", "pc-web-p2p-h265",
            "pc-gstream-srt");   // §134 PC SRT直拉（MediaMTX）每秒统计/重连事件

    /** 单条上报内容上限 512KB，防止恶意/异常超大包 */
    private static final int MAX_CONTENT_BYTES = 512 * 1024;

    /** 单个日志文件上限 50MB，超过后停止追加（防磁盘打爆） */
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Autowired
    private SystemConfigService systemConfigService;

    /** 上报开关是否打开 */
    public boolean isEnabled() {
        return systemConfigService.getBoolean(P2P_LOG_ENABLED, false);
    }

    /** 设置上报开关 */
    public void setEnabled(boolean enabled) {
        systemConfigService.setBoolean(P2P_LOG_ENABLED, enabled,
                "P2P诊断日志上报开关：打开后各端(Android/iOS/PC/中继)把P2P日志上报到服务器");
    }

    /**
     * 追加一批日志
     *
     * @param prefix   端前缀（白名单内）
     * @param streamId 推流ID（streamKey），按它分流
     * @param content  日志文本（客户端已带时间戳的多行文本）
     * @return 实际写入字节数；-1 表示被拒绝
     */
    public long append(String prefix, String streamId, String content) throws IOException {
        if (prefix == null || !ALLOWED_PREFIXES.contains(prefix)) {
            throw new IllegalArgumentException("非法日志前缀: " + prefix);
        }
        String safeStreamId = streamId == null || streamId.isEmpty() ? "unknown" : streamId;
        if (!com.example.aidevicecontrol.util.LogStreamIds.isValid(safeStreamId)) {
            throw new IllegalArgumentException("非法流名");
        }
        if (content == null || content.isEmpty()) {
            return 0;
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_CONTENT_BYTES) {
            throw new IllegalArgumentException("单次上报内容超过512KB上限");
        }

        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        Path dir = Paths.get(uploadPath, "p2plog", dateStr, safeStreamId);
        Files.createDirectories(dir);
        Path file = dir.resolve(prefix + ".log");

        if (Files.exists(file) && Files.size(file) >= MAX_FILE_BYTES) {
            return -1; // 文件已达上限，静默丢弃（客户端无需感知）
        }

        // 每批之间加接收时间分隔行，便于对时间轴
        String header = "\n===== [server-recv " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) +
                "] =====\n";
        Files.write(file, header.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (bytes.length > 0 && bytes[bytes.length - 1] != '\n') {
            Files.write(file, "\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        }
        return bytes.length;
    }

    /** 列出有日志的日期（倒序） */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, "p2plog");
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

    /** 列出某日期下所有推流ID及其文件概要 */
    public List<Map<String, Object>> listStreams(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, "p2plog", sanitize(date));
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
        // 文件名只允许 白名单前缀.log
        String base = fileName != null && fileName.endsWith(".log")
                ? fileName.substring(0, fileName.length() - 4) : "";
        if (!ALLOWED_PREFIXES.contains(base)) {
            return null;
        }
        Path file = Paths.get(uploadPath, "p2plog", safeDate, safeStream, base + ".log");
        return Files.isRegularFile(file) ? file : null;
    }

    /** 删除某日期（或某日期下某推流ID）的日志 */
    public void delete(String date, String streamId) throws IOException {
        Path target = (streamId == null || streamId.isEmpty())
                ? Paths.get(uploadPath, "p2plog", sanitize(date))
                : Paths.get(uploadPath, "p2plog", sanitize(date), sanitize(streamId));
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
