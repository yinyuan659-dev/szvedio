package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.service.SecurityService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 访问日志过滤器
 * 记录所有请求的IP、路径、方法等信息
 * 用于安全防护模块的统计分析
 */
@Component
@Order(1) // 最先执行
public class AccessLogFilter extends OncePerRequestFilter {

    @Autowired
    private SecurityService securityService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        
        // 获取真实IP（支持CDN转发）
        String ip = getClientIp(request);
        String path = request.getRequestURI();
        String method = request.getMethod();
        
        // 排除静态资源和健康检查
        if (!shouldSkip(path)) {
            try {
                // 检查是否在黑名单中
                if (securityService.isIpBlocked(ip)) {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"IP已被封禁\",\"code\":403}");
                    return;
                }
                
                // 记录访问日志
                securityService.recordAccess(ip, path, method);
            } catch (Exception e) {
                // 记录日志失败不影响正常请求
                System.err.println("记录访问日志失败: " + e.getMessage());
            }
        }
        
        filterChain.doFilter(request, response);
    }
    
    /**
     * 获取客户端真实IP
     * 支持CDN/Nginx代理
     */
    private String getClientIp(HttpServletRequest request) {
        // 和登录限制同一套取法（nginx / CDN 追加的最后一段，否则 TCP 来源）。
        // 原来取 X-Forwarded-For 第一段：被封的 IP 改个头就绕过，还能冒充别人的 IP 刷请求让自动封禁把正常用户拉黑（2026-11-04）。
        return loginGuardService.clientIp(request);
    }
    
    /**
     * 是否跳过记录
     */
    private boolean shouldSkip(String path) {
        // 跳过静态资源
        if (path.startsWith("/assets/") || 
            path.startsWith("/static/") ||
            path.endsWith(".js") ||
            path.endsWith(".css") ||
            path.endsWith(".ico") ||
            path.endsWith(".png") ||
            path.endsWith(".jpg") ||
            path.endsWith(".gif") ||
            path.endsWith(".svg") ||
            path.endsWith(".woff") ||
            path.endsWith(".woff2") ||
            path.endsWith(".ttf")) {
            return true;
        }
        
        // 跳过健康检查
        if (path.equals("/health") || path.equals("/actuator/health")) {
            return true;
        }
        
        return false;
    }
}
