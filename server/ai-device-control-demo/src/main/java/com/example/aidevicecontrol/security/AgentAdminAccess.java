package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.repository.AgentRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * /api/admin/**、/api/config/**（写）的授权：管理员一律放行；子代理只放行它在「客户管理→权限」里开通的那几页用到的接口。
 * 规则 = 方法（null=任意）+ 路径模式 + 需要的权限；没命中任何规则的代理请求一律拒绝。
 */
@Component
public class AgentAdminAccess implements AuthorizationManager<RequestAuthorizationContext> {

    /** 运营配置 → App配置 页通过 /api/admin/system/config 读写的键；代理只能读写这几个 */
    public static final Set<String> APP_OPS_CONFIG_KEYS = Set.of("app.latest.versions", "video.ladder.config", "otg.max.fps", "ios.blackout.bulb");

    private record Rule(String method, String pattern, Predicate<Agent> perm) {}

    private static final List<Rule> RULES = List.of(
            // 留言管理
            new Rule(null, "/api/admin/messages", Agent::getPermMessages),
            new Rule(null, "/api/admin/messages/**", Agent::getPermMessages),
            // 运营配置：邀请活动 / 广告管理 / 整形子进程 / App配置
            new Rule(null, "/api/admin/referral/**", Agent::getPermAppOps),
            new Rule("PUT", "/api/config/login-ad", Agent::getPermAppOps),
            new Rule(null, "/api/admin/zjc/**", Agent::getPermAppOps),
            new Rule("PUT", "/api/config/app-update", Agent::getPermAppOps),
            new Rule("PUT", "/api/config/camera-shutter", Agent::getPermAppOps),
            new Rule("GET", "/api/admin/system/config", Agent::getPermAppOps),
            new Rule("POST", "/api/admin/system/config", Agent::getPermAppOps),
            // SRT 节点管理
            new Rule(null, "/api/admin/srt/nodes", Agent::getPermSrtNodes),
            new Rule(null, "/api/admin/srt/nodes/**", Agent::getPermSrtNodes),
            new Rule(null, "/api/admin/srt/assignments", Agent::getPermSrtNodes),
            new Rule(null, "/api/admin/srt/assignments/**", Agent::getPermSrtNodes),
            // SRT 参数设置（publish-mode 是给单个手机下发推流方式，不属于参数页，单独排除）
            new Rule(null, "/api/admin/srt-direct/**", Agent::getPermSrtParams),
            new Rule(null, "/api/admin/pc-original/config", Agent::getPermSrtParams),
            // SRS 节点管理
            new Rule(null, "/api/admin/stream-ip/**", Agent::getPermSrsNodes),
            // 登录推流方式（单独权限，不跟运营配置）
            new Rule(null, "/api/admin/login-publish-mode", Agent::getPermLoginMode)
    );

    private static final Set<String> DENY_ALWAYS = Set.of("/api/admin/srt-direct/publish-mode");

    private static final long CACHE_MS = 30_000;
    private record Cached(Agent agent, long at) {}
    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

    private final AntPathMatcher matcher = new AntPathMatcher();

    @Autowired
    private AgentRepository agentRepository;

    /** 总后台改了某代理权限后调用，让新权限立刻生效 */
    public static void evict(Long agentId) {
        CACHE.clear();
    }

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext ctx) {
        Authentication auth = authentication.get();
        if (auth == null || !auth.isAuthenticated()) return new AuthorizationDecision(false);
        if (hasAuthority(auth, "ADMIN")) return new AuthorizationDecision(true);
        if (!hasAuthority(auth, "AGENT")) return new AuthorizationDecision(false);
        HttpServletRequest req = ctx.getRequest();
        String path = req.getRequestURI();
        String ctxPath = req.getContextPath();
        if (ctxPath != null && !ctxPath.isEmpty() && path.startsWith(ctxPath)) path = path.substring(ctxPath.length());
        if (DENY_ALWAYS.contains(path)) return new AuthorizationDecision(false);
        Agent agent = agentOf(String.valueOf(auth.getPrincipal()));
        if (agent == null) return new AuthorizationDecision(false);
        String method = req.getMethod();
        for (Rule r : RULES) {
            if (r.method() != null && !r.method().equalsIgnoreCase(method)) continue;
            if (matcher.match(r.pattern(), path) && r.perm().test(agent)) return new AuthorizationDecision(true);
        }
        return new AuthorizationDecision(false);
    }

    /** 当前请求是不是子代理（不是管理员）发的 */
    public static boolean isAgentCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && !hasAuthority(auth, "ADMIN") && hasAuthority(auth, "AGENT");
    }

    private Agent agentOf(String username) {
        long now = System.currentTimeMillis();
        Cached c = CACHE.get(username);
        if (c != null && now - c.at() < CACHE_MS) return c.agent();
        Agent a = agentRepository.findByUsername(username)
                .filter(x -> x.getStatus() == null || x.getStatus() == 1)
                .orElse(null);
        if (a != null) CACHE.put(username, new Cached(a, now)); else CACHE.remove(username);
        return a;
    }

    private static boolean hasAuthority(Authentication auth, String name) {
        for (GrantedAuthority g : auth.getAuthorities()) {
            if (name.equals(g.getAuthority())) return true;
        }
        return false;
    }
}
