package com.example.aidevicecontrol.task;

import com.example.aidevicecontrol.service.SystemConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 上传日志自动清理：只保留最近 N 天（system_config {@code log.retention.days}，默认 3，含今天）。
 * <ul>
 *   <li>按日期分目录的：{uploadPath}/{p2plog|srtlog|otglog|loginrecord|pclogin|logfiles|pwdaudit|netdiag}/{yyyy-MM-dd}/ —— 整个日期目录删除；</li>
 *   <li>loginlog：只删归档 login.*.txt（修改时间超过 N 天），正在写的 login.txt 不动。</li>
 * </ul>
 * chain / screenshots / avatars / zjcstatus 不是日志，不碰。启动 5 分钟后跑一次，之后每小时一次。
 */
@Component
public class LogRetentionTask {

    private static final Logger logger = LoggerFactory.getLogger(LogRetentionTask.class);

    public static final String CFG_RETENTION_DAYS = "log.retention.days";
    public static final int DEFAULT_DAYS = 3;
    public static final int MIN_DAYS = 1;
    public static final int MAX_DAYS = 365;

    static final String[] DATED_DIRS = {"p2plog", "srtlog", "otglog", "loginrecord", "pclogin", "logfiles", "pwdaudit", "netdiag"};
    private static final String LOGIN_TRACE_DIR = "loginlog";
    private static final String LOGIN_TRACE_ACTIVE = "login.txt";
    private static final Pattern DATE_DIR = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    @Autowired
    private SystemConfigService systemConfigService;

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    public int getRetentionDays() {
        int d = systemConfigService.getInt(CFG_RETENTION_DAYS, DEFAULT_DAYS);
        return Math.max(MIN_DAYS, Math.min(MAX_DAYS, d));
    }

    @Scheduled(initialDelay = 5 * 60 * 1000, fixedDelay = 60 * 60 * 1000)
    public void scheduledCleanup() {
        try {
            Map<String, Object> r = cleanup();
            if (((Number) r.get("deletedDirs")).intValue() > 0 || ((Number) r.get("deletedFiles")).intValue() > 0) {
                logger.info("[日志清理] 保留 {} 天：删除日期目录 {} 个、loginlog 归档 {} 个，释放约 {} MB",
                        r.get("days"), r.get("deletedDirs"), r.get("deletedFiles"), r.get("freedMb"));
            }
        } catch (Exception e) {
            logger.error("[日志清理] 失败: {}", e.getMessage(), e);
        }
    }

    /** 立即按当前保留天数清理，返回统计（总后台「立即清理」也调这个） */
    public synchronized Map<String, Object> cleanup() {
        int days = getRetentionDays();
        LocalDate keepFrom = LocalDate.now().minusDays(days - 1L);
        Instant fileCutoff = Instant.now().minus(days, ChronoUnit.DAYS);
        long[] freed = {0};
        int deletedDirs = 0, deletedFiles = 0;
        List<String> removed = new ArrayList<>();

        for (String name : DATED_DIRS) {
            Path root = Paths.get(uploadPath, name);
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) continue;
            try (Stream<Path> s = Files.list(root)) {
                for (Path day : (Iterable<Path>) s::iterator) {
                    String fn = day.getFileName().toString();
                    if (!DATE_DIR.matcher(fn).matches() || !Files.isDirectory(day, LinkOption.NOFOLLOW_LINKS)) continue;
                    LocalDate d;
                    try {
                        d = LocalDate.parse(fn);
                    } catch (DateTimeParseException e) {
                        continue;
                    }
                    if (!d.isBefore(keepFrom)) continue;
                    freed[0] += deleteTree(day);
                    deletedDirs++;
                    removed.add(name + "/" + fn);
                }
            } catch (IOException e) {
                logger.warn("[日志清理] 读目录失败 {}: {}", root, e.getMessage());
            }
        }

        Path loginDir = Paths.get(uploadPath, LOGIN_TRACE_DIR);
        if (Files.isDirectory(loginDir, LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> s = Files.list(loginDir)) {
                for (Path f : (Iterable<Path>) s::iterator) {
                    String fn = f.getFileName().toString();
                    if (LOGIN_TRACE_ACTIVE.equals(fn) || !fn.startsWith("login.") || !fn.endsWith(".txt")
                            || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) continue;
                    try {
                        if (Files.getLastModifiedTime(f).toInstant().isBefore(fileCutoff)) {
                            long size = Files.size(f);
                            Files.delete(f);
                            freed[0] += size;
                            deletedFiles++;
                        }
                    } catch (IOException e) {
                        logger.warn("[日志清理] 删除失败 {}: {}", f, e.getMessage());
                    }
                }
            } catch (IOException e) {
                logger.warn("[日志清理] 读目录失败 {}: {}", loginDir, e.getMessage());
            }
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("days", days);
        r.put("keepFrom", keepFrom.toString());
        r.put("deletedDirs", deletedDirs);
        r.put("deletedFiles", deletedFiles);
        r.put("freedMb", freed[0] / (1024 * 1024));
        r.put("removed", removed);
        return r;
    }

    /** 各日志目录当前占用（MB）和最早日期，给总后台看 */
    public Map<String, Object> usage() {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> names = new ArrayList<>(List.of(DATED_DIRS));
        names.add(LOGIN_TRACE_DIR);
        for (String name : names) {
            Path root = Paths.get(uploadPath, name);
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) continue;
            String oldest = null;
            if (!LOGIN_TRACE_DIR.equals(name)) {
                try (Stream<Path> s = Files.list(root)) {
                    oldest = s.map(p -> p.getFileName().toString())
                            .filter(fn -> DATE_DIR.matcher(fn).matches())
                            .sorted().findFirst().orElse(null);
                } catch (IOException ignored) {
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mb", sizeOf(root) / (1024 * 1024));
            m.put("oldest", oldest);
            out.put(name, m);
        }
        return out;
    }

    private long sizeOf(Path root) {
        long[] total = {0};
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    total[0] += attrs.size();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
        }
        return total[0];
    }

    /** 删除目录树（不跟随符号链接），返回删掉的字节数 */
    private long deleteTree(Path dir) {
        long[] bytes = {0};
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    bytes[0] += attrs.size();
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    logger.warn("[日志清理] 访问失败 {}: {}", file, exc.getMessage());
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                    Files.delete(d);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            logger.warn("[日志清理] 删除失败 {}: {}", dir, e.getMessage());
        }
        return bytes[0];
    }
}
