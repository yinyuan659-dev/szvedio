package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import com.example.aidevicecontrol.entity.RemoteControlBinding;
import com.example.aidevicecontrol.entity.RemoteControlDevice;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.RemoteControlBindingRepository;
import com.example.aidevicecontrol.repository.RemoteControlDeviceRepository;
import com.example.aidevicecontrol.service.RemoteControlService.RcException;
import com.example.aidevicecontrol.service.RemoteControlServiceTest.MemStore;
import com.example.aidevicecontrol.service.RemoteControlServiceTest.Sent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Host (no account) rules: device key, security code, binding, connection password, consent.
 *   bound controller            → connects with no password, host is not asked
 *   not bound, right password   → request carries consent=true, the host decides (accept = start, reject = "rejected")
 *   connection password         → 888888 until the host changes it; changing it needs the current security code
 *   host changes security code  → old bindings stop working
 */
class RemoteControlHostTest {

    static final String HOST_PC = "PC_HOST0001";
    static final String CTRL_PC = "PC_CTRL0001";
    static final String KEY = "k".repeat(40);
    static final String HOST_USER = RemoteControlService.HOST_USER_PREFIX + HOST_PC;
    static final String PW = RemoteControlService.DEFAULT_PERM_PASSWORD;
    static final String SEC = RemoteControlService.DEFAULT_SECURITY_CODE;

    MemStore store;
    List<Sent> sent;
    Map<String, RemoteControlDevice> rows;
    List<RemoteControlBinding> bindRows;
    RemoteControlService svc;
    User ctrlUser;

    @BeforeEach
    void setUp() {
        store = new MemStore();
        sent = new ArrayList<>();
        rows = new LinkedHashMap<>();
        bindRows = new ArrayList<>();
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

        RemoteControlBindingRepository bindings = mock(RemoteControlBindingRepository.class);
        when(bindings.save(any(RemoteControlBinding.class))).thenAnswer(inv -> {
            RemoteControlBinding b = inv.getArgument(0);
            if (!bindRows.contains(b)) bindRows.add(b);
            return b;
        });
        when(bindings.findByCtrlUsernameAndHostPcDeviceId(anyString(), anyString())).thenAnswer(inv -> bindRows.stream()
                .filter(b -> b.getCtrlUsername().equals(inv.getArgument(0)) && b.getHostPcDeviceId().equals(inv.getArgument(1))).findFirst());
        when(bindings.findByCtrlUsernameOrderByIdDesc(anyString())).thenAnswer(inv -> bindRows.stream()
                .filter(b -> b.getCtrlUsername().equals(inv.getArgument(0))).toList());
        doAnswer(inv -> bindRows.remove((RemoteControlBinding) inv.getArgument(0))).when(bindings).delete(any(RemoteControlBinding.class));

        PcAccountDeviceRepository accountDevices = mock(PcAccountDeviceRepository.class);
        when(accountDevices.findByUserIdAndPcDeviceId(anyLong(), anyString())).thenReturn(Optional.empty());
        ctrlUser = RemoteControlServiceTest.pcUser(2, "Kefu01");
        when(accountDevices.findByUserIdAndPcDeviceId(2L, CTRL_PC))
                .thenReturn(Optional.of(new PcAccountDevice(ctrlUser, CTRL_PC, "login")));
        TodeskNodeService nodes = mock(TodeskNodeService.class);
        when(nodes.hosts()).thenReturn(List.of());
        svc = new RemoteControlService(repo, accountDevices, store, (pc, msg) -> sent.add(new Sent(pc, msg)), nodes,
                mock(TodeskTurnService.class), bindings);
    }

    /** The host program registers and its WebSocket connects. Returns what the host sees. */
    Map<String, Object> hostUp() {
        Map<String, Object> h = svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", null, "1.2.3.4");
        svc.hostConnected(HOST_PC);
        return h;
    }

    String errCode(Runnable r) {
        return assertThrows(RcException.class, r::run).getCode();
    }

    List<Map<String, Object>> sentTo(String pc, String type) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Sent s : sent) if (s.pc().equals(pc) && type.equals(s.msg().get("type"))) out.add(s.msg());
        return out;
    }

    @Test
    void hostRegistersWithoutAccountAndKeyIsPinned() {
        Map<String, Object> h = hostUp();
        assertEquals(9, ((String) h.get("code")).length());
        assertFalse(h.containsKey("password"), "no password is ever sent back to the host");
        assertEquals(true, h.get("allow"), "a new host starts with the switch on");
        assertEquals(true, h.get("permDefault"));
        assertEquals(true, h.get("securityDefault"));
        // same key again: same ID
        assertEquals(h.get("code"), svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", null, "1.2.3.4").get("code"));
        // another key for the same PC is refused, everywhere
        String other = "x".repeat(40);
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostRegister(HOST_PC, other, "X", null, "1.2.3.4")));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostSetPermPassword(HOST_PC, other, SEC, "abc12345")));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostChangeSecurity(HOST_PC, other, "888888", "123456")));
        assertFalse(svc.verifyHost(HOST_PC, other));
        assertFalse(svc.verifyHost("PC_NOBODY01", KEY));
        assertTrue(svc.verifyHost(HOST_PC, KEY));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostRegister(HOST_PC, "short", "X", null, "1.2.3.4")));
        // the key itself is not stored
        assertNotEquals(KEY, rows.get(HOST_PC).getHostKeyHash());
    }

    @Test
    void oneAddressCannotRegisterUnlimitedHosts() {
        for (int i = 0; i < RemoteControlService.NEW_HOSTS_PER_IP_PER_HOUR; i++) {
            svc.hostRegister("PC_FLOOD" + String.format("%04d", i), KEY, "x", null, "9.9.9.9");
        }
        assertEquals("RC_TOO_MANY", errCode(() -> svc.hostRegister("PC_FLOOD9999", KEY, "x", null, "9.9.9.9")));
        svc.hostRegister("PC_OTHERIP01", KEY, "x", null, "8.8.8.8");   // another address is not affected
    }

    @Test
    void notBoundAndNoPasswordIsRefused() {
        String code = (String) hostUp().get("code");
        assertEquals("RC_NOT_BOUND", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        assertTrue(sent.isEmpty(), "the host is not bothered");
    }

    @Test
    void defaultPasswordNeedsTheHostsConsent() {
        Map<String, Object> h = hostUp();
        String code = (String) h.get("code");
        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, PW);
        assertEquals(true, c.get("consent"));
        assertEquals(false, c.get("bound"));
        assertEquals("OFFICE-PC", c.get("peerName"));
        Map<String, Object> req = sentTo(HOST_PC, "request").get(0);
        assertEquals(true, req.get("consent"));
        String sid = (String) c.get("sessionId");

        // the host declines → both sides get bye/rejected
        sent.clear();
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid, "type", "reject"));
        assertEquals("rejected", sentTo(CTRL_PC, "bye").get(0).get("reason"));
        assertEquals("rejected", sentTo(HOST_PC, "bye").get(0).get("reason"));

        // nobody at the host answered in time → the controller is told so (the same password still works for the next try)
        String sid2 = (String) svc.connect(ctrlUser, CTRL_PC, code, PW).get("sessionId");
        sent.clear();
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid2, "type", "reject", "why", "timeout"));
        assertEquals("no_answer", sentTo(CTRL_PC, "bye").get(0).get("reason"));
    }

    @Test
    void wrongPasswordCountsAndLocks() {
        String code = (String) hostUp().get("code");
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "nope1234")));
        assertTrue(sent.stream().noneMatch(s -> "request".equals(s.msg().get("type"))));
        for (int i = 0; i < RemoteControlService.HOST_PW_MAX_FAILS; i++) store.incr(RemoteControlService.hostPwFailKey(code), null);
        store.delete(RemoteControlService.failCtrlKey(CTRL_PC));
        assertEquals("RC_TOO_MANY", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, PW)), "even the right password waits out the lock");
    }

    @Test
    void changingTheConnectionPasswordNeedsTheSecurityCode() {
        String code = (String) hostUp().get("code");
        assertEquals("RC_PERM_FORMAT", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "abc")));
        assertEquals("RC_PERM_FORMAT", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "has space 1")));
        assertEquals("RC_PERM_FORMAT", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "")), "it cannot be removed");
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, "000000", "Office2026")));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, "", "Office2026")));
        assertNull(rows.get(HOST_PC).getPermPasswordHash(), "a refused change changes nothing");
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, PW).get("consent"), "still the default");
        svc.hostEnd(HOST_PC, KEY, store.get(RemoteControlService.hostKey(HOST_PC)));

        assertEquals(false, svc.hostSetPermPassword(HOST_PC, KEY, SEC, "Office2026").get("permDefault"));
        assertNotEquals("Office2026", rows.get(HOST_PC).getPermPasswordHash(), "stored hashed");
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, PW)), "the default stops working once it is changed");

        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, "Office2026");
        assertEquals(true, c.get("consent"));
        // the host accepts: it simply starts sending its offer, which is relayed to the controller
        sent.clear();
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", c.get("sessionId"), "type", "offer", "sdp", "v=0"));
        assertEquals("host", sentTo(CTRL_PC, "offer").get(0).get("from"));
        svc.hostEnd(HOST_PC, KEY, (String) c.get("sessionId"));

        // the password survives the session; setting it back to 888888 is the default again
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "Office2026").get("consent"));
        svc.hostEnd(HOST_PC, KEY, store.get(RemoteControlService.hostKey(HOST_PC)));
        assertEquals(true, svc.hostSetPermPassword(HOST_PC, KEY, SEC, PW).get("permDefault"));
        assertNull(rows.get(HOST_PC).getPermPasswordHash());
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "Office2026")));
    }

    @Test
    void connectionPasswordFollowsAChangedSecurityCode() {
        hostUp();
        svc.hostChangeSecurity(HOST_PC, KEY, SEC, "246810");
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "Office2026")), "the old security code no longer opens it");
        assertEquals(false, svc.hostSetPermPassword(HOST_PC, KEY, "246810", "Office2026").get("permDefault"));
    }

    @Test
    void boundControllerConnectsWithNoPasswordAndNoConsent() {
        String code = (String) hostUp().get("code");
        assertEquals("RC_SEC_FORMAT", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "12")));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "000000")));
        Map<String, Object> b = svc.bind(ctrlUser, CTRL_PC, code, RemoteControlService.DEFAULT_SECURITY_CODE);
        assertEquals(code, b.get("code"));
        assertEquals(true, b.get("online"));
        assertEquals("kefu01", bindRows.get(0).getCtrlUsername(), "kept per account, lower case");

        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, "");
        assertEquals(false, c.get("consent"));
        assertEquals(true, c.get("bound"));
        assertEquals(false, sentTo(HOST_PC, "request").get(0).get("consent"));

        List<Map<String, Object>> list = svc.bindingList(ctrlUser, CTRL_PC);
        assertEquals(1, list.size());
        assertEquals(true, list.get(0).get("valid"));
    }

    @Test
    void changingTheSecurityCodeNeedsTheCurrentOneAndBreaksBindings() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, "888888");
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostChangeSecurity(HOST_PC, KEY, "111111", "246810")));
        assertEquals("RC_SEC_FORMAT", errCode(() -> svc.hostChangeSecurity(HOST_PC, KEY, "888888", "12")));
        assertEquals(true, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"), "failed attempts change nothing");

        assertEquals(false, svc.hostChangeSecurity(HOST_PC, KEY, "888888", "246810").get("securityDefault"));
        assertEquals(false, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"));
        assertEquals("RC_BIND_EXPIRED", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "888888")), "the old code no longer binds");

        svc.bind(ctrlUser, CTRL_PC, code, "246810");
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"));
        assertEquals(1, bindRows.size(), "re-binding updates the same row");
    }

    @Test
    void securityCodeLocksAfterRepeatedFailures() {
        String code = (String) hostUp().get("code");
        for (int i = 0; i < RemoteControlService.SEC_MAX_FAILS; i++) {
            assertEquals("RC_SEC_BAD", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "000000")));
        }
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "888888")));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.hostChangeSecurity(HOST_PC, KEY, "888888", "246810")));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "Office2026")), "one lock for everything the security code guards");
    }

    @Test
    void wrongSecurityCodesOnThePasswordFormLockToo() {
        String code = (String) hostUp().get("code");
        for (int i = 0; i < RemoteControlService.SEC_MAX_FAILS; i++) {
            assertEquals("RC_SEC_BAD", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, "000000", "Office2026")));
        }
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.hostSetPermPassword(HOST_PC, KEY, SEC, "Office2026")));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, SEC)));
        assertNull(rows.get(HOST_PC).getPermPasswordHash());
    }

    @Test
    void unbindRemovesTheBinding() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, "888888");
        svc.unbind(ctrlUser, CTRL_PC, code);
        assertTrue(svc.bindingList(ctrlUser, CTRL_PC).isEmpty());
        assertEquals("RC_NOT_BOUND", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
    }

    @Test
    void hostOnlineFollowsItsOwnConnection() {
        Map<String, Object> h = svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", null, "1.2.3.4");
        String code = (String) h.get("code");
        svc.bind(ctrlUser, CTRL_PC, code, "888888");
        assertEquals("RC_OFFLINE", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")), "registered but not connected");

        String first = svc.hostConnected(HOST_PC);
        String second = svc.hostConnected(HOST_PC);   // reconnect: the new connection is up before the old one closes
        svc.hostDisconnected(HOST_PC, first);
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"), "an older connection closing does not take it offline");
        svc.hostEnd(HOST_PC, KEY, store.get(RemoteControlService.hostKey(HOST_PC)));

        svc.hostDisconnected(HOST_PC, second);
        assertEquals("RC_OFFLINE", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        store.expireNow(RemoteControlService.hostOnlineKey(HOST_PC));
        svc.hostAlive(HOST_PC);   // "hello" brings it back
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"));
    }

    @Test
    void switchOffRefusesEveryone() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, "888888");
        svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", false, "1.2.3.4");
        assertEquals("RC_DISABLED", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
    }

    @Test
    void onlyTheKeyVerifiedHostConnectionSpeaksAsHost() {
        Map<String, Object> h = hostUp();
        String sid = (String) svc.connect(ctrlUser, CTRL_PC, (String) h.get("code"), PW).get("sessionId");
        sent.clear();
        // a logged-in account that named itself like the host identity and passed the host's pcDeviceId
        svc.signal(HOST_USER, HOST_PC, "main", Map.of("sessionId", sid, "type", "offer", "sdp", "evil"));
        assertTrue(sentTo(CTRL_PC, "offer").isEmpty());
        // the host connection cannot speak as the controller
        svc.signal("kefu01", CTRL_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid, "type", "answer", "sdp", "x"));
        assertTrue(sentTo(HOST_PC, "answer").isEmpty());
        // the controller's reject is ignored (only the host can decline)
        svc.signal("kefu01", CTRL_PC, "main", Map.of("sessionId", sid, "type", "reject"));
        assertTrue(sentTo(HOST_PC, "bye").isEmpty());
        // the real ones go through
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid, "type", "offer", "sdp", "v=0"));
        svc.signal("Kefu01", CTRL_PC, "main", Map.of("sessionId", sid, "type", "answer", "sdp", "v=0"));
        assertEquals(1, sentTo(CTRL_PC, "offer").size());
        assertEquals(1, sentTo(HOST_PC, "answer").size());
    }

    @Test
    void hostThatAlsoLoggedInKeepsOneRow() {
        // The PC first appears as a controller (logged in), later starts hosting: same row, same ID
        RemoteControlDevice asCtrl = new RemoteControlDevice();
        asCtrl.setPcDeviceId(HOST_PC);
        asCtrl.setCode("123456789");
        asCtrl.setAllowIncoming(false);
        rows.put(HOST_PC, asCtrl);
        Map<String, Object> h = svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", null, "1.2.3.4");
        assertEquals("123456789", h.get("code"));
        assertEquals(true, h.get("allow"));
        assertNull(rows.get(HOST_PC).getSecurityCodeHash());
        assertEquals(1, rows.size());
    }
}
