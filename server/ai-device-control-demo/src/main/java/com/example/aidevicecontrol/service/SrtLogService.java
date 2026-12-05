package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.RandomAccessFile;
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
 * §143 SRT直推诊断日志服务 —— 与 OtgLogService 同构。
 *
 * 总后台「SRT管理 → SRT日志」开关打开后：
 *   - Android（SRT直推推流端）把 srtdirect 引擎日志（采集/编码/SRT 发送/峰值控制/曝光/重连）上报，前缀 Android-srt
 *   - PC（SRT直拉播放端）把 srt_diag 日志（每秒 stat / e2e 端到端延迟 / 重连 / 首帧）上报，前缀 pc-srt
 * 两端按同一个推流ID分到同一目录，下载后两份对着时间轴看即可。
 *
 * 存储结构: {uploadPath}/srtlog/{yyyy-MM-dd}/{推流ID}/{prefix}.log （追加写）+ account.txt（推流账号）
 * 开关存 system_config: srt.log.enabled（默认 false，与 p2p/otg 日志开关相互独立）
 */
@Service
public class SrtLogService {

    /** SRT 日志上报总开关（system_config key） */
    public static final String SRT_LOG_ENABLED = "srt.log.enabled";

    /** 允许的日志前缀白名单（同时用作文件名，防注入） */
    private static final Set<String> ALLOWED_PREFIXES = Set.of("Android-srt", "iOS-srt", "pc-srt");

    /** 单条上报内容上限 512KB */
    private static final int MAX_CONTENT_BYTES = 512 * 1024;

    /** 单个日志文件上限 50MB，超过后停止追加（防磁盘打爆） */
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    /** 推流账号（手机端上报带的 username），列表显示用 */
    private static final String ACCOUNT_FILE = "account.txt";

    /** 在线查看末尾时最多返回 2MB */
    private static final int MAX_TAIL_BYTES = 2 * 1024 * 1024;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Autowired
    private SystemConfigService systemConfigService;

    public boolean isEnabled() {
        return systemConfigService.getBoolean(SRT_LOG_ENABLED, false);
    }

    public void setEnabled(boolean enabled) {
        systemConfigService.setBoolean(SRT_LOG_ENABLED, enabled,
                "SRT直推诊断日志上报开关：打开后 Android 推流端与 PC 拉流端把 SRT 链路日志上报到服务器");
    }

    /**
     * 追加一批日志
     *
     * @param prefix   端前缀（Android-srt / iOS-srt / pc-srt）
     * @param streamId 推流ID（streamKey），两端同一路流落同一目录
     * @param content  日志文本（客户端已带时间戳的多行文本）
     * @param username 推流账号（可空）：非空时目录名为「账号_推流ID」
     * @return 实际写入字节数；-1 表示文件已达上限被丢弃
     */
    public long append(String prefix, String streamId, String content, String username) throws IOException {
        if (prefix == null || !ALLOWED_PREFIXES.contains(prefix)) {
            throw new IllegalArgumentException("非法日志前缀: " + prefix);
        }
        // 目录 = 推流ID（两端都知道它，保证手机/PC 落同一目录）；账号另存 account.txt，列表里显示
        String safeStreamId = streamId == null || streamId.isEmpty() ? "unknown" : streamId;
        if (!com.example.aidevicecontrol.util.LogStreamIds.isValid(safeStreamId)) {
            throw new IllegalArgumentException("非法流名");
        }
        if (username != null && username.length() > 50) {
            throw new IllegalArgumentException("非法账号");
        }
        if (content == null || content.isEmpty()) {
            return 0;
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_CONTENT_BYTES) {
            throw new IllegalArgumentException("单次上报内容超过512KB上限");
        }

        String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        Path dir = Paths.get(uploadPath, "srtlog", dateStr, safeStreamId);
        Files.createDirectories(dir);
        String safeUser = sanitize(username);
        if (!safeUser.isEmpty() && !"pc-srt".equals(prefix)) {
            Path acc = dir.resolve(ACCOUNT_FILE);
            if (!Files.exists(acc)) {
                Files.write(acc, safeUser.getBytes(StandardCharsets.UTF_8));
            }
        }
        Path file = dir.resolve(prefix + ".log");

        if (Files.exists(file) && Files.size(file) >= MAX_FILE_BYTES) {
            return -1;
        }

        String header = "\n===== [server-recv " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) +
                "] =====\n";
        Files.write(file, header.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (bytes[bytes.length - 1] != '\n') {
            Files.write(file, "\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        }
        return bytes.length;
    }

    /** 列出有日志的日期（倒序） */
    public List<String> listDates() throws IOException {
        Path root = Paths.get(uploadPath, "srtlog");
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

    /** 列出某日期下所有推流目录及其文件概要（按最近修改倒序，最新的流在最上面） */
    public List<Map<String, Object>> listStreams(String date) throws IOException {
        Path dayDir = Paths.get(uploadPath, "srtlog", sanitize(date));
        List<Map<String, Object>> result = new ArrayList<>();
        if (!Files.isDirectory(dayDir)) {
            return result;
        }
        try (Stream<Path> streams = Files.list(dayDir)) {
            for (Path streamDir : streams.filter(Files::isDirectory).toList()) {
                Map<String, Object> item = new HashMap<>();
                item.put("streamId", streamDir.getFileName().toString());
                List<Map<String, Object>> files = new ArrayList<>();
                long total = 0;
                long latest = 0;
                Path acc = streamDir.resolve(ACCOUNT_FILE);
                item.put("account", Files.isRegularFile(acc)
                        ? new String(Files.readAllBytes(acc), StandardCharsets.UTF_8).trim() : "");
                try (Stream<Path> fs = Files.list(streamDir)) {
                    for (Path f : fs.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".log"))
                            .sorted().toList()) {
                        long size = Files.size(f);
                        long mtime = Files.getLastModifiedTime(f).toMillis();
                        total += size;
                        latest = Math.max(latest, mtime);
                        Map<String, Object> fi = new HashMap<>();
                        fi.put("name", f.getFileName().toString());
                        fi.put("size", size);
                        fi.put("modifiedAt", mtime);
                        files.add(fi);
                    }
                }
                item.put("files", files);
                item.put("totalSize", total);
                item.put("modifiedAt", latest);
                result.add(item);
            }
        }
        result.sort((a, b) -> Long.compare((long) b.get("modifiedAt"), (long) a.get("modifiedAt")));
        return result;
    }

    /** 解析待下载文件（带路径穿越防护），不存在返回 null */
    public Path resolveFile(String date, String streamId, String fileName) {
        String safeDate = sanitize(date);
        String safeStream = sanitize(streamId);
        String base = fileName != null && fileName.endsWith(".log")
                ? fileName.substring(0, fileName.length() - 4) : "";
        if (!ALLOWED_PREFIXES.contains(base)) {
            return null;
        }
        Path file = Paths.get(uploadPath, "srtlog", safeDate, safeStream, base + ".log");
        return Files.isRegularFile(file) ? file : null;
    }

    /** 读文件末尾 maxBytes 字节（在线查看用；从下一个换行开始，避免半行/半个汉字） */
    public String tail(Path file, int maxBytes) throws IOException {
        int want = Math.max(1024, Math.min(maxBytes, MAX_TAIL_BYTES));
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long len = raf.length();
            long start = Math.max(0, len - want);
            byte[] buf = new byte[(int) (len - start)];
            raf.seek(start);
            raf.readFully(buf);
            int off = 0;
            if (start > 0) {
                while (off < buf.length && buf[off] != '\n') off++;
                if (off < buf.length) off++;
            }
            return new String(buf, off, buf.length - off, StandardCharsets.UTF_8);
        }
    }

    /** 删除某日期（或某日期下某推流）的日志 */
    public void delete(String date, String streamId) throws IOException {
        Path target = (streamId == null || streamId.isEmpty())
                ? Paths.get(uploadPath, "srtlog", sanitize(date))
                : Paths.get(uploadPath, "srtlog", sanitize(date), sanitize(streamId));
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
