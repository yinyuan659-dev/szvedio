package com.example.aidevicecontrol.filter;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.service.LoginTraceLogService;
import com.example.aidevicecontrol.service.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 登录全量追踪过滤器：拦截所有 POST /api/auth/login 与 /api/auth/login/** 请求，
 * 请求完成后把「请求头 + 请求体 + 响应状态/响应体 + 库内账号快照」写入
 * uploads/loginlog/login.txt（由 {@link LoginTraceLogService} 负责 5MB 归档）。
 *
 * 只读旁路：不改请求、不改响应、任何异常吞掉，不影响登录主流程。
 */
@Component
@Order(2)
public class LoginTraceFilter extends OncePerRequestFilter {

    private static final String LOGIN_PATH = "/api/auth/login";
    private static final int MAX_BODY_CHARS = 8 * 1024;
    private static final String MASK = "******";

    @Autowired
    private LoginTraceLogService loginTraceLogService;

    @Autowired
    private UserService userService;

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        return !(LOGIN_PATH.equals(uri) || uri.startsWith(LOGIN_PATH + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean enabled;
        try {
            enabled = loginTraceLogService.isEnabled();
        } catch (Exception e) {
            enabled = false;
        }
        if (!enabled) {
            chain.doFilter(request, response);
            return;
        }

        ContentCachingRequestWrapper req = new ContentCachingRequestWrapper(request, 64 * 1024);
        ContentCachingResponseWrapper resp = new ContentCachingResponseWrapper(response);
        long start = System.currentTimeMillis();
        String startTs = loginTraceLogService.now();
        Throwable failure = null;
        try {
            chain.doFilter(req, resp);
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            try {
                write(req, resp, startTs, System.currentTimeMillis() - start, failure);
            } catch (Exception ignored) {
                // 日志失败不影响登录
            }
            resp.copyBodyToResponse();
        }
    }

    private void write(ContentCachingRequestWrapper req, ContentCachingResponseWrapper resp,
                       String startTs, long costMs, Throwable failure) {
        Charset reqCs = charsetOf(req.getCharacterEncoding());
        Charset respCs = charsetOf(resp.getCharacterEncoding());
        String rawReqBody = new String(req.getContentAsByteArray(), reqCs);
        String rawRespBody = new String(resp.getContentAsByteArray(), respCs);

        JsonNode reqJson = parse(rawReqBody);
        JsonNode respJson = parse(rawRespBody);

        String username = text(reqJson, "username");
        String clientDeviceId = firstNonBlank(text(reqJson, "deviceId"), text(reqJson, "hardwareId"),
                text(reqJson, "pcDeviceId"));
        int status = resp.getStatus();
        String result;
        if (failure != null) {
            result = "EXCEPTION " + failure.getClass().getSimpleName() + ": " + failure.getMessage();
        } else if (status >= 200 && status < 300) {
            result = "SUCCESS";
        } else {
            result = "FAIL" + suffix(" code=", text(respJson, "code")) + suffix(" error=", text(respJson, "error"))
                    + suffix(" message=", text(respJson, "message"));
        }

        StringBuilder sb = new StringBuilder(2048);
        sb.append("==================== ").append(startTs).append(" ====================\n");
        sb.append("endpoint   : POST ").append(req.getRequestURI());
        if (req.getQueryString() != null) {
            sb.append('?').append(req.getQueryString());
        }
        sb.append("   status=").append(status).append("   cost=").append(costMs).append("ms\n");
        sb.append("result     : ").append(result).append('\n');
        sb.append("username   : ").append(nz(username)).append("   clientDeviceId=").append(nz(clientDeviceId)).append('\n');
        sb.append("ip         : ").append(clientIp(req))
                .append("   remoteAddr=").append(req.getRemoteAddr())
                .append("   xff=").append(nz(req.getHeader("X-Forwarded-For")))
                .append("   xRealIp=").append(nz(req.getHeader("X-Real-IP"))).append('\n');
        sb.append("userAgent  : ").append(nz(req.getHeader("User-Agent"))).append('\n');
        sb.append("headers    : ").append(headers(req)).append('\n');
        sb.append("request    : ").append(truncate(maskJson(reqJson, rawReqBody))).append('\n');
        sb.append("response   : ").append(truncate(maskJson(respJson, rawRespBody))).append('\n');
        sb.append("user(db)   : ").append(userSnapshot(username)).append('\n');
        if (clientDeviceId != null && !clientDeviceId.isBlank()) {
            sb.append("device(db) : ").append(deviceSnapshot(clientDeviceId)).append('\n');
        }
        loginTraceLogService.append(sb.toString());
    }

    // ---------- 库内快照 ----------

    private String userSnapshot(String username) {
        if (username == null || username.isBlank()) {
            return "-";
        }
        try {
            Optional<User> opt = userService.findByUsername(username);
            if (opt.isEmpty()) {
                return "NOT_FOUND username=" + username;
            }
            User u = opt.get();
            StringBuilder s = new StringBuilder();
            s.append("id=").append(u.getId())
             .append(" username=").append(u.getUsername())
             .append(" nickname=").append(nz(u.getNickname()))
             .append(" type=").append(u.getUserType())
             .append(" membership=").append(u.getMembershipType())
             .append(" membershipEnd=").append(nz(u.getMembershipEndTime()))
             .append(" activationLevel=").append(nz(u.getActivationLevel()))
             .append(" activationExpire=").append(nz(u.getActivationExpireAt()))
             .append(" pcLevel=").append(nz(u.getPcActivationLevel()))
             .append(" pcExpire=").append(nz(u.getPcActivationExpireAt()))
             .append(" otgExpire=").append(nz(u.getOtgActivationExpireAt()))
             .append(" banned=").append(u.isBanned())
             .append(" banReason=").append(nz(u.getBanReason()))
             .append(" | boundDeviceId=").append(nz(u.getDeviceId()))
             .append(" deviceOverride=").append(nz(u.getDeviceOverride()))
             .append(" deviceOverrideTime=").append(nz(u.getDeviceOverrideTime()))
             .append(" deviceModel=").append(nz(u.getDeviceModel()))
             .append(" lastPcDeviceId=").append(nz(u.getLastPcDeviceId()))
             .append(" | lastLoginIp=").append(nz(u.getLastLoginIp()))
             .append(" lastLoginCarrier=").append(nz(u.getLastLoginCarrier()))
             .append(" lastLoginAt=").append(nz(u.getLastLoginAt()))
             .append(" createdAt=").append(nz(u.getCreatedAt()));
            return s.toString();
        } catch (Exception e) {
            return "ERROR " + e.getMessage();
        }
    }

    /** 当前设备在库里被哪些账号绑定（排查「账号与设备不匹配」时最关键的一行）。 */
    private String deviceSnapshot(String deviceId) {
        try {
            var users = userService.getUsersByDeviceId(deviceId);
            if (users == null || users.isEmpty()) {
                return "deviceId=" + deviceId + " boundBy=NONE";
            }
            StringBuilder s = new StringBuilder("deviceId=").append(deviceId).append(" boundBy=");
            for (int i = 0; i < users.size(); i++) {
                User u = users.get(i);
                if (i > 0) {
                    s.append(", ");
                }
                s.append(u.getUsername()).append("(override=").append(nz(u.getDeviceOverride()))
                 .append(", since=").append(nz(u.getDeviceOverrideTime())).append(')');
            }
            return s.toString();
        } catch (Exception e) {
            return "ERROR " + e.getMessage();
        }
    }

    // ---------- 工具 ----------

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            return null;
        }
    }

    /** 打码：任何 key 含 password/pwd/secret/token 的字段值替换为 ******。非 JSON 时用正则兜底。 */
    private String maskJson(JsonNode node, String raw) {
        if (raw == null || raw.isBlank()) {
            return "-";
        }
        if (node == null) {
            return raw.replaceAll("(?i)(\"?(?:password|passwd|pwd|secret|token)\\w*\"?\\s*[:=]\\s*\"?)[^\",&\\s}]*",
                    "$1" + MASK);
        }
        JsonNode copy = node.deepCopy();
        maskNode(copy);
        try {
            return mapper.writeValueAsString(copy);
        } catch (Exception e) {
            return "[mask-failed]";
        }
    }

    private void maskNode(JsonNode node) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (k.contains("password") || k.contains("passwd") || k.contains("pwd")
                        || k.contains("secret") || k.contains("token")) {
                    if (e.getValue() != null && !e.getValue().isNull()) {
                        obj.put(e.getKey(), MASK);
                    }
                } else {
                    maskNode(e.getValue());
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                maskNode(child);
            }
        }
    }

    private String headers(HttpServletRequest req) {
        StringBuilder s = new StringBuilder();
        Enumeration<String> names = req.getHeaderNames();
        boolean first = true;
        while (names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            String lower = name.toLowerCase(Locale.ROOT);
            if ("user-agent".equals(lower)) {
                continue; // 单独一行已打印
            }
            String value = ("authorization".equals(lower) || "cookie".equals(lower)) ? MASK : req.getHeader(name);
            if (!first) {
                s.append("; ");
            }
            s.append(name).append('=').append(value);
            first = false;
        }
        return s.length() == 0 ? "-" : s.toString();
    }

    private String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (isBlankOrUnknown(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (isBlankOrUnknown(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (isBlankOrUnknown(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (isBlankOrUnknown(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return nz(ip);
    }

    private boolean isBlankOrUnknown(String s) {
        return s == null || s.isBlank() || "unknown".equalsIgnoreCase(s);
    }

    private Charset charsetOf(String name) {
        try {
            return name != null ? Charset.forName(name) : StandardCharsets.UTF_8;
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    private String text(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode v = node.get(field);
        return (v == null || v.isNull()) ? null : v.asText();
    }

    private String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private String suffix(String label, String v) {
        return (v == null || v.isBlank()) ? "" : label + v.replace('\n', ' ');
    }

    private String truncate(String s) {
        if (s == null) {
            return "-";
        }
        return s.length() <= MAX_BODY_CHARS ? s : s.substring(0, MAX_BODY_CHARS) + "...[truncated " + (s.length() - MAX_BODY_CHARS) + " chars]";
    }

    private String nz(Object o) {
        return o == null ? "-" : String.valueOf(o);
    }
}
