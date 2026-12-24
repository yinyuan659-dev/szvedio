package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import com.example.aidevicecontrol.entity.RemoteControlDevice;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.RemoteControlDeviceRepository;
import com.example.aidevicecontrol.service.RemoteControlService.RcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * PC 远程控制后端的通用规则：识别码 / 连接许可 / 信令转发 / 会话收场。
 * 这里的控制端都没绑定，用对方的临时密码连；绑定、保护密码、请求同意、开关这些见 RemoteControlHostTest。
 */
class RemoteControlServiceTest {

    /** 内存版短期状态；expireNow 模拟 Redis 键过期 */
    static class MemStore implements RcStateStore {
        final Map<String, String> m = new HashMap<>();
        public String get(String k) { return m.get(k); }
        public void set(String k, String v, Duration ttl) { m.put(k, v); }
        public boolean setIfAbsent(String k, String v, Duration ttl) { return m.putIfAbsent(k, v) == null; }
        public void delete(String k) { m.remove(k); }
        public long incr(String k, Duration ttl) {
            long n = Long.parseLong(m.getOrDefault(k, "0")) + 1;
            m.put(k, String.valueOf(n));
            return n;
        }
        public void expire(String k, Duration ttl) { }
        void expireNow(String k) { m.remove(k); }
    }

    record Sent(String pc, Map<String, Object> msg) { }

    static final String HOST_PC = "PC_HOST0001";
    static final String CTRL_PC = "PC_CTRL0001";
    static final String OTHER_PC = "PC_OTHER001";
    static final String KEY = "k".repeat(40);
    static final String IP = "1.2.3.4";
    /** 被控端在信令里的身份（它没有账号）和它那条连接的类型 */
    static final String HOST_USER = RemoteControlService.HOST_USER_PREFIX + HOST_PC;
    static final String HOST_CONN = RemoteControlService.CLIENT_HOST;
    /** 被控端的临时密码：固定成这个，测试好写（线上是随机的，用完会换） */
    static final String PW = "135790";

    MemStore store;
    List<Sent> sent;
    Map<String, RemoteControlDevice> rows;
    PcAccountDeviceRepository accountDevices;
    TodeskNodeService nodes;
    RemoteControlService svc;
    User ctrlUser, otherUser;

    static User pcUser(long id, String name) {
        User u = new User();
        u.setId(id);
        u.setUsername(name);
        u.setUserType(UserType.VIP_CONTROL);
        return u;
    }

    void own(User u, String pc, String remark) {
        PcAccountDevice d = new PcAccountDevice(u, pc, "login");
        d.setRemark(remark);
        when(accountDevices.findByUserIdAndPcDeviceId(u.getId(), pc)).thenReturn(Optional.of(d));
    }

    @BeforeEach
    void setUp() {
        store = new MemStore();
        sent = new ArrayList<>();
        rows = new LinkedHashMap<>();
        RemoteControlDeviceRepository repo = mock(RemoteControlDeviceRepository.class);
        when(repo.save(any(RemoteControlDevice.class))).thenAnswer(inv -> {
            RemoteControlDevice d = inv.getArgument(0);
            rows.put(d.getPcDeviceId(), d);
            return d;
        });
        when(repo.findByPcDeviceId(anyString())).thenAnswer(inv -> Optional.ofNullable(rows.get((String) inv.getArgument(0))));
        when(repo.findByCode(anyString())).thenAnswer(inv -> rows.values().stream()
                .filter(d -> d.getCode().equals(inv.getArgument(0))).findFirst());
        when(repo.existsByCode(anyString())).thenAnswer(inv -> rows.values().stream()
                .anyMatch(d -> d.getCode().equals(inv.getArgument(0))));
        accountDevices = mock(PcAccountDeviceRepository.class);
        when(accountDevices.findByUserIdAndPcDeviceId(anyLong(), anyString())).thenReturn(Optional.empty());
        nodes = mock(TodeskNodeService.class);
        when(nodes.hosts()).thenReturn(List.of());
        TodeskTurnService turn = mock(TodeskTurnService.class);
        when(turn.turnServer(anyString(), anyString())).thenAnswer(inv -> Map.of(
                "urls", List.of("turn:" + inv.getArgument(0) + ":3478?transport=udp"),
                "username", "9999999999:" + inv.getArgument(1), "credential", "cred"));
        // 没人绑定过任何电脑（mock 默认查不到绑定）
        svc = new RemoteControlService(repo, accountDevices, store, (pc, msg) -> sent.add(new Sent(pc, msg)), nodes, turn,
                mock(com.example.aidevicecontrol.repository.RemoteControlBindingRepository.class),
                mock(com.example.aidevicecontrol.repository.UserRepository.class), RemoteControlHostTest.pcSecurity());

        ctrlUser = pcUser(2, "kefu01");
        otherUser = pcUser(3, "zhangsan");
        own(ctrlUser, CTRL_PC, null);
        own(otherUser, OTHER_PC, null);
    }

    // ---------- 小工具 ----------

    /** 被控端登记（开关开着）、它自己的信令连接连上 */
    Map<String, Object> hostOnlineAllowed() {
        Map<String, Object> h = svc.hostRegister(HOST_PC, KEY, "老王的电脑", true, IP, null);
        svc.hostConnected(HOST_PC);
        rows.get(HOST_PC).setTempPassword(PW);
        return h;
    }

    String connectOk() {
        Map<String, Object> h = hostOnlineAllowed();
        sent.clear();
        return (String) svc.connect(ctrlUser, CTRL_PC, (String) h.get("code"), PW).get("sessionId");
    }

    String errCode(Runnable r) {
        return assertThrows(RcException.class, r::run).getCode();
    }

    List<Map<String, Object>> sentTo(String pc, String type) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Sent s : sent) if (s.pc().equals(pc) && type.equals(s.msg().get("type"))) out.add(s.msg());
        return out;
    }

    static Map<String, Object> sig(String sid, String type) {
        Map<String, Object> m = new HashMap<>();
        m.put("sessionId", sid);
        m.put("type", type);
        return m;
    }

    // ---------- 控制端这台电脑自己的记录 ----------

    @Test
    void controllerGetsAStableCodeButIsNotAHost() {
        svc.bindingList(ctrlUser, CTRL_PC);
        String code = rows.get(CTRL_PC).getCode();
        assertTrue(code.matches("[1-9]\\d{8}"), "识别码 9 位数字、首位不为 0");
        svc.bindingList(ctrlUser, CTRL_PC);
        assertEquals(code, rows.get(CTRL_PC).getCode(), "识别码固定不变");
        assertFalse(rows.get(CTRL_PC).isAllowIncoming());

        // 只登录当过控制端的电脑不是被控端：连不了它，也绑不了它
        assertEquals("RC_NO_HOST", errCode(() -> svc.connect(otherUser, OTHER_PC, code, PW)));
        assertEquals("RC_NO_HOST", errCode(() -> svc.bind(otherUser, OTHER_PC, code, "abc123")));
        assertTrue(sent.isEmpty());
    }

    @Test
    void controllerMustOwnThePcItSpeaksFor() {
        assertEquals("RC_NOT_OWNER", errCode(() -> svc.bindingList(ctrlUser, OTHER_PC)), "别人的电脑设备号不能用");

        PcAccountDevice banned = new PcAccountDevice(ctrlUser, "PC_BANNED", "login");
        banned.setBanned(1);
        when(accountDevices.findByUserIdAndPcDeviceId(2L, "PC_BANNED")).thenReturn(Optional.of(banned));
        assertEquals("RC_NOT_OWNER", errCode(() -> svc.bindingList(ctrlUser, "PC_BANNED")));

        User phone = pcUser(9, "phone");
        phone.setUserType(null);
        assertEquals("RC_NOT_PC", errCode(() -> svc.bindingList(phone, CTRL_PC)));
        assertEquals("RC_NO_DEVICE", errCode(() -> svc.bindingList(ctrlUser, " ")));
    }

    @Test
    void displayNameUsesRemarkOrMaskedAccount() {
        assertEquals("老王的电脑", RemoteControlService.displayName(" 老王的电脑 ", "laowang888"));
        assertEquals("la***8", RemoteControlService.displayName(null, "laowang888"), "没备注：账号打码，不给完整登录账号");
        assertEquals("a***", RemoteControlService.displayName("", "abc"));
        assertEquals("", RemoteControlService.displayName(null, null));
    }

    // ---------- 连接 ----------

    @Test
    void connectCreatesSessionAndNotifiesHost() {
        when(nodes.hosts()).thenReturn(List.of("1.2.3.4"));
        Map<String, Object> h = hostOnlineAllowed();
        // 识别码带空格输入（界面上是 3 位一组显示的）也认
        Map<String, Object> r = svc.connect(ctrlUser, CTRL_PC, spaced((String) h.get("code")), PW);

        String sid = (String) r.get("sessionId");
        assertNotNull(sid);
        assertEquals(h.get("code"), r.get("peerCode"));
        assertEquals("老王的电脑", r.get("peerName"));
        assertEquals(false, r.get("consent"), "临时密码对了：直接连，不用对方同意");
        assertEquals(false, r.get("bound"));
        List<?> ice = (List<?>) r.get("iceServers");
        assertEquals(Map.of("urls", List.of("stun:1.2.3.4:3478")), ice.get(0), "勾了 ToDesk 的节点排在最前：先是打洞");
        Map<?, ?> turnEntry = (Map<?, ?>) ice.get(1);
        assertEquals(List.of("turn:1.2.3.4:3478?transport=udp"), turnEntry.get("urls"), "再是同一台节点的中转");
        assertEquals("9999999999:" + sid.substring(0, 12), turnEntry.get("username"), "中转账号带这次会话的标识");
        assertEquals("cred", turnEntry.get("credential"));
        assertTrue(ice.size() >= 4, "后面还有公共 STUN 兜底");

        List<Map<String, Object>> req = sentTo(HOST_PC, "request");
        assertEquals(1, req.size());
        assertEquals(sid, req.get(0).get("sessionId"));
        assertEquals(rows.get(CTRL_PC).getCode(), req.get(0).get("peerCode"));
        assertEquals("ke***1", req.get(0).get("peerName"), "对方看到的是打码账号");
        assertEquals(ice, req.get(0).get("iceServers"));
        assertEquals(false, req.get(0).get("consent"));
        assertEquals(false, req.get(0).get("bound"));
        assertFalse(req.get(0).containsValue(PW));

        Map<?, ?> incoming = (Map<?, ?>) svc.hostRegister(HOST_PC, KEY, "老王的电脑", null, IP, null).get("incoming");
        assertEquals(sid, incoming.get("sessionId"), "被控端重新登记能看到正在进行的会话");
    }

    static String spaced(String code) {
        return code.substring(0, 3) + " " + code.substring(3, 6) + " " + code.substring(6);
    }

    @Test
    void connectRejections() {
        // 被控端登记了，但开关关着、信令连接也没连
        String code = (String) svc.hostRegister(HOST_PC, KEY, "老王的电脑", false, IP, null).get("code");
        svc.bindingList(ctrlUser, CTRL_PC);
        String selfCode = rows.get(CTRL_PC).getCode();

        assertEquals("RC_ID_FORMAT", errCode(() -> svc.connect(ctrlUser, CTRL_PC, "123", PW)));
        assertEquals("RC_PW_FORMAT", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "x".repeat(65))));
        assertEquals("RC_SELF", errCode(() -> svc.connect(ctrlUser, CTRL_PC, selfCode, PW)));
        String missing = code.equals("999999999") ? "999999998" : "999999999";
        assertEquals("RC_NO_SUCH", errCode(() -> svc.connect(ctrlUser, CTRL_PC, missing, PW)));
        assertEquals("RC_OFFLINE", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, PW)), "对方的信令连接不在线");

        svc.hostConnected(HOST_PC);
        assertEquals("RC_DISABLED", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, PW)), "对方没开「允许」");

        svc.hostRegister(HOST_PC, KEY, "老王的电脑", true, IP, null);
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "000000")));
        assertTrue(sentTo(HOST_PC, "request").isEmpty(), "没连上不打扰被控端");
        assertNull(store.get(RemoteControlService.hostKey(HOST_PC)));
    }

    @Test
    void controllerLockedOutAfterTooManyFailures() {
        Map<String, Object> h = hostOnlineAllowed();
        String code = (String) h.get("code");
        String missing = code.equals("999999999") ? "999999998" : "999999999";
        for (int i = 0; i < RemoteControlService.CTRL_MAX_FAILS; i++) {
            assertEquals("RC_NO_SUCH", errCode(() -> svc.connect(ctrlUser, CTRL_PC, missing, "123456")));
        }
        RcException e = assertThrows(RcException.class, () -> svc.connect(ctrlUser, CTRL_PC, code, PW));
        assertEquals("RC_TOO_MANY", e.getCode(), "试错 10 次后，密码对了也要等");
        assertEquals(429, e.getStatus());
        assertNotNull(svc.connect(otherUser, OTHER_PC, code, PW).get("sessionId"), "别的电脑不受影响");
    }

    @Test
    void hostCanOnlyBeControlledByOneAtATime() {
        String sid = connectOk();
        String code = rows.get(HOST_PC).getCode();
        assertEquals("RC_BUSY", errCode(() -> svc.connect(otherUser, OTHER_PC, code, PW)));
        assertEquals(sid, store.get(RemoteControlService.hostKey(HOST_PC)));
    }

    @Test
    void sameControllerReconnectingReplacesOldSession() {
        String sid1 = connectOk();
        sent.clear();
        String code = rows.get(HOST_PC).getCode();
        rows.get(HOST_PC).setTempPassword(PW);
        String sid2 = (String) svc.connect(ctrlUser, CTRL_PC, code, PW).get("sessionId");
        assertNotEquals(sid1, sid2);
        assertEquals("replaced", sentTo(HOST_PC, "bye").get(0).get("reason"));
        assertEquals(sid2, sentTo(HOST_PC, "request").get(0).get("sessionId"));
        assertEquals(sid2, store.get(RemoteControlService.hostKey(HOST_PC)));
        assertEquals(sid2, store.get(RemoteControlService.ctrlKey(CTRL_PC)));
    }

    // ---------- 信令 ----------

    @Test
    void signalsRelayOnlyBetweenTheTwoParties() {
        String sid = connectOk();
        sent.clear();

        Map<String, Object> offer = sig(sid, "offer");
        offer.put("sdp", "v=0...");
        offer.put("from", "ctrl");   // 伪造的 from 会被覆盖
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, offer);
        assertEquals(1, sent.size());
        assertEquals(CTRL_PC, sent.get(0).pc());
        assertEquals("host", sent.get(0).msg().get("from"));
        assertEquals("v=0...", sent.get(0).msg().get("sdp"));

        Map<String, Object> ice = sig(sid, "ice");
        ice.put("candidate", "candidate:1 1 UDP ...");
        svc.signal("KEFU01", CTRL_PC, ice);
        assertEquals(HOST_PC, sent.get(1).pc());
        assertEquals("ctrl", sent.get(1).msg().get("from"));

        // 控制端请求重连：也转给被控端（会话不变，不用再输密码）
        svc.signal("kefu01", CTRL_PC, sig(sid, "restart"));
        assertEquals(HOST_PC, sent.get(2).pc());
        assertEquals("restart", sent.get(2).msg().get("type"));

        sent.clear();
        svc.signal("zhangsan", OTHER_PC, sig(sid, "offer"));
        svc.signal("zhangsan", HOST_PC, sig(sid, "offer"));               // 电脑对、身份不对
        svc.signal(HOST_USER, OTHER_PC, HOST_CONN, sig(sid, "offer"));    // 身份对、电脑不对
        svc.signal(HOST_USER, null, HOST_CONN, sig(sid, "offer"));
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, sig(sid, "request"));   // 不在可转发的类型里
        Map<String, Object> huge = sig(sid, "offer");
        huge.put("sdp", "x".repeat(RemoteControlService.MAX_SIGNAL_CHARS));
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, huge);
        assertTrue(sent.isEmpty(), "非参与方 / 未知类型 / 超大消息一律不转发");
    }

    @Test
    void byeEndsSessionAndFreesHost() {
        String sid = connectOk();
        sent.clear();

        svc.signal("kefu01", CTRL_PC, sig(sid, "bye"));
        assertEquals(1, sentTo(HOST_PC, "bye").size());
        assertEquals(1, sentTo(CTRL_PC, "bye").size());
        assertEquals(1, sentTo(HOST_PC, "password_changed").size(), "临时密码用过就换，只告诉被控端换了");
        assertEquals(1, sentTo(HOST_PC, "password_changed").get(0).size(), "推的消息里没有新密码");
        assertNull(store.get(RemoteControlService.sessionKey(sid)));
        assertNull(store.get(RemoteControlService.hostKey(HOST_PC)));
        assertNull(store.get(RemoteControlService.ctrlKey(CTRL_PC)));

        String code = rows.get(HOST_PC).getCode();
        String now = rows.get(HOST_PC).getTempPassword();
        assertNotEquals(PW, now);
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(otherUser, OTHER_PC, code, PW)), "用过的不能再用");
        assertNotNull(svc.connect(otherUser, OTHER_PC, code, now).get("sessionId"), "结束后别人可以用新的连");
    }

    @Test
    void restEndOnlyByParties() {
        String sid = connectOk();
        assertEquals("RC_NOT_PARTY", errCode(() -> svc.end(otherUser, OTHER_PC, sid)));
        svc.hostRegister("PC_HOST0002", KEY, "另一台", true, IP, null);
        assertEquals("RC_NOT_PARTY", errCode(() -> svc.hostEnd("PC_HOST0002", KEY, sid)), "别的被控端也结束不了");
        assertNotNull(store.get(RemoteControlService.sessionKey(sid)));
        svc.end(ctrlUser, CTRL_PC, sid);
        assertNull(store.get(RemoteControlService.sessionKey(sid)));
        svc.end(ctrlUser, CTRL_PC, sid);   // 已经结束：不报错
    }

    @Test
    void pingKeepsAliveAndDetectsLostPeer() {
        String sid = connectOk();
        sent.clear();
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, sig(sid, "ping"));
        svc.signal("kefu01", CTRL_PC, sig(sid, "ping"));
        assertTrue(sent.isEmpty(), "两边都在：ping 不产生任何消息");

        store.expireNow(RemoteControlService.aliveKey(sid, RemoteControlService.ROLE_CTRL));   // 控制端 60 秒没 ping
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, sig(sid, "ping"));
        assertEquals("peer_lost", sentTo(HOST_PC, "bye").get(0).get("reason"));
        assertNull(store.get(RemoteControlService.hostKey(HOST_PC)), "对方掉了：被控端空出来");

        sent.clear();
        svc.signal(HOST_USER, HOST_PC, HOST_CONN, sig(sid, "ping"));
        assertEquals("expired", sentTo(HOST_PC, "bye").get(0).get("reason"), "会话已不存在：告诉发的人收场");
    }

    @Test
    void turningAllowOffEndsIncomingSession() {
        String sid = connectOk();
        sent.clear();
        Map<String, Object> r = svc.hostRegister(HOST_PC, KEY, "老王的电脑", false, IP, null);
        assertEquals(false, r.get("allow"));
        assertFalse(r.containsKey("incoming"));
        assertEquals("host_disabled", sentTo(CTRL_PC, "bye").get(0).get("reason"));
        assertNull(store.get(RemoteControlService.sessionKey(sid)));
    }
}
