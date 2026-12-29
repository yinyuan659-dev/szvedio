package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentSubAccount;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentSubAccountRepository;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.util.PasswordPolicy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 子帐户（二级代理名下，iOS 管理端登录用）：增删改、登录、每次请求的凭证校验 */
@Service
public class AgentSubAccountService {

    private static final Logger logger = LoggerFactory.getLogger(AgentSubAccountService.class);

    @Autowired private AgentSubAccountRepository subRepository;
    @Autowired private AgentRepository agentRepository;
    // PasswordEncoder 是 SecurityConfig 里的 Bean，而 SecurityConfig → JwtAuthenticationFilter → 本类，不加 @Lazy 会循环依赖起不来
    @Autowired @Lazy private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtil jwtUtil;

    private final ObjectMapper mapper = new ObjectMapper();

    // ==================== 登录 / 凭证 ====================

    /** 账号密码不对 → null；被禁用 → 抛异常说明原因 */
    @Transactional
    public AgentSubAccount login(String username, String password, String ip) {
        AgentSubAccount s = subRepository.findByUsername(username.trim()).orElse(null);
        if (s == null || !passwordEncoder.matches(password, s.getPassword())) return null;
        if (s.getStatus() == null || s.getStatus() != 1) throw new RuntimeException("账号已被禁用");
        activeAgent(s.getAgentId());
        if (s.getPasswordPlain() == null && password.length() <= 50) s.setPasswordPlain(password);   // 老子帐户没记过，登录成功时补上
        s.setLastLoginAt(LocalDateTime.now());
        s.setLastLoginIp(ip != null && ip.length() > 50 ? ip.substring(0, 50) : ip);
        return subRepository.save(s);
    }

    /** token 的 subject 是所属二级代理的账号：各代理接口按 subject 找代理，天然就落到二级代理上 */
    public String issueToken(AgentSubAccount s) {
        Agent agent = activeAgent(s.getAgentId());
        return jwtUtil.generateSubAccountToken(agent.getUsername(), s.getId(), s.getTokenVersion());
    }

    /**
     * 每次请求都查库：禁用、改密码、删除、二级代理被禁用、权限调整都立刻生效。
     * 凭证无效 → 抛异常（调用方回 401）。
     */
    public Session authenticate(String token) {
        Long subId = jwtUtil.getSubAccountIdFromToken(token);
        AgentSubAccount s = subId == null ? null : subRepository.findById(subId).orElse(null);
        if (s == null) throw new RuntimeException("账号不存在，请重新登录");
        if (s.getStatus() == null || s.getStatus() != 1) throw new RuntimeException("账号已被禁用");
        if (s.getTokenVersion() != jwtUtil.getSubAccountVersionFromToken(token)) {
            throw new RuntimeException("密码已修改，请重新登录");
        }
        Agent agent = activeAgent(s.getAgentId());
        if (!agent.getUsername().equals(jwtUtil.getUsernameFromToken(token))) {
            throw new RuntimeException("登录已失效，请重新登录");
        }
        return new Session(agent, contextOf(s, agent));
    }

    public record Session(Agent agent, SubAccountContext.Current context) {}

    public SubAccountContext.Current contextOf(AgentSubAccount s, Agent agent) {
        return new SubAccountContext.Current(s.getId(), agent.getId(), s.displayName(), agentName(agent), permsOf(s));
    }

    @Transactional
    public AgentSubAccount changeOwnPassword(Long subId, String oldPassword, String newPassword) {
        AgentSubAccount s = subRepository.findById(subId).orElseThrow(() -> new RuntimeException("账号不存在"));
        if (oldPassword == null || !passwordEncoder.matches(oldPassword, s.getPassword())) {
            throw new RuntimeException("原密码错误");
        }
        applyPassword(s, newPassword);
        return subRepository.save(s);
    }

    /** 登录响应 / profile 里子帐户自己的信息（在 SubAccountContext 设好之后调用，permissions 才是实际权限） */
    public Map<String, Object> describeSelf(SubAccountContext.Current c, Agent agent) {
        Map<String, Object> m = new LinkedHashMap<>();
        AgentSubAccount s = subRepository.findById(c.subId()).orElseThrow(() -> new RuntimeException("账号不存在"));
        m.put("subAccountId", s.getId());
        m.put("subUsername", s.getUsername());
        m.put("subNickname", s.getNickname());
        m.put("agentName", c.agentName());
        m.put("identityName", "子帐户-二级代理");
        m.put("permissions", SubAccountPerms.effective(agent));
        return m;
    }

    // ==================== 管理（总后台 / 二级代理共用；ownerAgentId = null 表示总后台，不限归属） ====================

    public Map<String, Object> list(Long agentId) {
        Agent agent = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AgentSubAccount s : subRepository.findByAgentIdOrderByCreatedAtDesc(agentId)) rows.add(toMap(s));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("list", rows);
        r.put("defaults", SubAccountPerms.defaults());
        // 能分配的上限 = 二级代理自己现在有的；超出的照样能存，但实际不生效，前端据此置灰
        r.put("limits", SubAccountPerms.effective(agent));
        return r;
    }

    /** 搜索条件用的子帐户名单：[{id, name}] */
    public List<Map<String, Object>> options(Long agentId) {
        return subRepository.findByAgentIdOrderByCreatedAtDesc(agentId).stream()
                .map(s -> Map.<String, Object>of("id", s.getId(), "name", nameOf(s), "username", s.getUsername(),
                        "enabled", s.getStatus() != null && s.getStatus() == 1)).toList();
    }

    static String nameOf(AgentSubAccount s) {
        return s.getNickname() != null && !s.getNickname().isBlank() ? s.getNickname() + "（" + s.getUsername() + "）" : s.getUsername();
    }

    /** User.ownerSubAccountId → 名字，会员列表显示「现在归谁」用 */
    public Map<Long, String> staffNames(java.util.Collection<com.example.aidevicecontrol.entity.User> users) {
        Map<Long, String> names = new java.util.HashMap<>();
        for (var u : users) {
            Long id = u.getOwnerSubAccountId();
            if (id != null) names.put(id, id == MemberOwnership.STAFF_SELF ? "二级代理本人" : "已删除的子帐户");
        }
        List<Long> ids = names.keySet().stream().filter(id -> id != MemberOwnership.STAFF_SELF).toList();
        if (!ids.isEmpty()) for (AgentSubAccount s : subRepository.findAllById(ids)) names.put(s.getId(), nameOf(s));
        return names;
    }

    @Transactional
    public Map<String, Object> create(Long agentId, Map<String, Object> body, String byType, String byName) {
        Agent agent = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        String username = text(body.get("username"));
        if (username == null || !username.matches("[A-Za-z0-9_]{4,32}")) {
            throw new RuntimeException("账号需 4-32 位字母、数字或下划线");
        }
        if (subRepository.existsByUsername(username) || agentRepository.existsByUsername(username)) {
            throw new RuntimeException("账号已存在，请换一个");
        }
        AgentSubAccount s = new AgentSubAccount();
        s.setAgentId(agent.getId());
        s.setUsername(username);
        s.setNickname(limited(body.get("nickname"), 20, "昵称"));
        s.setRemark(limited(body.get("remark"), 200, "备注"));
        s.setStatus(1);
        applyPassword(s, text(body.get("password")));
        s.setTokenVersion(0);
        s.setPermissions(write(SubAccountPerms.normalize(asMap(body.get("permissions")), SubAccountPerms.defaults())));
        s.setCreatedByType(byType);
        s.setCreatedByName(byName);
        subRepository.save(s);
        logger.info("[子帐户] {} {} 给二级代理 {} 开子帐户 {}", byType, byName, agent.getUsername(), username);
        return toMap(s);
    }

    /** 只改 body 里带的：nickname / remark / status / permissions */
    @Transactional
    public Map<String, Object> update(Long id, Long ownerAgentId, Map<String, Object> body, String byName) {
        AgentSubAccount s = owned(id, ownerAgentId);
        if (body.containsKey("nickname")) s.setNickname(limited(body.get("nickname"), 20, "昵称"));
        if (body.containsKey("remark")) s.setRemark(limited(body.get("remark"), 200, "备注"));
        if (body.containsKey("status")) {
            int st = "1".equals(String.valueOf(body.get("status"))) ? 1 : 0;
            if (st == 0 && s.getStatus() == 1) s.setTokenVersion(s.getTokenVersion() + 1);
            s.setStatus(st);
        }
        if (body.containsKey("permissions")) {
            s.setPermissions(write(SubAccountPerms.normalize(asMap(body.get("permissions")), permsOf(s))));
        }
        subRepository.save(s);
        logger.info("[子帐户] {} 修改子帐户 {}：{}", byName, s.getUsername(), body.keySet());
        return toMap(s);
    }

    @Transactional
    public void resetPassword(Long id, Long ownerAgentId, String newPassword, String byName) {
        AgentSubAccount s = owned(id, ownerAgentId);
        applyPassword(s, newPassword);
        subRepository.save(s);
        logger.info("[子帐户] {} 重置子帐户 {} 的密码", byName, s.getUsername());
    }

    /** 删除后日志里仍保留当时的名字（SubAccountStamped 存的是文字） */
    @Transactional
    public void delete(Long id, Long ownerAgentId, String byName) {
        AgentSubAccount s = owned(id, ownerAgentId);
        subRepository.delete(s);
        logger.info("[子帐户] {} 删除子帐户 {}", byName, s.getUsername());
    }

    // ==================== 内部 ====================

    private AgentSubAccount owned(Long id, Long ownerAgentId) {
        AgentSubAccount s = subRepository.findById(id).orElseThrow(() -> new RuntimeException("子帐户不存在"));
        if (ownerAgentId != null && !ownerAgentId.equals(s.getAgentId())) throw new RuntimeException("子帐户不存在");
        return s;
    }

    private Agent activeAgent(Long agentId) {
        Agent agent = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("所属二级代理不存在"));
        if (agent.getStatus() == null || agent.getStatus() != 1) throw new RuntimeException("所属二级代理已被禁用");
        return agent;
    }

    private void applyPassword(AgentSubAccount s, String password) {
        String weak = PasswordPolicy.check(password, s.getUsername());
        if (weak != null) throw new RuntimeException(weak);
        s.setPassword(passwordEncoder.encode(password.trim()));
        s.setPasswordPlain(password.trim());
        s.setTokenVersion(s.getTokenVersion() + 1);
    }

    private Map<String, Integer> permsOf(AgentSubAccount s) {
        // 库里没存的键（以后新加的权限）按没有算，不按默认值，避免升级后老子帐户平白多出权限
        // 例外：「全部员工」是 12-28 加的，之前开的子帐户本来就能操作二级代理名下全部会员，没存过按开着算，要收窄由二级代理自己关
        try {
            Map<?, ?> raw = s.getPermissions() == null ? Map.of() : mapper.readValue(s.getPermissions(), Map.class);
            return SubAccountPerms.normalize(raw, Map.of(SubAccountPerms.ALL_STAFF, 1));
        } catch (Exception e) {
            logger.error("[子帐户] {} 的权限解析失败，按没有权限处理: {}", s.getUsername(), e.getMessage());
            return SubAccountPerms.normalize(null, Map.of());
        }
    }

    /** 只返回给所属二级代理和总后台（带登录密码），别用在子帐户自己能调的接口上 */
    private Map<String, Object> toMap(AgentSubAccount s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("agentId", s.getAgentId());
        m.put("username", s.getUsername());
        m.put("passwordPlain", s.getPasswordPlain());
        m.put("nickname", s.getNickname());
        m.put("remark", s.getRemark());
        m.put("status", s.getStatus());
        m.put("permissions", permsOf(s));
        m.put("createdByType", s.getCreatedByType());
        m.put("createdByName", s.getCreatedByName());
        m.put("lastLoginAt", s.getLastLoginAt());
        m.put("lastLoginIp", s.getLastLoginIp());
        m.put("createdAt", s.getCreatedAt());
        return m;
    }

    private static String agentName(Agent a) {
        return a.getNickname() != null && !a.getNickname().isBlank() ? a.getNickname() : a.getUsername();
    }

    private String write(Map<String, Integer> perms) {
        try {
            return mapper.writeValueAsString(perms);
        } catch (Exception e) {
            throw new RuntimeException("权限保存失败");
        }
    }

    private static Map<?, ?> asMap(Object o) { return o instanceof Map<?, ?> m ? m : null; }

    private static String text(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private static String limited(Object o, int max, String label) {
        String s = text(o);
        if (s != null && s.length() > max) throw new RuntimeException(label + "最多 " + max + " 个字");
        return s;
    }
}
