package com.example.aidevicecontrol.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 同一个二级代理名下的写操作排队执行。
 * 后台激活 / 升级 / 移机扣配额是「读余额 → 减 1 → 整行存回」，没加行锁；以前一个代理基本只有一个人在操作，
 * 有了子帐户后几个人会同时扣同一份配额，并发时会少扣。子帐户的登录身份也是所属二级代理，所以按登录身份加锁就够了。
 * 普通 @Component 过滤器排在 Spring Security 之后，这时已经验完权限；事务在 Controller 里开始和提交，都在锁内。
 */
@Component
public class AgentWriteLockFilter extends OncePerRequestFilter {

    private static final long WAIT_SECONDS = 15;

    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "GET".equalsIgnoreCase(request.getMethod())
                || !request.getRequestURI().startsWith("/api/agent/")
                || request.getRequestURI().endsWith("/login");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getPrincipal() == null) {
            chain.doFilter(request, response);
            return;
        }
        ReentrantLock lock = locks.computeIfAbsent(String.valueOf(auth.getPrincipal()), k -> new ReentrantLock(true));
        boolean got = false;
        try {
            got = lock.tryLock(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!got) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"有其他操作正在处理，请稍后再试\"}");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            lock.unlock();
        }
    }
}
