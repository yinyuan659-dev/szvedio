package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.service.AclAuditService;
import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.service.SshGuardService;
import com.example.aidevicecontrol.service.SystemConfigService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 只让 CDN 回源 / 本机 nginx / 节点直连 9999（2026-11-04：直连 9999 伪造 via + X-Forwarded-For 能冒充任意客户端 IP）。
 *
 * 放行：remoteAddr 是内网 / 回环（宿主机 nginx、容器内）；节点 IP（主服务器 + SRS / SRT 节点表 + srs_allowed_ips +
 * mediamtx_allowed_ips + origin_guard_whitelist）；带对 X-Origin-Token（阿里云 CDN 回源请求头，值 = origin_guard_token）。
 * 其余按 acl_mode_origin_direct 记录（缺省）或回 403；按 Host 计数在 Redis acl:audit:origin_host:<yyyyMMdd>。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OriginGuardFilter extends OncePerRequestFilter {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    @Autowired
    private LoginGuardService loginGuardService;

    @Autowired
    private AclAuditService aclAuditService;

    @Autowired
    private SshGuardService sshGuardService;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private StringRedisTemplate redis;

    private volatile Set<String> nodeIps = Set.of();
    private volatile long nodeIpsLoadedAt;

    private Set<String> nodeIps() {
        long now = System.currentTimeMillis();
        if (now - nodeIpsLoadedAt > 60_000) {
            Set<String> s = new HashSet<>();
            try {
                s.addAll(sshGuardService.servers());
            } catch (Exception e) {
                System.err.println("[回源检查] 读节点表失败: " + e.getMessage());
            }
            for (String key : new String[]{"srs_allowed_ips", "mediamtx_allowed_ips", "origin_guard_whitelist"}) {
                for (String ip : systemConfigService.get(key, "").split(",")) {
                    if (!ip.isBlank()) {
                        s.add(ip.trim());
                    }
                }
            }
            nodeIps = s;
            nodeIpsLoadedAt = now;
        }
        return nodeIps;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String remote = request.getRemoteAddr();
        if (LoginGuardService.isPrivate(remote) || loginGuardService.originTokenOk(request) || nodeIps().contains(remote)) {
            chain.doFilter(request, response);
            return;
        }
        String host = String.valueOf(request.getHeader("Host"));
        boolean via = request.getHeader("via") != null;
        try {
            String key = "acl:audit:origin_host:" + LocalDate.now().format(DAY);
            redis.opsForHash().increment(key, host + (via ? " 带via" : " 无via"), 1);
            redis.expire(key, 8, TimeUnit.DAYS);
        } catch (Exception ignored) {
        }
        if (aclAuditService.violation("origin_direct", host + " " + request.getMethod() + " " + request.getRequestURI()
                + " remote=" + remote + (via ? " 带via" : "") + " xff=" + request.getHeader("X-Forwarded-For"))) {
            response.setStatus(403);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":403,\"message\":\"forbidden\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
