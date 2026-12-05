package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.service.SystemConfigService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 免登录上传接口的限频 + 磁盘保护（2026-11-04：这些接口没有次数 / 总量上限，47 磁盘 49G 只剩 17G）。
 * 同一客户端 IP（LoginGuardService.clientIp）10 分钟内超过 upload_guard_<类>_per10min 次回 429；
 * 上传目录剩余空间低于 upload_min_free_mb（缺省 5120）时，除 zjc 上报外一律回 507。0 = 不限。
 */
@Component
public class UploadGuardFilter extends OncePerRequestFilter {

    /** 路径 → 类别、缺省 10 分钟次数 */
    private static final Map<String, Object[]> PATHS = new LinkedHashMap<>();
    static {
        PATHS.put("/api/p2plog/upload", new Object[]{"clientlog", 300});
        PATHS.put("/api/srtlog/upload", new Object[]{"clientlog", 300});
        PATHS.put("/api/otglog/upload", new Object[]{"clientlog", 300});
        PATHS.put("/api/loginrecord/upload", new Object[]{"loginrecord", 30});
        PATHS.put("/api/logfile/upload", new Object[]{"logfile", 30});
        PATHS.put("/api/chain/upload", new Object[]{"chain", 120});
        PATHS.put("/api/chain/upload/batch", new Object[]{"chain", 120});
        PATHS.put("/api/screenshot/upload", new Object[]{"screenshot", 120});
        PATHS.put("/api/screenshot/clipboard/upload", new Object[]{"screenshot", 120});
        PATHS.put("/api/zjc/report", new Object[]{"zjc", 600});
        PATHS.put("/api/netdiag/upload", new Object[]{"netdiag", 10});
    }

    @Autowired
    private LoginGuardService loginGuardService;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private StringRedisTemplate redis;

    @Value("${file.upload.path:/app/uploads}")
    private String uploadPath;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equalsIgnoreCase(request.getMethod()) || !PATHS.containsKey(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Object[] spec = PATHS.get(request.getRequestURI());
        String kind = (String) spec[0];
        try {
            if (!"zjc".equals(kind)) {
                long minFreeMb = systemConfigService.getLong("upload_min_free_mb", 5120);
                long freeMb = new File(uploadPath).getUsableSpace() / (1024 * 1024);
                if (minFreeMb > 0 && freeMb > 0 && freeMb < minFreeMb) {
                    reject(response, 507, "服务器存储空间不足，暂停接收上传");
                    return;
                }
            }
            int limit = systemConfigService.getInt("upload_guard_" + kind + "_per10min", (Integer) spec[1]);
            if (limit > 0) {
                String ip = loginGuardService.clientIp(request);
                String key = "upload:guard:" + kind + ":" + ip;
                Long n = redis.opsForValue().increment(key);
                if (n != null && n == 1L) {
                    redis.expire(key, 10, TimeUnit.MINUTES);
                }
                if (n != null && n > limit) {
                    if (n == limit + 1L) {
                        System.out.println("⛔ [上传限制] " + kind + " ip=" + ip + " 10 分钟超过 " + limit + " 次");
                    }
                    reject(response, 429, "上传太频繁，请稍后再试");
                    return;
                }
            }
        } catch (Exception e) {
            // 限频本身出错不挡正常上传
            System.err.println("[上传限制] 检查出错(放行): " + e.getMessage());
        }
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response, int status, String msg) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"success\":false,\"error\":\"" + msg + "\"}");
    }
}
