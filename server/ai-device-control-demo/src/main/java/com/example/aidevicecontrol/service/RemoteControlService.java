package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import com.example.aidevicecontrol.entity.RemoteControlBinding;
import com.example.aidevicecontrol.entity.RemoteControlDevice;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.RemoteControlBindingRepository;
import com.example.aidevicecontrol.repository.RemoteControlDeviceRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PC 远程控制（ToDesk 式）：识别码 + 临时密码 + 连接许可 + 信令转发。画面和键鼠走两台电脑之间的 WebRTC，不经过这里。
 *
 * <pre>
 * 被控端（host）  register → 拿到 识别码 + 临时密码；allow = 「允许别人远程控制本机」
 * 控制端（ctrl）  connect(对方识别码, 临时密码) → 校验通过建会话，给 host 推 request，两边各拿到 sessionId + iceServers
 * 两边           /app/rc/signal {sessionId, type: offer / answer / ice} 互相转发；ping 保活；bye 结束
 * </pre>
 *
 * 规则：
 * <ul>
 *   <li>一台电脑同一时间只能被一个人控制；控制端再连别人，先结束自己上一个会话。</li>
 *   <li>临时密码连续输错 {@value #HOST_MAX_FAILS} 次（10 分钟内）自动换新；被控结束也换新。新密码不走推送，
 *       只推一条 password_changed，被控端自己用 token 来取。</li>
 *   <li>一台电脑 10 分钟内输错 / 输了不存在的识别码 {@value #CTRL_MAX_FAILS} 次，10 分钟内不能再连（防挨个试）。</li>
 *   <li>会话靠两边各自 20 秒一次的 ping 保活：一边 {@link #ALIVE_TTL} 没 ping，另一边下次 ping 时会话结束；
 *       两边都没了就等 {@link #SESSION_TTL} 自己过期。</li>
 *   <li>发信令的人必须是会话里登记的那台电脑 + 那个账号，其余一律丢弃。</li>
 * </ul>
 *
 * <p><b>Standalone host program (2026-12-12).</b> The controlled side is now a separate program (PhoenixHost.exe)
 * that needs no account: it identifies itself with pcDeviceId + a device key (hostKey, stored hashed, trusted on
 * first use). Rules for such a host:</p>
 * <ul>
 *   <li>Every host has a security code (default {@value #DEFAULT_SECURITY_CODE}). A controller account that enters
 *       the host's ID + security code is <i>bound</i> to it and from then on connects with no password and
 *       no consent. Changing the security code invalidates all existing bindings.</li>
 *   <li>A controller that is not bound needs the temporary password or the permanent password, and the person
 *       at the host has to accept the request (the host program asks; "consent" in the request tells it to).</li>
 *   <li>A host is online while its own WebSocket (clientType=rchost) is connected and saying hello.</li>
 * </ul>
 * A PC that never ran the host program still follows the old rules above (old 8.9.1 test builds).
 */
@Service
public class RemoteControlService {

    public static final int HOST_MAX_FAILS = 5;
    public static final int CTRL_MAX_FAILS = 10;
    /** Wrong security codes / wrong connection passwords against one host within the window before it locks. */
    public static final int SEC_MAX_FAILS = 5;
    public static final int HOST_PW_MAX_FAILS = 10;
    public static final String DEFAULT_SECURITY_CODE = "888888";
    /** WebSocket "username" of a standalone host: this prefix + pcDeviceId (not a real account). */
    public static final String HOST_USER_PREFIX = "rchost:";
    public static final String CLIENT_HOST = "rchost";
    static final Duration HOST_ONLINE_TTL = Duration.ofSeconds(180);
    static final Duration HOST_CONN_TTL = Duration.ofHours(24);
    static final int NEW_HOSTS_PER_IP_PER_HOUR = 30;
    static final Duration FAIL_WINDOW = Duration.ofMinutes(10);
    static final Duration SESSION_TTL = Duration.ofSeconds(90);
    static final Duration ALIVE_TTL = Duration.ofSeconds(60);

    /** 可以互相转发的信令。restart = 控制端发现画面断了，请被控端重新建连接（会话不变、不用再输密码） */
    private static final Set<String> RELAY_TYPES = Set.of("offer", "answer", "ice", "restart");
    /** 一条信令的大小上限（SDP 一般几 KB） */
    static final int MAX_SIGNAL_CHARS = 64 * 1024;
    public static final int MAX_SIGNAL_BYTES = 4 * MAX_SIGNAL_CHARS;

    public static final String ROLE_HOST = "host";
    public static final String ROLE_CTRL = "ctrl";

    /** 业务错误：code 给 PC 端认（换成本地语言），message 是中文兜底 */
    public static class RcException extends RuntimeException {
        private final String code;
        private final int status;

        public RcException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public String getCode() { return code; }
        public int getStatus() { return status; }
    }

    private final RemoteControlDeviceRepository repo;
    private final PcAccountDeviceRepository accountDevices;
    private final RcStateStore store;
    private final RcNotifier notifier;
    private final TodeskNodeService todeskNodes;
    private final TodeskTurnService todeskTurn;
    private final RemoteControlBindingRepository bindings;
    private final ObjectMapper om = new ObjectMapper();
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public RemoteControlService(RemoteControlDeviceRepository repo, PcAccountDeviceRepository accountDevices,
                                RcStateStore store, RcNotifier notifier, TodeskNodeService todeskNodes,
                                TodeskTurnService todeskTurn, RemoteControlBindingRepository bindings) {
        this.bindings = bindings;
        this.repo = repo;
        this.accountDevices = accountDevices;
        this.store = store;
        this.notifier = notifier;
        this.todeskNodes = todeskNodes;
        this.todeskTurn = todeskTurn;
    }

    // ==================== 被控端 ====================

    /**
     * 本机登记 / 取当前识别码和临时密码。allow 传 null = 不改开关（第一次登记默认关）。
     * 关掉开关时，正在被控的会话立刻结束。
     */
    public Map<String, Object> register(User pc, String pcDeviceId, Boolean allow) {
        RemoteControlDevice dev = ensureDevice(pc, pcDeviceId);
        boolean changed = false;
        if (dev.getTempPassword() == null || dev.getTempPassword().length() != 6) {
            dev.setTempPassword(newPassword());
            changed = true;
        }
        if (allow != null && allow != dev.isAllowIncoming()) {
            dev.setAllowIncoming(allow);
            changed = true;
        }
        if (changed) dev = repo.save(dev);
        if (!dev.isAllowIncoming()) {
            String sid = store.get(hostKey(dev.getPcDeviceId()));
            if (sid != null) endSession(sid, "host_disabled");
            dev = repo.findByPcDeviceId(dev.getPcDeviceId()).orElse(dev);   // 结束会话会换密码
        }
        return hostView(dev);
    }

    /** 本机点「换一个」 */
    public Map<String, Object> refreshPassword(User pc, String pcDeviceId) {
        RemoteControlDevice dev = ensureDevice(pc, pcDeviceId);
        dev.setTempPassword(newPassword());
        store.delete(failHostKey(dev.getCode()));
        return hostView(repo.save(dev));
    }

    private Map<String, Object> hostView(RemoteControlDevice dev) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", dev.getCode());
        m.put("password", dev.getTempPassword());
        m.put("allow", dev.isAllowIncoming());
        m.put("hasPermPassword", dev.getPermPasswordHash() != null);
        m.put("securityDefault", dev.getSecurityCodeHash() == null);
        String sid = store.get(hostKey(dev.getPcDeviceId()));
        Map<String, String> s = sid == null ? null : loadSession(sid);
        if (s != null) {
            m.put("incoming", Map.of("sessionId", sid, "peerCode", s.get("ctrlCode"), "peerName", s.get("ctrlName")));
        }
        return m;
    }

    // ==================== Standalone host (no account: pcDeviceId + device key) ====================

    /**
     * The host program registers / fetches its ID and temporary password. First call for a PC stores the key
     * (trust on first use); later calls must present the same key. allow null = leave the switch as it is
     * (a PC registering as a host for the first time starts with the switch on).
     */
    public Map<String, Object> hostRegister(String pcDeviceId, String hostKey, String name, Boolean allow, String clientIp) {
        String id = pcDeviceId == null ? "" : pcDeviceId.trim();
        if (!id.matches("[A-Za-z0-9_\\-]{6,128}")) throw bad("RC_NO_DEVICE", "缺少电脑设备号");
        if (hostKey == null || !hostKey.matches("[A-Za-z0-9]{32,128}")) throw new RcException(403, "RC_HOST_AUTH", "被控端密钥无效");
        String keyHash = sha256Hex(hostKey);
        String hostName = cleanName(name);
        RemoteControlDevice dev = repo.findByPcDeviceId(id).orElse(null);
        boolean changed = false;
        if (dev == null) {
            String ipKey = "rc:newhost:" + (clientIp == null || clientIp.isBlank() ? "unknown" : clientIp.trim());
            if (store.incr(ipKey, Duration.ofHours(1)) > NEW_HOSTS_PER_IP_PER_HOUR) {
                throw new RcException(429, "RC_TOO_MANY", "操作太频繁，请稍后再试");
            }
            dev = new RemoteControlDevice();
            dev.setPcDeviceId(id);
            dev.setAllowIncoming(allow == null || allow);
            dev.setTempPassword(newPassword());
            dev.setHostKeyHash(keyHash);
            dev.setHostName(hostName);
            dev.setSecurityVersion(1);
            dev = saveWithNewCode(dev, id);
        } else if (dev.getHostKeyHash() == null) {
            dev.setHostKeyHash(keyHash);
            dev.setAllowIncoming(allow == null || allow);
            changed = true;
        } else if (!sameText(keyHash, dev.getHostKeyHash())) {
            throw new RcException(403, "RC_HOST_AUTH", "这台电脑的被控端密钥对不上");
        }
        if (dev.getTempPassword() == null || dev.getTempPassword().length() != 6) {
            dev.setTempPassword(newPassword());
            changed = true;
        }
        if (allow != null && allow != dev.isAllowIncoming()) {
            dev.setAllowIncoming(allow);
            changed = true;
        }
        if (!hostName.isEmpty() && !hostName.equals(dev.getHostName())) {
            dev.setHostName(hostName);
            changed = true;
        }
        if (changed) dev = repo.save(dev);
        if (!dev.isAllowIncoming()) {
            String sid = store.get(hostKey(dev.getPcDeviceId()));
            if (sid != null) endSession(sid, "host_disabled");
            dev = repo.findByPcDeviceId(dev.getPcDeviceId()).orElse(dev);
        }
        return hostView(dev);
    }

    public Map<String, Object> hostRefreshPassword(String pcDeviceId, String hostKey) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        dev.setTempPassword(newPassword());
        store.delete(failHostKey(dev.getCode()));
        return hostView(repo.save(dev));
    }

    /** Set the permanent connection password (6–20 letters / digits); empty = remove it. */
    public Map<String, Object> hostSetPermPassword(String pcDeviceId, String hostKey, String password) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        String pw = password == null ? "" : password.trim();
        if (pw.isEmpty()) {
            dev.setPermPasswordHash(null);
        } else {
            if (!pw.matches("[A-Za-z0-9]{6,20}")) throw bad("RC_PERM_FORMAT", "永久密码要 6–20 位字母或数字");
            dev.setPermPasswordHash(encoder.encode(pw));
        }
        store.delete(hostPwFailKey(dev.getCode()));
        return hostView(repo.save(dev));
    }

    /**
     * Change the security code: the current one must be given. A changed code bumps the security version,
     * which makes every existing binding to this host invalid.
     */
    public Map<String, Object> hostChangeSecurity(String pcDeviceId, String hostKey, String current, String next) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        if (count(secFailKey(dev.getCode())) >= SEC_MAX_FAILS) {
            throw new RcException(429, "RC_SEC_LOCKED", "安全码输错次数太多，请 10 分钟后再试");
        }
        String cur = digits(current);
        String nxt = digits(next);
        if (nxt.length() != 6) throw bad("RC_SEC_FORMAT", "安全码是 6 位数字");
        if (!securityMatches(dev, cur)) {
            store.incr(secFailKey(dev.getCode()), FAIL_WINDOW);
            throw bad("RC_SEC_BAD", "当前安全码不对");
        }
        if (!nxt.equals(cur)) {
            dev.setSecurityCodeHash(DEFAULT_SECURITY_CODE.equals(nxt) ? null : encoder.encode(nxt));
            dev.setSecurityVersion(dev.getSecurityVersion() + 1);
            dev = repo.save(dev);
            System.out.println("🖥️ [远程控制] " + dev.getCode() + " 改了安全码，之前的绑定全部失效");
        }
        return hostView(dev);
    }

    /** The host ends the session it is in. */
    public void hostEnd(String pcDeviceId, String hostKey, String sessionId) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        Map<String, String> s = loadSession(sessionId);
        if (s == null) return;
        if (!dev.getPcDeviceId().equals(s.get("hostPc"))) throw new RcException(403, "RC_NOT_PARTY", "不是这次远程控制的参与方");
        endSession(sessionId, "bye");
    }

    /** WebSocket handshake of a host (clientType=rchost): is this (pcDeviceId, key) a registered host? */
    public boolean verifyHost(String pcDeviceId, String hostKey) {
        try {
            hostDevice(pcDeviceId, hostKey);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The host's WebSocket is up: mark it online and remember which connection is the latest. Returns its token. */
    public String hostConnected(String pcDeviceId) {
        String token = UUID.randomUUID().toString();
        store.set(hostConnKey(pcDeviceId), token, HOST_CONN_TTL);
        store.set(hostOnlineKey(pcDeviceId), "1", HOST_ONLINE_TTL);
        return token;
    }

    /** "hello" from the host every minute keeps it online (the mark expires on its own if the host goes silent). */
    public void hostAlive(String pcDeviceId) {
        if (pcDeviceId == null || pcDeviceId.isBlank()) return;
        store.set(hostOnlineKey(pcDeviceId), "1", HOST_ONLINE_TTL);
    }

    /** A host WebSocket closed. Only the latest connection takes the PC offline (an older one closing late must not). */
    public void hostDisconnected(String pcDeviceId, String connToken) {
        if (pcDeviceId == null || pcDeviceId.isBlank() || connToken == null) return;
        if (connToken.equals(store.get(hostConnKey(pcDeviceId)))) {
            store.delete(hostOnlineKey(pcDeviceId));
            store.delete(hostConnKey(pcDeviceId));
        }
    }

    private RemoteControlDevice hostDevice(String pcDeviceId, String hostKey) {
        String id = pcDeviceId == null ? "" : pcDeviceId.trim();
        RemoteControlDevice dev = id.isEmpty() || hostKey == null || hostKey.isEmpty() ? null : repo.findByPcDeviceId(id).orElse(null);
        if (dev == null || dev.getHostKeyHash() == null || !sameText(sha256Hex(hostKey), dev.getHostKeyHash())) {
            throw new RcException(403, "RC_HOST_AUTH", "这台电脑的被控端密钥对不上");
        }
        return dev;
    }

    private static boolean isServiceHost(RemoteControlDevice dev) {
        return dev.getHostKeyHash() != null;
    }

    private boolean securityMatches(RemoteControlDevice dev, String code) {
        if (code == null || code.isEmpty()) return false;
        return dev.getSecurityCodeHash() == null ? sameText(code, DEFAULT_SECURITY_CODE) : encoder.matches(code, dev.getSecurityCodeHash());
    }

    // ==================== Binding (controller account ↔ host) ====================

    /** Bind this controller account to a host: host's ID + host's security code. */
    public Map<String, Object> bind(User ctrl, String ctrlPcDeviceId, String codeInput, String securityInput) {
        String code = digits(codeInput);
        String sec = digits(securityInput);
        if (code.length() != 9) throw bad("RC_ID_FORMAT", "识别码是 9 位数字，请检查后重输");
        if (sec.length() != 6) throw bad("RC_SEC_FORMAT", "安全码是 6 位数字");
        RemoteControlDevice self = ensureDevice(ctrl, ctrlPcDeviceId);
        if (count(failCtrlKey(self.getPcDeviceId())) >= CTRL_MAX_FAILS) {
            throw new RcException(429, "RC_TOO_MANY", "尝试次数太多，请 10 分钟后再试");
        }
        if (self.getCode().equals(code)) throw bad("RC_SELF", "这是本机的识别码，不能绑定自己");
        RemoteControlDevice host = repo.findByCode(code).orElse(null);
        if (host == null) {
            store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
            throw bad("RC_NO_SUCH", "识别码不存在");
        }
        if (!isServiceHost(host)) throw bad("RC_NO_HOST", "对方还没有开启远程被控");
        if (count(secFailKey(code)) >= SEC_MAX_FAILS) {
            throw new RcException(429, "RC_SEC_LOCKED", "安全码输错次数太多，请 10 分钟后再试");
        }
        if (!securityMatches(host, sec)) {
            store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
            store.incr(secFailKey(code), FAIL_WINDOW);
            throw bad("RC_SEC_BAD", "安全码不对");
        }
        String user = userKey(ctrl);
        RemoteControlBinding b = bindings.findByCtrlUsernameAndHostPcDeviceId(user, host.getPcDeviceId()).orElse(null);
        if (b == null) {
            b = new RemoteControlBinding();
            b.setCtrlUsername(user);
            b.setHostPcDeviceId(host.getPcDeviceId());
        }
        b.setSecurityVersion(host.getSecurityVersion());
        bindings.save(b);
        System.out.println("🖥️ [远程控制] 绑定 " + user + " → " + host.getCode());
        return bindingView(host, true);
    }

    public void unbind(User ctrl, String ctrlPcDeviceId, String codeInput) {
        ensureDevice(ctrl, ctrlPcDeviceId);
        RemoteControlDevice host = repo.findByCode(digits(codeInput)).orElse(null);
        if (host == null) return;
        bindings.findByCtrlUsernameAndHostPcDeviceId(userKey(ctrl), host.getPcDeviceId()).ifPresent(bindings::delete);
    }

    /** Hosts this controller account has bound: [{code, name, online, valid}] (valid = the host has not changed its security code since). */
    public List<Map<String, Object>> bindingList(User ctrl, String ctrlPcDeviceId) {
        ensureDevice(ctrl, ctrlPcDeviceId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (RemoteControlBinding b : bindings.findByCtrlUsernameOrderByIdDesc(userKey(ctrl))) {
            RemoteControlDevice host = repo.findByPcDeviceId(b.getHostPcDeviceId()).orElse(null);
            if (host == null) continue;
            out.add(bindingView(host, b.getSecurityVersion() == host.getSecurityVersion()));
        }
        return out;
    }

    private Map<String, Object> bindingView(RemoteControlDevice host, boolean valid) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", host.getCode());
        m.put("name", hostDisplay(host));
        m.put("online", isServiceHost(host) && store.get(hostOnlineKey(host.getPcDeviceId())) != null);
        m.put("valid", valid);
        return m;
    }

    private static String hostDisplay(RemoteControlDevice host) {
        String n = host.getHostName();
        return n != null && !n.isBlank() ? n : nz(host.getDisplayName());
    }

    private static String userKey(User u) {
        return u.getUsername().trim().toLowerCase();
    }

    // ==================== 控制端 ====================

    /** 输对方识别码 + 临时密码发起连接。成功返回 {sessionId, peerCode, peerName, iceServers}，同时给被控端推 request */
    public Map<String, Object> connect(User ctrl, String ctrlPcDeviceId, String codeInput, String passwordInput) {
        String code = digits(codeInput);
        // Spaces are only how the UI groups the digits; a permanent password may contain letters, so keep everything else
        String password = passwordInput == null ? "" : passwordInput.replaceAll("\\s", "");
        if (code.length() != 9) throw bad("RC_ID_FORMAT", "识别码是 9 位数字，请检查后重输");
        if (password.length() > 64) throw bad("RC_PW_FORMAT", "连接密码太长");

        RemoteControlDevice self = ensureDevice(ctrl, ctrlPcDeviceId);
        if (count(failCtrlKey(self.getPcDeviceId())) >= CTRL_MAX_FAILS) {
            throw new RcException(429, "RC_TOO_MANY", "尝试次数太多，请 10 分钟后再试");
        }
        if (self.getCode().equals(code)) throw bad("RC_SELF", "这是本机的识别码，不能连接自己");

        RemoteControlDevice host = repo.findByCode(code).orElse(null);
        if (host == null) {
            store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
            throw bad("RC_NO_SUCH", "识别码不存在");
        }
        final boolean service = isServiceHost(host);
        boolean consent = false;   // the person at the host has to accept this request
        boolean bound = false;
        if (!service) {
            // Old rules (a PC that never ran the host program): Phoenix main process is the host, temporary password only
            if (!password.matches("\\d{6}")) throw bad("RC_PW_FORMAT", "临时密码是 6 位数字，请检查后重输");
            if (store.get(onlineKey(host.getPcDeviceId())) == null) throw bad("RC_OFFLINE", "对方不在线");
            if (!host.isAllowIncoming()) throw bad("RC_DISABLED", "对方已关闭远程控制");
            if (!sameText(password, host.getTempPassword())) {
                store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
                if (store.incr(failHostKey(code), FAIL_WINDOW) >= HOST_MAX_FAILS) {
                    rotatePassword(host, "too_many_failures");
                }
                throw bad("RC_BAD_PASSWORD", "临时密码不对");
            }
        } else {
            if (store.get(hostOnlineKey(host.getPcDeviceId())) == null) throw bad("RC_OFFLINE", "对方不在线");
            if (!host.isAllowIncoming()) throw bad("RC_DISABLED", "对方已关闭远程控制");
            RemoteControlBinding binding = bindings.findByCtrlUsernameAndHostPcDeviceId(userKey(ctrl), host.getPcDeviceId()).orElse(null);
            bound = binding != null && binding.getSecurityVersion() == host.getSecurityVersion();
            if (!bound) {
                // Not bound: temporary or permanent password, and the host has to accept
                if (password.isEmpty()) {
                    if (binding != null) throw bad("RC_BIND_EXPIRED", "对方改了安全码，请重新绑定");
                    throw bad("RC_NOT_BOUND", "还没有绑定这台电脑：用对方的安全码绑定，或输入对方的连接密码");
                }
                if (count(hostPwFailKey(code)) >= HOST_PW_MAX_FAILS) {
                    throw new RcException(429, "RC_TOO_MANY", "这台电脑的密码被输错太多次，请 10 分钟后再试");
                }
                boolean ok = sameText(password, host.getTempPassword())
                        || (host.getPermPasswordHash() != null && encoder.matches(password, host.getPermPasswordHash()));
                if (!ok) {
                    store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
                    store.incr(hostPwFailKey(code), FAIL_WINDOW);
                    if (store.incr(failHostKey(code), FAIL_WINDOW) >= HOST_MAX_FAILS) {
                        rotatePassword(host, "too_many_failures");
                    }
                    throw bad("RC_BAD_PASSWORD", "连接密码不对");
                }
                consent = true;
            }
        }

        // 控制端上一个会话先收掉（包括「重连同一台」：收掉后对方才空出来）
        String old = store.get(ctrlKey(self.getPcDeviceId()));
        if (old != null) endSession(old, "replaced");

        String sid = UUID.randomUUID().toString().replace("-", "");
        if (!store.setIfAbsent(hostKey(host.getPcDeviceId()), sid, SESSION_TTL)) {
            throw bad("RC_BUSY", "对方正在被别人控制");
        }
        store.delete(failHostKey(code));

        Map<String, String> s = new LinkedHashMap<>();
        s.put("sessionId", sid);
        s.put("hostPc", host.getPcDeviceId());
        s.put("hostCode", host.getCode());
        // A standalone host has no account: its WebSocket identity is HOST_USER_PREFIX + pcDeviceId
        s.put("hostUser", service ? HOST_USER_PREFIX + host.getPcDeviceId() : nz(host.getUsername()));
        s.put("hostName", service ? hostDisplay(host) : nz(host.getDisplayName()));
        s.put("hostKind", service ? "service" : "main");
        s.put("consent", consent ? "1" : "0");
        s.put("ctrlPc", self.getPcDeviceId());
        s.put("ctrlCode", self.getCode());
        s.put("ctrlUser", nz(ctrl.getUsername()));
        s.put("ctrlName", nz(self.getDisplayName()));
        s.put("createdAt", String.valueOf(System.currentTimeMillis()));
        try {
            store.set(sessionKey(sid), om.writeValueAsString(s), SESSION_TTL);
        } catch (Exception e) {
            store.delete(hostKey(host.getPcDeviceId()));
            throw new RcException(500, "RC_ERROR", "连接失败，请重试");
        }
        store.set(ctrlKey(self.getPcDeviceId()), sid, SESSION_TTL);
        store.set(aliveKey(sid, ROLE_HOST), "1", ALIVE_TTL);
        store.set(aliveKey(sid, ROLE_CTRL), "1", ALIVE_TTL);

        List<Map<String, Object>> ice = iceServers(sid);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "request");
        req.put("sessionId", sid);
        req.put("peerCode", self.getCode());
        req.put("peerName", s.get("ctrlName"));
        req.put("iceServers", ice);
        req.put("consent", consent);
        notifier.send(host.getPcDeviceId(), req);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", sid);
        out.put("peerCode", host.getCode());
        out.put("peerName", s.get("hostName"));
        out.put("iceServers", ice);
        out.put("consent", consent);
        out.put("bound", bound);
        System.out.println("🖥️ [远程控制] 建立会话 " + sid + "：" + s.get("ctrlUser") + "(" + self.getCode() + ") → "
                + s.get("hostUser") + "(" + host.getCode() + ")" + (bound ? " 已绑定" : consent ? " 密码连接，等对方同意" : ""));
        return out;
    }

    /** 任一方主动结束（REST）。不是会话里的人调用无效 */
    public void end(User pc, String pcDeviceId, String sessionId) {
        Map<String, String> s = loadSession(sessionId);
        if (s == null) return;
        if (roleOf(s, pc.getUsername(), pcDeviceId) == null) throw new RcException(403, "RC_NOT_PARTY", "不是这次远程控制的参与方");
        endSession(sessionId, "bye");
    }

    // ==================== 信令（WebSocket） ====================

    /**
     * 两端发来的信令。username / pcDeviceId 取自 WebSocket 握手（不信消息体里写的）。
     * offer / answer / ice 原样转给对方（加一个 from = host / ctrl）；ping 只保活；bye 结束会话。
     */
    public void signal(String username, String pcDeviceId, Map<String, Object> msg) {
        signal(username, pcDeviceId, "main", msg);
    }

    /**
     * clientType = how the sender's WebSocket identified itself at the handshake ("main" = Phoenix logged in,
     * {@value #CLIENT_HOST} = the standalone host, verified by its device key).
     */
    public void signal(String username, String pcDeviceId, String clientType, Map<String, Object> msg) {
        if (pcDeviceId == null || pcDeviceId.isBlank() || msg == null) return;
        String sid = str(msg.get("sessionId"));
        String type = str(msg.get("type"));
        if (sid.isEmpty() || type.isEmpty()) return;
        Map<String, String> s = loadSession(sid);
        if (s == null) {
            // 会话已经没了（过期 / 对方已结束）：告诉发的人收场
            notifier.send(pcDeviceId, bye(sid, "expired"));
            return;
        }
        String role = roleOf(s, username, pcDeviceId);
        if (role == null) {
            System.out.println("🚫 [远程控制] 非参与方发信令，丢弃：session=" + sid + " user=" + username + " pc=" + pcDeviceId);
            return;
        }
        // The host of a standalone-host session speaks only over the key-verified host connection, and that
        // connection can only be the host (an account named like a host identity must not pass as one).
        boolean hostConn = CLIENT_HOST.equals(clientType);
        if (hostConn != (ROLE_HOST.equals(role) && "service".equals(s.get("hostKind")))) {
            System.out.println("🚫 [远程控制] 连接类型和角色对不上，丢弃：session=" + sid + " role=" + role + " clientType=" + clientType);
            return;
        }
        String otherRole = ROLE_HOST.equals(role) ? ROLE_CTRL : ROLE_HOST;
        String otherPc = s.get(otherRole + "Pc");

        if ("bye".equals(type)) {
            endSession(sid, "bye");
            return;
        }
        if ("reject".equals(type)) {   // the person at the host declined the request, or nobody there answered in time
            if (ROLE_HOST.equals(role)) endSession(sid, "timeout".equals(str(msg.get("why"))) ? "no_answer" : "rejected");
            return;
        }
        touch(s, role);
        if ("ping".equals(type)) {
            if (store.get(aliveKey(sid, otherRole)) == null) endSession(sid, "peer_lost");
            return;
        }
        if (!RELAY_TYPES.contains(type)) return;
        Map<String, Object> out = new LinkedHashMap<>(msg);
        out.put("from", role);
        try {
            if (om.writeValueAsString(out).length() > MAX_SIGNAL_CHARS) return;
        } catch (Exception e) {
            return;
        }
        notifier.send(otherPc, out);
    }

    // ==================== 内部 ====================

    /** 结束会话：两边都通知；被控端的临时密码换新 */
    void endSession(String sid, String reason) {
        Map<String, String> s = loadSession(sid);
        if (s == null) return;
        store.delete(sessionKey(sid));
        if (sid.equals(store.get(hostKey(s.get("hostPc"))))) store.delete(hostKey(s.get("hostPc")));
        if (sid.equals(store.get(ctrlKey(s.get("ctrlPc"))))) store.delete(ctrlKey(s.get("ctrlPc")));
        store.delete(aliveKey(sid, ROLE_HOST));
        store.delete(aliveKey(sid, ROLE_CTRL));
        notifier.send(s.get("hostPc"), bye(sid, reason));
        notifier.send(s.get("ctrlPc"), bye(sid, reason));
        repo.findByPcDeviceId(s.get("hostPc")).ifPresent(h -> rotatePassword(h, "session_ended"));
        System.out.println("🖥️ [远程控制] 会话结束 " + sid + "（" + reason + "）");
    }

    private void rotatePassword(RemoteControlDevice host, String reason) {
        host.setTempPassword(newPassword());
        repo.save(host);
        store.delete(failHostKey(host.getCode()));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "password_changed");
        m.put("reason", reason);
        notifier.send(host.getPcDeviceId(), m);
    }

    private void touch(Map<String, String> s, String role) {
        String sid = s.get("sessionId");
        store.expire(sessionKey(sid), SESSION_TTL);
        store.expire(hostKey(s.get("hostPc")), SESSION_TTL);
        store.expire(ctrlKey(s.get("ctrlPc")), SESSION_TTL);
        store.set(aliveKey(sid, role), "1", ALIVE_TTL);
    }

    private static String roleOf(Map<String, String> s, String username, String pcDeviceId) {
        if (username == null || pcDeviceId == null) return null;
        if (pcDeviceId.equals(s.get("hostPc")) && username.equalsIgnoreCase(s.get("hostUser"))) return ROLE_HOST;
        if (pcDeviceId.equals(s.get("ctrlPc")) && username.equalsIgnoreCase(s.get("ctrlUser"))) return ROLE_CTRL;
        return null;
    }

    private Map<String, String> loadSession(String sid) {
        if (sid == null || sid.isBlank() || sid.length() > 64) return null;
        String json = store.get(sessionKey(sid));
        if (json == null) return null;
        try {
            return om.readValue(json, new TypeReference<Map<String, String>>() { });
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, Object> bye(String sid, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "bye");
        m.put("sessionId", sid);
        m.put("reason", reason);
        return m;
    }

    /**
     * 这台电脑的记录，没有就分配识别码。必须是 PC 账号，且这台电脑登记在这个账号的设备列表里
     * （登录时自动登记；被总后台禁止登录的不行）——防止拿别人的 pcDeviceId 来冒充。
     */
    private RemoteControlDevice ensureDevice(User pc, String pcDeviceId) {
        String id = pcDeviceId == null ? "" : pcDeviceId.trim();
        if (pc == null || pc.getUserType() != UserType.VIP_CONTROL) throw new RcException(403, "RC_NOT_PC", "只有 PC 账号可以使用远程控制");
        if (id.isEmpty() || id.length() > 128) throw bad("RC_NO_DEVICE", "缺少电脑设备号");
        PcAccountDevice owned = accountDevices.findByUserIdAndPcDeviceId(pc.getId(), id).orElse(null);
        if (owned == null || owned.isBanned()) {
            throw new RcException(403, "RC_NOT_OWNER", "这台电脑没有登记在当前账号下，请重新登录后再试");
        }
        String display = displayName(owned.getRemark(), pc.getUsername());
        RemoteControlDevice dev = repo.findByPcDeviceId(id).orElse(null);
        if (dev == null) {
            dev = new RemoteControlDevice();
            dev.setPcDeviceId(id);
            dev.setAllowIncoming(false);
            dev.setTempPassword(newPassword());
            dev.setUsername(pc.getUsername());
            dev.setDisplayName(display);
            return saveWithNewCode(dev, id);
        }
        if (!pc.getUsername().equals(dev.getUsername()) || !display.equals(dev.getDisplayName())) {
            dev.setUsername(pc.getUsername());
            dev.setDisplayName(display);
            dev = repo.save(dev);
        }
        return dev;
    }

    /** Give a new row an unused ID and save it. A concurrent request may have created the row first: then return that one. */
    private RemoteControlDevice saveWithNewCode(RemoteControlDevice dev, String pcDeviceId) {
        for (int i = 0; i < 20; i++) {
            String code = newCode();
            if (repo.existsByCode(code)) continue;
            dev.setCode(code);
            try {
                return repo.save(dev);
            } catch (DataIntegrityViolationException e) {
                // 并发：别的请求刚给这台电脑建了行，或刚好撞了识别码
                RemoteControlDevice other = repo.findByPcDeviceId(pcDeviceId).orElse(null);
                if (other != null) return other;
            }
        }
        throw new RcException(500, "RC_ERROR", "分配识别码失败，请重试");
    }

    /** Computer name reported by the host program: printable, at most 40 characters. */
    static String cleanName(String name) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}<>\"'&]", "").trim();
        return n.length() > 40 ? n.substring(0, 40) : n;
    }

    static String sha256Hex(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** 给对方看的名字：有备注用备注；没有就把账号打码（ab***z），不把完整登录账号交给对方 */
    static String displayName(String remark, String username) {
        String r = remark == null ? "" : remark.trim();
        if (!r.isEmpty()) return r.length() > 100 ? r.substring(0, 100) : r;
        String u = username == null ? "" : username.trim();
        if (u.length() <= 3) return u.isEmpty() ? "" : u.charAt(0) + "***";
        return u.substring(0, 2) + "***" + u.substring(u.length() - 1);
    }

    /**
     * 打洞 / 中转节点。总后台勾了 ToDesk 的节点（节点上的 coturn，3478）每台给两条：打洞用的 stun，
     * 和打不通时兜底的 turn（带这次会话专用、有时效的账号）；最后是公共 STUN 兜底。
     * 两台电脑优先直连，直连不通才会真的走 turn。账号不写日志。
     */
    List<Map<String, Object>> iceServers(String sessionId) {
        List<Map<String, Object>> out = new ArrayList<>();
        String tag = sessionId == null ? "rc" : sessionId.substring(0, Math.min(12, sessionId.length()));
        for (String host : todeskNodes.hosts()) {
            out.add(Map.of("urls", List.of("stun:" + host + ":" + TodeskTurnService.PORT)));
            out.add(todeskTurn.turnServer(host, tag));
        }
        out.add(Map.of("urls", List.of("stun:stun.qq.com:3478")));
        out.add(Map.of("urls", List.of("stun:stun.l.google.com:19302")));
        return out;
    }

    private String newPassword() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    private String newCode() {
        return String.valueOf(100_000_000 + random.nextInt(900_000_000));
    }

    private long count(String key) {
        String v = store.get(key);
        try {
            return v == null ? 0 : Long.parseLong(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean sameText(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static RcException bad(String code, String message) {
        return new RcException(400, code, message);
    }

    private static String digits(String s) { return s == null ? "" : s.replaceAll("\\D", ""); }
    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private static String nz(String s) { return s == null ? "" : s; }

    static String sessionKey(String sid) { return "rc:session:" + sid; }
    static String hostKey(String pc) { return "rc:host:" + pc; }
    static String ctrlKey(String pc) { return "rc:ctrl:" + pc; }
    static String aliveKey(String sid, String role) { return "rc:alive:" + sid + ":" + role; }
    static String failHostKey(String code) { return "rc:fail:host:" + code; }
    static String failCtrlKey(String pc) { return "rc:fail:ctrl:" + pc; }
    /** PC 主进程 WebSocket 在线标记（握手时写、断开时删，见 AuthHandshakeInterceptor） */
    static String onlineKey(String pc) { return "pc:online:main:" + pc; }
    /** Standalone host online mark (set at its handshake, refreshed by "hello", removed when its latest connection closes). */
    static String hostOnlineKey(String pc) { return "rc:hostonline:" + pc; }
    static String hostConnKey(String pc) { return "rc:hostconn:" + pc; }
    static String secFailKey(String code) { return "rc:fail:sec:" + code; }
    static String hostPwFailKey(String code) { return "rc:fail:hostpw:" + code; }
}
