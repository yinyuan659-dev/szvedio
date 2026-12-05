package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.TokenRevocationService tokenRevocationService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String requestURI = request.getRequestURI();
        String method = request.getMethod();
        
        // 调试日志
        System.out.println("🔍 JwtFilter: " + method + " " + requestURI);

        String authHeader = request.getHeader("Authorization");
        String token = null;
        String username = null;

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7);
            try {
                username = jwtUtil.getUsernameFromToken(token);
                System.out.println("🔍 JwtFilter: Token解析成功, username=" + username);
            } catch (Exception e) {
                System.out.println("🔍 JwtFilter: Token解析失败: " + e.getMessage());
                // Token无效
            }
        } else {
            System.out.println("🔍 JwtFilter: 无Authorization头或格式错误");
        }

        if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            boolean isValid = jwtUtil.validateToken(token);
            boolean isExpired = jwtUtil.isTokenExpired(token);
            System.out.println("🔍 JwtFilter: Token有效=" + isValid + ", 过期=" + isExpired);
            
            if (isValid && !isExpired) {
                // userType（ADMIN / AGENT / 各类用户）作为权限，SecurityConfig 据此限制 /api/admin/**、/api/agent/**
                List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                String userType = jwtUtil.getUserTypeFromToken(token);
                String reject = tokenRevocationService.rejectReason(username, userType, token);
                if (reject != null) {
                    System.out.println("⛔ JwtFilter: 拒绝 token user=" + username + "：" + reject);
                    // 登录 / 注册接口照常走（客户端可能带着旧 token 去重新登录），其余一律 401（含 /api/binding/** 这类自己解析 token 的免登录接口）
                    if (!requestURI.startsWith("/api/auth/login") && !requestURI.startsWith("/api/auth/register")
                            && !requestURI.startsWith("/api/auth/captcha") && !requestURI.startsWith("/api/auth/hw-challenge")) {
                        response.setStatus(401);
                        response.setContentType("application/json;charset=UTF-8");
                        response.getWriter().write("{\"error\":\"" + reject + "\",\"code\":1401}");
                        return;
                    }
                    filterChain.doFilter(request, response);
                    return;
                }
                if (userType != null) {
                    authorities.add(new SimpleGrantedAuthority(userType));
                }
                UsernamePasswordAuthenticationToken authToken =
                        new UsernamePasswordAuthenticationToken(username, null, authorities);
                authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authToken);
                System.out.println("🔍 JwtFilter: 认证设置成功");
            }
        }

        filterChain.doFilter(request, response);
        System.out.println("🔍 JwtFilter: 请求处理完成, 响应状态=" + response.getStatus());
    }
}
