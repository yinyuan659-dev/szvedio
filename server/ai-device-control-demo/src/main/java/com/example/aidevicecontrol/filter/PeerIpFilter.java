package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.service.LoginGuardService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 9999 由宿主机 nginx 对外监听、再转给后端容器（不停机部署，2026-11-04）后，后端看到的 remoteAddr 都是内网地址。
 * nginx 9999 入口把 TCP 对端写进 X-Peer-IP；内网来源带了这个头就把 getRemoteAddr() 换成它，
 * 节点白名单 / 回源检查 / 登录限制照旧按真实对端判断。宿主机 nginx 其它转发和容器 nginx 都清空这个头，公网直连带了也不认。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PeerIpFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Peer-IP";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String peer = request.getHeader(HEADER);
        if (peer == null || peer.isBlank() || !LoginGuardService.isPrivate(request.getRemoteAddr())
                || !peer.trim().matches("[0-9A-Fa-f:.]{2,45}")) {
            chain.doFilter(request, response);
            return;
        }
        String ip = peer.trim();
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return ip;
            }

            @Override
            public String getRemoteHost() {
                return ip;
            }
        }, response);
    }
}
