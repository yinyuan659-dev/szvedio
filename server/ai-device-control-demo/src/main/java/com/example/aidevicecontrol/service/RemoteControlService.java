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
 * PC 远程控制（ToDesk 式）：识别码 + 设备保护密码绑定 / 临时密码 / 请求对方同意 + 信令转发。画面和键鼠走两台电脑之间的 WebRTC，不经过这里。
 *
 * <pre>
 * 被控端（host）  不用账号：pcDeviceId + 设备密钥（hostKey，只存哈希，第一次用时记下）。hostRegister → 拿到识别码；
 *                allow = 「允许别人远程控制本机」。自己的一条 WebSocket（clientType=rchost）连着并定时 hello = 在线。
 * 控制端（ctrl）  要登录。connect(对方识别码, 临时密码或留空) → 校验通过建会话，给 host 推 request，
 *                两边各拿到 sessionId + iceServers
 * 两边           /app/rc/signal {sessionId, type: offer / answer / ice} 互相转发；ping 保活；bye 结束
 * </pre>
 *
 * 规则：
 * <ul>
 *   <li><b>保护密码</b>：跟着<b>这台电脑</b>（识别码）走，和 PC 登录账号的二级密码是两回事，没登录也能设置、能用。
 *       没有默认值，要在那台电脑上自己设置；库里只存哈希。改它要先输原来的。</li>
 *   <li><b>绑定</b>：输对「识别码 + 对方的保护密码」，对方没设置过就不能绑定。绑定后连它不用密码、不用对方同意，
 *       <b>也不受「允许别人远程」开关限制</b>。解绑也要输对保护密码。对方改了保护密码，绑定自动失效（对比 security_stamp）；
 *       那台电脑登录什么账号、换不换账号都不影响绑定。</li>
 *   <li><b>临时密码</b>：每台被控电脑一个，随机 6 位数字，显示在它自己屏幕上。没绑定的人输对就能直接控制，不用同意；
 *       用完一次（会话结束）自动换，被连着输错 {@value #HOST_PW_MAX_FAILS} 次也换。<b>在被控电脑上手动换要输保护密码</b>。</li>
 *   <li><b>只输识别码</b>：给对方弹框，<b>那台电脑上有人点「同意」才连上</b>（request 里 consent=true）。</li>
 *   <li>临时密码和请求同意都受「允许别人远程」开关限制（默认开）。</li>
 *   <li>一台电脑同一时间只能被一个人控制；控制端再连别人，先结束自己上一个会话。</li>
 *   <li>一台被控电脑 10 分钟内被输错临时密码 {@value #HOST_PW_MAX_FAILS} 次、或保护密码被输错 {@value #SEC_MAX_FAILS} 次，
 *       这 10 分钟内对应的操作一律拒绝（密码对了也要等）。别人远程输错和本机自己输错分开计，外人不能把本机锁住。</li>
 *   <li>一台控制端 10 分钟内输错 / 输了不存在的识别码 {@value #CTRL_MAX_FAILS} 次，10 分钟内不能再连（防挨个试）。</li>
 *   <li>请求同意也限次数：一个控制端 10 分钟 {@value #ASK_CTRL_MAX} 次、一台被控电脑 {@value #ASK_HOST_MAX} 次，免得被人反复弹框。</li>
 *   <li>会话靠两边各自 20 秒一次的 ping 保活：一边 {@link #ALIVE_TTL} 没 ping，另一边下次 ping 时会话结束；
 *       两边都没了就等 {@link #SESSION_TTL} 自己过期。</li>
 *   <li>发信令的人必须是会话里登记的那台电脑 + 那个身份，其余一律丢弃；被控端只能从密钥验证过的那条连接说话。</li>
 * </ul>
 *
 * <p>2026-12-24 改成现在的规则：去掉了永久密码和单独的 6 位安全码（默认都是 888888；列还在库里，不再读写）。</p>
 */
@Service
public class RemoteControlService {

    public static final int CTRL_MAX_FAILS = 10;
    /** Wrong protection passwords against one host / wrong temporary passwords against one host within the window before it locks. */
    public static final int SEC_MAX_FAILS = 5;
    public static final int HOST_PW_MAX_FAILS = 10;
    /** "Please let me in" prompts within the window: from one controller / shown on one host. */
    public static final int ASK_CTRL_MAX = 10;
    public static final int ASK_HOST_MAX = 20;
    /** WebSocket "username" of a standalone host: this prefix + pcDeviceId (not a real account). */
    public static final String HOST_USER_PREFIX = "rchost:";
    public static final String CLIENT_HOST = "rchost";
    static final Duration HOST_ONLINE_TTL = Duration.ofSeconds(180);
    static final Duration HOST_CONN_TTL = Duration.ofHours(24);
    static final int NEW_HOSTS_PER_IP_PER_HOUR = 30;
    static final Duration FAIL_WINDOW = Duration.ofMinutes(10);
    static final Duration SESSION_TTL = Duration.ofSeconds(90);
    static final Duration ALIVE_TTL = Duration.ofSeconds(60);
    static final Duration TEMP_USED_TTL = Duration.ofDays(30);

    /** 可以互相转发的信令。restart = 控制端发现画面断了，请被控端重新建连接（会话不变、不用再输密码） */
    private static final Set<String> RELAY_TYPES = Set.of("offer", "answer", "ice", "restart");
    /** 一条信令的大小上限（SDP 一般几 KB） */
    static final int MAX_SIGNAL_CHARS = 64 * 1024;
    public static final int MAX_SIGNAL_BYTES = 4 * MAX_SIGNAL_CHARS;

    public static final String ROLE_HOST = "host";
    public static final String ROLE_CTRL = "ctrl";
    /** How a session got in (kept in the session as "auth"). */
    static final String AUTH_BOUND = "bound";
    static final String AUTH_TEMP = "temp";
    static final String AUTH_ASK = "ask";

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
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final ObjectMapper om = new ObjectMapper();
    private final SecureRandom random = new SecureRandom();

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
     * What the host itself is shown (it proved itself with its key). The temporary password is shown on its own screen;
     * protect = whether this PC's protection password has been set: set / unset (the password itself is never sent back).
     */
    private Map<String, Object> hostView(RemoteControlDevice dev) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", dev.getCode());
        m.put("allow", dev.isAllowIncoming());
        m.put("tempPassword", dev.getTempPassword());
        m.put("protect", dev.getProtectPasswordHash() == null ? "unset" : "set");
        String sid = store.get(hostKey(dev.getPcDeviceId()));
        Map<String, String> s = sid == null ? null : loadSession(sid);
        if (s != null) {
            m.put("incoming", Map.of("sessionId", sid, "peerCode", s.get("ctrlCode"), "peerName", s.get("ctrlName")));
        }
        return m;
    }

    // ==================== Standalone host (no account: pcDeviceId + device key) ====================

    /**
     * The host registers / fetches its ID. First call for a PC stores the key (trust on first use); later calls
     * must present the same key. allow null = leave the switch as it is (a PC registering as a host for the
     * first time starts with the switch on). Turning the switch off ends a session in progress, unless the
     * controller is bound (the switch does not apply to those).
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
            dev.setHostKeyHash(keyHash);
            dev.setHostName(hostName);
            dev.setTempPassword(newTempPassword());
            dev = saveWithNewCode(dev, id);
        } else if (dev.getHostKeyHash() == null) {
            dev.setHostKeyHash(keyHash);
            dev.setAllowIncoming(allow == null || allow);
            changed = true;
        } else if (!sameText(keyHash, dev.getHostKeyHash())) {
            throw new RcException(403, "RC_HOST_AUTH", "这台电脑的被控端密钥对不上");
        }
        if (allow != null && allow != dev.isAllowIncoming()) {
            dev.setAllowIncoming(allow);
            changed = true;
        }
        if (!hostName.isEmpty() && !hostName.equals(dev.getHostName())) {
            dev.setHostName(hostName);
            changed = true;
        }
        if (dev.getTempPassword() == null || usedTempLeftOver(id)) {
            dev.setTempPassword(newTempPassword());
            store.delete(tempUsedKey(id));
            changed = true;
        }
        if (changed) dev = repo.save(dev);
        if (!dev.isAllowIncoming()) {
            String sid = store.get(hostKey(dev.getPcDeviceId()));
            Map<String, String> s = sid == null ? null : loadSession(sid);
            if (s != null && !AUTH_BOUND.equals(s.get("auth"))) endSession(sid, "host_disabled");
        }
        return hostView(dev);
    }

    /** A new temporary password (the person at the host asked for one): needs this PC's protection password. */
    public Map<String, Object> hostRefreshPassword(String pcDeviceId, String hostKey, String protection) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        if (dev.getProtectPasswordHash() == null) throw bad("RC_SEC_UNSET", "请先设置本机的保护密码");
        checkLocalProtection(dev, protection);
        dev.setTempPassword(newTempPassword());
        store.delete(hostPwFailKey(dev.getCode()));
        store.delete(tempUsedKey(dev.getPcDeviceId()));
        return hostView(repo.save(dev));
    }

    /**
     * Set this PC's protection password (current is not needed the first time), or change it (current must be right).
     * A changed password makes every binding made with the old one invalid.
     */
    public Map<String, Object> hostSetProtection(String pcDeviceId, String hostKey, String current, String next) {
        RemoteControlDevice dev = hostDevice(pcDeviceId, hostKey);
        String pw = next == null ? "" : next.trim();
        if (!pw.matches(PROTECT_FORMAT)) throw bad("RC_SEC_FORMAT", "保护密码是 6–20 位字母或数字");
        if (pw.chars().distinct().count() == 1) throw bad("RC_SEC_WEAK", "保护密码太简单，不能全是同一个字符");
        if (dev.getProtectPasswordHash() != null) checkLocalProtection(dev, current);
        dev.setProtectPasswordHash(encoder.encode(pw));
        System.out.println("🖥️ [远程控制] 本机设置了保护密码 " + dev.getCode());
        return hostView(repo.save(dev));
    }

    /** Used up, or guessed at too often. The host is only told that it changed: it fetches the new one with its key. */
    private void rotateTempPassword(String hostPc) {
        repo.findByPcDeviceId(hostPc).ifPresent(dev -> {
            dev.setTempPassword(newTempPassword());
            repo.save(dev);
            store.delete(tempUsedKey(hostPc));
            notifier.send(hostPc, Map.of("type", "password_changed"));
        });
    }

    /**
     * The current temporary password already let someone in, and that session is gone without having been ended
     * properly (both PCs vanished, it expired by itself): the password still has to be replaced.
     */
    private boolean usedTempLeftOver(String hostPc) {
        String sid = store.get(tempUsedKey(hostPc));
        return sid != null && loadSession(sid) == null;
    }

    private String newTempPassword() {
        return String.format("%06d", random.nextInt(1_000_000));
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

    // ----- 保护密码：跟着被控电脑走，和登录账号无关 -----

    static final String PROTECT_FORMAT = "[A-Za-z0-9]{6,20}";

    /**
     * 「被控电脑 + 它的保护密码 + 控制端账号」的指纹；没设置保护密码时为 null。绑定时记下，之后对不上就失效。
     * 控制端用 id 不用名字：账号改名 / 删掉后别人又用了这个名字，不能接着用人家的绑定。
     */
    private static String stamp(RemoteControlDevice host, User ctrl) {
        if (host.getProtectPasswordHash() == null) return null;
        return sha256Hex(host.getPcDeviceId() + "|" + host.getProtectPasswordHash() + "|" + ctrl.getId());
    }

    private static boolean stillBound(RemoteControlBinding b, RemoteControlDevice host, User ctrl) {
        if (b == null || b.getSecurityStamp() == null) return false;
        return sameText(b.getSecurityStamp(), stamp(host, ctrl));
    }

    private boolean protectionMatches(RemoteControlDevice host, String password) {
        return password != null && !password.isBlank() && encoder.matches(password.trim(), host.getProtectPasswordHash());
    }

    /** 控制端输的（绑定 / 解绑）：不对就抛错并计数 */
    private void checkProtection(RemoteControlDevice self, RemoteControlDevice host, String password) {
        checkProtection(host, password, secFailKey(host.getPcDeviceId()), failCtrlKey(self.getPcDeviceId()));
    }

    /** 被控电脑上自己输的（换临时密码 / 改保护密码）：次数单独计 */
    private void checkLocalProtection(RemoteControlDevice host, String password) {
        checkProtection(host, password, secLocalFailKey(host.getPcDeviceId()), null);
    }

    private void checkProtection(RemoteControlDevice host, String password, String failKey, String alsoCount) {
        if (count(failKey) >= SEC_MAX_FAILS) {
            throw new RcException(429, "RC_SEC_LOCKED", "保护密码输错次数太多，请 10 分钟后再试");
        }
        if (!protectionMatches(host, password)) {
            if (alsoCount != null) store.incr(alsoCount, FAIL_WINDOW);
            store.incr(failKey, FAIL_WINDOW);
            throw bad("RC_SEC_BAD", "保护密码不对");
        }
    }

    private void checkCtrlNotLocked(RemoteControlDevice self) {
        if (count(failCtrlKey(self.getPcDeviceId())) >= CTRL_MAX_FAILS) {
            throw new RcException(429, "RC_TOO_MANY", "尝试次数太多，请 10 分钟后再试");
        }
    }

    // ==================== Binding (controller account ↔ host) ====================

    /** Bind this controller account to a host: host's ID + host's protection password. */
    public Map<String, Object> bind(User ctrl, String ctrlPcDeviceId, String codeInput, String securityInput) {
        String code = digits(codeInput);
        String password = securityInput == null ? "" : securityInput.trim();
        if (code.length() != 9) throw bad("RC_ID_FORMAT", "识别码是 9 位数字，请检查后重输");
        if (!password.matches(PROTECT_FORMAT)) throw bad("RC_SEC_FORMAT", "保护密码是 6–20 位字母或数字");
        RemoteControlDevice self = ensureDevice(ctrl, ctrlPcDeviceId);
        checkCtrlNotLocked(self);
        if (self.getCode().equals(code)) throw bad("RC_SELF", "这是本机的识别码，不能绑定自己");
        RemoteControlDevice host = repo.findByCode(code).orElse(null);
        if (host == null) {
            store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
            throw bad("RC_NO_SUCH", "识别码不存在");
        }
        if (!isServiceHost(host)) throw bad("RC_NO_HOST", "对方还没有开启远程被控");
        if (host.getProtectPasswordHash() == null) throw bad("RC_SEC_OFF", "对方还没设置保护密码，不能绑定。请对方先在那台电脑上设置");
        checkProtection(self, host, password);
        String user = userKey(ctrl);
        RemoteControlBinding b = bindings.findByCtrlUsernameAndHostPcDeviceId(user, host.getPcDeviceId()).orElse(null);
        if (b == null) {
            b = new RemoteControlBinding();
            b.setCtrlUsername(user);
            b.setHostPcDeviceId(host.getPcDeviceId());
        }
        b.setSecurityStamp(stamp(host, ctrl));
        bindings.save(b);
        System.out.println("🖥️ [远程控制] 绑定 " + user + " → " + host.getCode());
        return bindingView(host, true);
    }

    /** Unbinding needs the host's protection password too. A binding that no longer counts can just be removed. */
    public void unbind(User ctrl, String ctrlPcDeviceId, String codeInput, String securityInput) {
        RemoteControlDevice self = ensureDevice(ctrl, ctrlPcDeviceId);
        RemoteControlDevice host = repo.findByCode(digits(codeInput)).orElse(null);
        if (host == null) return;
        RemoteControlBinding b = bindings.findByCtrlUsernameAndHostPcDeviceId(userKey(ctrl), host.getPcDeviceId()).orElse(null);
        if (b == null) return;
        if (stillBound(b, host, ctrl)) {
            checkCtrlNotLocked(self);
            checkProtection(self, host, securityInput);
        }
        bindings.delete(b);
        System.out.println("🖥️ [远程控制] 解绑 " + userKey(ctrl) + " → " + host.getCode());
    }

    /** Hosts this controller account has bound: [{code, name, online, valid}] (valid = the host still has the protection password it was bound with). */
    public List<Map<String, Object>> bindingList(User ctrl, String ctrlPcDeviceId) {
        ensureDevice(ctrl, ctrlPcDeviceId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (RemoteControlBinding b : bindings.findByCtrlUsernameOrderByIdDesc(userKey(ctrl))) {
            RemoteControlDevice host = repo.findByPcDeviceId(b.getHostPcDeviceId()).orElse(null);
            if (host == null) continue;
            out.add(bindingView(host, stillBound(b, host, ctrl)));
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

    /**
     * 发起连接。已绑定的：直接连，不看密码、不看对方的开关。没绑定的：带对方的临时密码 = 直接连；不带 = 请对方点同意。
     * 成功返回 {sessionId, peerCode, peerName, iceServers, consent, bound}，同时给被控端推 request。
     */
    public Map<String, Object> connect(User ctrl, String ctrlPcDeviceId, String codeInput, String passwordInput) {
        String code = digits(codeInput);
        // Spaces are only how the UI groups the digits
        String password = passwordInput == null ? "" : passwordInput.replaceAll("\\s", "");
        if (code.length() != 9) throw bad("RC_ID_FORMAT", "识别码是 9 位数字，请检查后重输");
        if (password.length() > 64) throw bad("RC_PW_FORMAT", "临时密码是 6 位数字");

        RemoteControlDevice self = ensureDevice(ctrl, ctrlPcDeviceId);
        checkCtrlNotLocked(self);
        if (self.getCode().equals(code)) throw bad("RC_SELF", "这是本机的识别码，不能连接自己");

        RemoteControlDevice host = repo.findByCode(code).orElse(null);
        if (host == null) {
            store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
            throw bad("RC_NO_SUCH", "识别码不存在");
        }
        // A PC that only ever logged in as a controller has a row (its own ID) but is not a host
        if (!isServiceHost(host)) throw bad("RC_NO_HOST", "对方还没有开启远程被控");
        if (store.get(hostOnlineKey(host.getPcDeviceId())) == null) throw bad("RC_OFFLINE", "对方不在线");
        RemoteControlBinding binding = bindings.findByCtrlUsernameAndHostPcDeviceId(userKey(ctrl), host.getPcDeviceId()).orElse(null);
        final boolean bound = stillBound(binding, host, ctrl);
        // Bound: the owner of that PC gave out its protection password, so neither the switch nor a prompt applies.
        // Everyone else is subject to the switch, and gets in with the temporary password or with the consent of
        // the person at that PC. Consent is the only gate when no password is given: never skip it.
        if (!bound && !host.isAllowIncoming()) throw bad("RC_DISABLED", "对方已关闭远程控制");
        final boolean consent = !bound && password.isEmpty();
        if (!bound && !consent) {
            if (usedTempLeftOver(host.getPcDeviceId())) {
                rotateTempPassword(host.getPcDeviceId());
                host = repo.findByCode(code).orElse(host);
            }
            if (count(hostPwFailKey(code)) >= HOST_PW_MAX_FAILS) {
                throw new RcException(429, "RC_TOO_MANY", "这台电脑的临时密码被输错太多次，请 10 分钟后再试");
            }
            if (!sameText(password, host.getTempPassword())) {
                store.incr(failCtrlKey(self.getPcDeviceId()), FAIL_WINDOW);
                if (store.incr(hostPwFailKey(code), FAIL_WINDOW) == HOST_PW_MAX_FAILS) rotateTempPassword(host.getPcDeviceId());
                throw bad("RC_BAD_PASSWORD", "临时密码不对");
            }
        }
        if (consent && (store.incr(askKey("ctrl", self.getPcDeviceId()), FAIL_WINDOW) > ASK_CTRL_MAX
                || store.incr(askKey("host", host.getPcDeviceId()), FAIL_WINDOW) > ASK_HOST_MAX)) {
            throw new RcException(429, "RC_TOO_MANY", "请求太频繁，请 10 分钟后再试");
        }

        // 控制端上一个会话先收掉（包括「重连同一台」：收掉后对方才空出来）
        String old = store.get(ctrlKey(self.getPcDeviceId()));
        if (old != null) endSession(old, "replaced");

        // 有人只是在请求、那边还没点同意：不能占着位子把有绑定 / 有密码的人挡在外面
        String waiting = consent ? null : store.get(hostKey(host.getPcDeviceId()));
        if (waiting != null && store.get(acceptedKey(waiting)) == null) {
            Map<String, String> w = loadSession(waiting);
            if (w != null && AUTH_ASK.equals(w.get("auth"))) endSession(waiting, "host_busy");
        }

        String sid = UUID.randomUUID().toString().replace("-", "");
        if (!store.setIfAbsent(hostKey(host.getPcDeviceId()), sid, SESSION_TTL)) {
            throw bad("RC_BUSY", "对方正在被别人控制");
        }

        Map<String, String> s = new LinkedHashMap<>();
        s.put("sessionId", sid);
        s.put("hostPc", host.getPcDeviceId());
        s.put("hostCode", host.getCode());
        // A host has no account: its WebSocket identity is HOST_USER_PREFIX + pcDeviceId
        s.put("hostUser", HOST_USER_PREFIX + host.getPcDeviceId());
        s.put("hostName", hostDisplay(host));
        s.put("consent", consent ? "1" : "0");
        s.put("auth", bound ? AUTH_BOUND : consent ? AUTH_ASK : AUTH_TEMP);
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
        if (AUTH_TEMP.equals(s.get("auth"))) store.set(tempUsedKey(host.getPcDeviceId()), sid, TEMP_USED_TTL);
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
        req.put("bound", bound);   // the host's switch does not apply to a bound controller
        notifier.send(host.getPcDeviceId(), req);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", sid);
        out.put("peerCode", host.getCode());
        out.put("peerName", s.get("hostName"));
        out.put("iceServers", ice);
        out.put("consent", consent);
        out.put("bound", bound);
        System.out.println("🖥️ [远程控制] 建立会话 " + sid + "：" + s.get("ctrlUser") + "(" + self.getCode() + ") → "
                + s.get("hostUser") + "(" + host.getCode() + ")" + (bound ? " 已绑定" : consent ? " 等对方同意" : " 临时密码"));
        return out;
    }

    /** 控制端主动结束（REST；被控端用 hostEnd）。不是会话里的人调用无效 */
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
     * {@value #CLIENT_HOST} = the host, verified by its device key).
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
        // The host speaks only over the key-verified host connection, and that connection can only be the host
        // (an account named like a host identity must not pass as one).
        boolean hostConn = CLIENT_HOST.equals(clientType);
        if (hostConn != ROLE_HOST.equals(role)) {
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
        // The host's first offer is its "accept"
        if ("offer".equals(type) && AUTH_ASK.equals(s.get("auth"))) store.set(acceptedKey(sid), "1", HOST_CONN_TTL);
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

    /** 结束会话：两边都通知 */
    void endSession(String sid, String reason) {
        Map<String, String> s = loadSession(sid);
        if (s == null) return;
        store.delete(sessionKey(sid));
        if (sid.equals(store.get(hostKey(s.get("hostPc"))))) store.delete(hostKey(s.get("hostPc")));
        if (sid.equals(store.get(ctrlKey(s.get("ctrlPc"))))) store.delete(ctrlKey(s.get("ctrlPc")));
        store.delete(aliveKey(sid, ROLE_HOST));
        store.delete(aliveKey(sid, ROLE_CTRL));
        store.delete(acceptedKey(sid));
        notifier.send(s.get("hostPc"), bye(sid, reason));
        notifier.send(s.get("ctrlPc"), bye(sid, reason));
        System.out.println("🖥️ [远程控制] 会话结束 " + sid + "（" + reason + "）");
        if (AUTH_TEMP.equals(s.get("auth"))) rotateTempPassword(s.get("hostPc"));   // 临时密码用一次就换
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
     * 控制端这台电脑的记录，没有就分配识别码（给对方显示「谁在控制」用；光有这一行不算被控端）。
     * 必须是 PC 账号，且这台电脑登记在这个账号的设备列表里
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
    static String failCtrlKey(String pc) { return "rc:fail:ctrl:" + pc; }
    /** Host online mark (set at its handshake, refreshed by "hello", removed when its latest connection closes). */
    static String hostOnlineKey(String pc) { return "rc:hostonline:" + pc; }
    static String hostConnKey(String pc) { return "rc:hostconn:" + pc; }
    /** Protection password guessed at by controllers / entered wrong at the host itself. */
    static String secFailKey(String hostPc) { return "rc:fail:sec:" + hostPc; }
    static String secLocalFailKey(String hostPc) { return "rc:fail:seclocal:" + hostPc; }
    /** Session that got in with the current temporary password. */
    static String tempUsedKey(String pc) { return "rc:tempused:" + pc; }
    static String acceptedKey(String sid) { return "rc:accepted:" + sid; }
    static String askKey(String side, String pc) { return "rc:ask:" + side + ":" + pc; }
    static String hostPwFailKey(String code) { return "rc:fail:hostpw:" + code; }
}
