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
 * Host rules (2026-12-24):
 *   bound (ID + that computer's own protection password) → connects with no password, no consent, whatever the switch says
 *   temporary password                                 → connects with no consent; replaced after one use
 *   ID only                                            → consent=true, the person at the host decides
 *   the last two only while the switch is on
 * The protection password belongs to the computer, has no default, and has nothing to do with the account logged in there.
 */
class RemoteControlHostTest {

    static final String HOST_PC = "PC_HOST0001";
    static final String CTRL_PC = "PC_CTRL0001";
    static final String KEY = "k".repeat(40);
    static final String HOST_USER = RemoteControlService.HOST_USER_PREFIX + HOST_PC;
    static final String PROTECT = "safe2026";

    MemStore store;
    List<Sent> sent;
    Map<String, RemoteControlDevice> rows;
    List<RemoteControlBinding> bindRows;
    RemoteControlService svc;
    PcAccountDeviceRepository accountDevices;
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

        accountDevices = mock(PcAccountDeviceRepository.class);
        when(accountDevices.findByUserIdAndPcDeviceId(anyLong(), anyString())).thenReturn(Optional.empty());
        ctrlUser = RemoteControlServiceTest.pcUser(2, "Kefu01");
        when(accountDevices.findByUserIdAndPcDeviceId(2L, CTRL_PC))
                .thenReturn(Optional.of(new PcAccountDevice(ctrlUser, CTRL_PC, "login")));
        TodeskNodeService nodes = mock(TodeskNodeService.class);
        when(nodes.hosts()).thenReturn(List.of());
        svc = new RemoteControlService(repo, accountDevices, store, (pc, msg) -> sent.add(new Sent(pc, msg)), nodes,
                mock(TodeskTurnService.class), bindings);
    }

    Map<String, Object> register(Boolean allow) {
        return svc.hostRegister(HOST_PC, KEY, "OFFICE-PC", allow, "1.2.3.4");
    }

    Map<String, Object> protect(String current, String next) {
        return svc.hostSetProtection(HOST_PC, KEY, current, next);
    }

    /** The host program registers (nobody logged in), its WebSocket connects, its protection password is set. */
    Map<String, Object> hostUp() {
        register(null);
        svc.hostConnected(HOST_PC);
        return protect(null, PROTECT);
    }

    String tempPw() { return rows.get(HOST_PC).getTempPassword(); }

    void endCurrent() { svc.hostEnd(HOST_PC, KEY, store.get(RemoteControlService.hostKey(HOST_PC))); }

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
        Map<String, Object> h = register(null);
        assertEquals(9, ((String) h.get("code")).length());
        assertTrue(((String) h.get("tempPassword")).matches("\\d{6}"));
        assertEquals(true, h.get("allow"), "a new host starts with the switch on");
        assertEquals("unset", h.get("protect"), "no default protection password");
        assertEquals(h, register(null), "same key again: same ID, same password");
        // another key for the same PC is refused, everywhere
        String other = "x".repeat(40);
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostRegister(HOST_PC, other, "X", null, "1.2.3.4")));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostRefreshPassword(HOST_PC, other, PROTECT)));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostSetProtection(HOST_PC, other, null, "evil2026")));
        assertNull(rows.get(HOST_PC).getProtectPasswordHash(), "a refused caller cannot set the protection password");
        assertFalse(svc.verifyHost(HOST_PC, other));
        assertFalse(svc.verifyHost("PC_NOBODY01", KEY));
        assertTrue(svc.verifyHost(HOST_PC, KEY));
        assertEquals("RC_HOST_AUTH", errCode(() -> svc.hostRegister(HOST_PC, "short", "X", null, "1.2.3.4")));
        assertNotEquals(KEY, rows.get(HOST_PC).getHostKeyHash(), "the key itself is not stored");
    }

    @Test
    void oneAddressCannotRegisterUnlimitedHosts() {
        for (int i = 0; i < RemoteControlService.NEW_HOSTS_PER_IP_PER_HOUR; i++) {
            svc.hostRegister("PC_FLOOD" + String.format("%04d", i), KEY, "x", null, "9.9.9.9");
        }
        assertEquals("RC_TOO_MANY", errCode(() -> svc.hostRegister("PC_FLOOD9999", KEY, "x", null, "9.9.9.9")));
        svc.hostRegister("PC_OTHERIP01", KEY, "x", null, "8.8.8.8");   // another address is not affected
    }

    // ---------- ID only: the person at the host decides ----------

    @Test
    void idOnlyAsksThePersonAtTheHost() {
        String code = (String) hostUp().get("code");
        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, "");
        assertEquals(true, c.get("consent"));
        assertEquals(false, c.get("bound"));
        assertEquals("OFFICE-PC", c.get("peerName"));
        assertEquals(true, sentTo(HOST_PC, "request").get(0).get("consent"));

        sent.clear();
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", c.get("sessionId"), "type", "reject"));
        assertEquals("rejected", sentTo(CTRL_PC, "bye").get(0).get("reason"));
        assertEquals("rejected", sentTo(HOST_PC, "bye").get(0).get("reason"));

        String sid2 = (String) svc.connect(ctrlUser, CTRL_PC, code, null).get("sessionId");
        String before = tempPw();
        sent.clear();
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid2, "type", "reject", "why", "timeout"));
        assertEquals("no_answer", sentTo(CTRL_PC, "bye").get(0).get("reason"));
        assertEquals(before, tempPw(), "the temporary password was not used, so it stays");
    }

    @Test
    void askingIsLimited() {
        String code = (String) hostUp().get("code");
        for (int i = 0; i < RemoteControlService.ASK_CTRL_MAX; i++) {
            assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("consent"));
            endCurrent();
        }
        assertEquals("RC_TOO_MANY", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        assertEquals(false, svc.connect(ctrlUser, CTRL_PC, code, tempPw()).get("consent"), "the password still works");
    }

    @Test
    void aRequestNobodyAcceptedYetDoesNotBlockTheOthers() {
        String code = (String) hostUp().get("code");
        User stranger = RemoteControlServiceTest.pcUser(3, "stranger");
        when(accountDevices.findByUserIdAndPcDeviceId(3L, "PC_STRANGE1"))
                .thenReturn(Optional.of(new PcAccountDevice(stranger, "PC_STRANGE1", "login")));
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        svc.connect(stranger, "PC_STRANGE1", code, "");
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"));
        assertEquals("host_busy", sentTo("PC_STRANGE1", "bye").get(0).get("reason"));
        endCurrent();

        // once accepted (the host sends its offer) it is a session like any other
        String sid = (String) svc.connect(stranger, "PC_STRANGE1", code, "").get("sessionId");
        svc.signal(HOST_USER, HOST_PC, RemoteControlService.CLIENT_HOST, Map.of("sessionId", sid, "type", "offer", "sdp", "v=0"));
        assertEquals("RC_BUSY", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
    }

    // ---------- temporary password ----------

    @Test
    void temporaryPasswordConnectsWithoutConsentAndWorksOnce() {
        String code = (String) hostUp().get("code");
        String pw = tempPw();
        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, pw.substring(0, 3) + " " + pw.substring(3));
        assertEquals(false, c.get("consent"));
        assertEquals(false, sentTo(HOST_PC, "request").get(0).get("consent"));
        endCurrent();
        assertNotEquals(pw, tempPw());
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, pw)));
        assertEquals(tempPw(), register(null).get("tempPassword"), "the host fetches the new one with its key");
    }

    @Test
    void aUsedPasswordIsReplacedEvenIfTheSessionJustVanished() {
        String code = (String) hostUp().get("code");
        String pw = tempPw();
        String sid = (String) svc.connect(ctrlUser, CTRL_PC, code, pw).get("sessionId");
        // both PCs lose power: nobody ends the session, Redis lets it expire
        store.expireNow(RemoteControlService.sessionKey(sid));
        store.expireNow(RemoteControlService.hostKey(HOST_PC));
        store.expireNow(RemoteControlService.ctrlKey(CTRL_PC));
        assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, pw)));
        String pw2 = tempPw();
        String sid2 = (String) svc.connect(ctrlUser, CTRL_PC, code, pw2).get("sessionId");
        assertEquals(pw2, register(null).get("tempPassword"), "not while it is still going on");
        store.expireNow(RemoteControlService.sessionKey(sid2));
        assertNotEquals(pw2, register(null).get("tempPassword"), "also when the host comes back first");
    }

    @Test
    void wrongTemporaryPasswordsLockAndReplaceIt() {
        String code = (String) hostUp().get("code");
        String pw = tempPw();
        String wrong = pw.equals("111111") ? "222222" : "111111";
        for (int i = 0; i < RemoteControlService.HOST_PW_MAX_FAILS; i++) {
            store.delete(RemoteControlService.failCtrlKey(CTRL_PC));
            assertEquals("RC_BAD_PASSWORD", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, wrong)));
        }
        store.delete(RemoteControlService.failCtrlKey(CTRL_PC));
        assertEquals(1, sentTo(HOST_PC, "password_changed").size());
        assertEquals("RC_TOO_MANY", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, tempPw())), "even the right password waits out the lock");
        String fresh = (String) svc.hostRefreshPassword(HOST_PC, KEY, PROTECT).get("tempPassword");   // the person at the host asks for a new one
        assertEquals(false, svc.connect(ctrlUser, CTRL_PC, code, fresh).get("consent"));
    }

    // ---------- protection password: per computer ----------

    @Test
    void protectionPasswordHasNoDefaultAndIsSetAtTheHost() {
        String code = (String) register(null).get("code");
        svc.hostConnected(HOST_PC);
        for (String guess : List.of(PROTECT, "888888")) {
            assertEquals("RC_SEC_OFF", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, guess)), "not set yet: nothing to match, 888888 included");
        }
        for (String bad : List.of("", "12345", "a".repeat(5) + "-1", "x1".repeat(11))) {
            assertEquals("RC_SEC_FORMAT", errCode(() -> protect(null, bad)));
        }
        assertEquals("RC_SEC_WEAK", errCode(() -> protect(null, "888888")));
        assertEquals("unset", register(null).get("protect"));

        Map<String, Object> h = protect(null, PROTECT);
        assertEquals("set", h.get("protect"));
        assertFalse(h.toString().contains(PROTECT));
        assertNotEquals(PROTECT, rows.get(HOST_PC).getProtectPasswordHash(), "only a hash is stored");

        assertEquals("RC_SEC_FORMAT", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "12")));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "000000")));
        assertTrue(bindRows.isEmpty());
        assertEquals(code, svc.bind(ctrlUser, CTRL_PC, code, PROTECT).get("code"));
        assertEquals("kefu01", bindRows.get(0).getCtrlUsername(), "kept per account, lower case");
    }

    @Test
    void changingTheProtectionPasswordNeedsTheCurrentOne() {
        hostUp();
        assertEquals("RC_SEC_BAD", errCode(() -> protect(null, "other2026")));
        assertEquals("RC_SEC_BAD", errCode(() -> protect("wrong1", "other2026")));
        assertEquals("set", protect(PROTECT, "other2026").get("protect"));
        assertEquals("RC_SEC_BAD", errCode(() -> protect(PROTECT, "third2026")), "the old one is gone");
    }

    @Test
    void changingTheTemporaryPasswordNeedsTheProtectionPassword() {
        register(null);
        String pw = tempPw();
        assertEquals("RC_SEC_UNSET", errCode(() -> svc.hostRefreshPassword(HOST_PC, KEY, "888888")), "set one first");
        protect(null, PROTECT);
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostRefreshPassword(HOST_PC, KEY, null)));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.hostRefreshPassword(HOST_PC, KEY, "wrong1")));
        assertEquals(pw, tempPw(), "refused: unchanged");
        String fresh = (String) svc.hostRefreshPassword(HOST_PC, KEY, PROTECT).get("tempPassword");
        assertTrue(fresh.matches("\\d{6}"));
        assertEquals(fresh, tempPw());
    }

    @Test
    void outsidersCannotLockTheHostOutOfItsOwnSettings() {
        String code = (String) hostUp().get("code");
        for (int i = 0; i < RemoteControlService.SEC_MAX_FAILS; i++) errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, "wrong1"));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, PROTECT)));
        svc.hostRefreshPassword(HOST_PC, KEY, PROTECT);   // still works at the host
        for (int i = 0; i < RemoteControlService.SEC_MAX_FAILS; i++) errCode(() -> svc.hostRefreshPassword(HOST_PC, KEY, "wrong1"));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.hostRefreshPassword(HOST_PC, KEY, PROTECT)));
        assertEquals("RC_SEC_LOCKED", errCode(() -> protect(PROTECT, "other2026")), "one lock for both");
    }

    @Test
    void boundControllerConnectsWithNoPasswordNoConsentAndIgnoresTheSwitch() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        Map<String, Object> c = svc.connect(ctrlUser, CTRL_PC, code, "");
        assertEquals(false, c.get("consent"));
        assertEquals(true, c.get("bound"));
        assertEquals(true, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"));

        sent.clear();
        Map<String, Object> h = register(false);
        assertTrue(h.containsKey("incoming"), "turning the switch off does not end a bound controller's session");
        assertTrue(sentTo(CTRL_PC, "bye").isEmpty());
        endCurrent();
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"), "nor does it keep it out");
        assertEquals(true, sentTo(HOST_PC, "request").get(0).get("bound"));
    }

    @Test
    void switchOffRefusesEveryoneWhoIsNotBound() {
        String code = (String) hostUp().get("code");
        register(false);
        assertEquals("RC_DISABLED", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        assertEquals("RC_DISABLED", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, tempPw())));
    }

    @Test
    void theHostIsNotToldWhoBoundIt() {
        String code = (String) hostUp().get("code");
        Map<String, Object> before = register(null);
        sent.clear();
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        assertEquals(before, register(null));
        assertTrue(sent.isEmpty());
    }

    @Test
    void bindingEndsWhenTheProtectionPasswordChanges() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        register(null);
        assertEquals(true, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"));

        protect(PROTECT, "changed99");
        assertEquals(false, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"));
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("consent"), "back to asking");
        endCurrent();
        assertEquals("RC_SEC_BAD", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, PROTECT)));
        svc.bind(ctrlUser, CTRL_PC, code, "changed99");
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"));
        assertEquals(1, bindRows.size(), "re-binding updates the same row");
        endCurrent();

        // a binding from before these rules
        bindRows.get(0).setSecurityStamp(null);
        assertEquals(false, svc.bindingList(ctrlUser, CTRL_PC).get(0).get("valid"));
    }

    @Test
    void aReusedControllerNameDoesNotInheritBindings() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        User newcomer = RemoteControlServiceTest.pcUser(5, "Kefu01");   // same name, another account
        when(accountDevices.findByUserIdAndPcDeviceId(5L, "PC_NEWCOMER"))
                .thenReturn(Optional.of(new PcAccountDevice(newcomer, "PC_NEWCOMER", "login")));
        assertEquals(false, svc.bindingList(newcomer, "PC_NEWCOMER").get(0).get("valid"));
        assertEquals(true, svc.connect(newcomer, "PC_NEWCOMER", code, "").get("consent"));
    }

    @Test
    void unbindingNeedsTheProtectionPassword() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        assertEquals("RC_SEC_BAD", errCode(() -> svc.unbind(ctrlUser, CTRL_PC, code, null)));
        assertEquals("RC_SEC_BAD", errCode(() -> svc.unbind(ctrlUser, CTRL_PC, code, "wrong1")));
        assertEquals(1, bindRows.size());
        svc.unbind(ctrlUser, CTRL_PC, code, PROTECT);
        assertTrue(svc.bindingList(ctrlUser, CTRL_PC).isEmpty());

        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        protect(PROTECT, "changed99");
        svc.unbind(ctrlUser, CTRL_PC, code, "");   // it no longer counts: just remove it from the list
        assertTrue(bindRows.isEmpty());
    }

    @Test
    void protectionPasswordLocksAfterRepeatedFailures() {
        String code = (String) hostUp().get("code");
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        for (int i = 0; i < RemoteControlService.SEC_MAX_FAILS; i++) {
            String bad = "wrong" + i;
            assertEquals("RC_SEC_BAD", errCode(() -> { if (bad.endsWith("0")) svc.unbind(ctrlUser, CTRL_PC, code, bad); else svc.bind(ctrlUser, CTRL_PC, code, bad); }));
        }
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.bind(ctrlUser, CTRL_PC, code, PROTECT)));
        assertEquals("RC_SEC_LOCKED", errCode(() -> svc.unbind(ctrlUser, CTRL_PC, code, PROTECT)), "one lock for both");
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"), "connecting is not affected");
    }

    @Test
    void hostOnlineFollowsItsOwnConnection() {
        String code = (String) register(null).get("code");
        protect(null, PROTECT);
        svc.bind(ctrlUser, CTRL_PC, code, PROTECT);
        assertEquals("RC_OFFLINE", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")), "registered but not connected");

        String first = svc.hostConnected(HOST_PC);
        String second = svc.hostConnected(HOST_PC);   // reconnect: the new connection is up before the old one closes
        svc.hostDisconnected(HOST_PC, first);
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"), "an older connection closing does not take it offline");
        endCurrent();

        svc.hostDisconnected(HOST_PC, second);
        assertEquals("RC_OFFLINE", errCode(() -> svc.connect(ctrlUser, CTRL_PC, code, "")));
        store.expireNow(RemoteControlService.hostOnlineKey(HOST_PC));
        svc.hostAlive(HOST_PC);   // "hello" brings it back
        assertEquals(true, svc.connect(ctrlUser, CTRL_PC, code, "").get("bound"));
    }

    @Test
    void onlyTheKeyVerifiedHostConnectionSpeaksAsHost() {
        Map<String, Object> h = hostUp();
        String sid = (String) svc.connect(ctrlUser, CTRL_PC, (String) h.get("code"), tempPw()).get("sessionId");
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
        Map<String, Object> h = register(null);
        assertEquals("123456789", h.get("code"));
        assertEquals(true, h.get("allow"));
        assertEquals(1, rows.size());
    }
}
