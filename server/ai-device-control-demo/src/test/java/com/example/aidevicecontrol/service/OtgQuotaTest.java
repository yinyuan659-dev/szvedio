package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.util.ActivationCodeUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 11-11：OTG 专版账号的开通 / 升级扣 OTG 自己的配额（OTG-1~4 等级码 13~16、OTG-2~4 升级码 20~22），
 * 不再扣主版的等级配额 / 升级码配额；代理后台开通 / 升级每次记一条配额流水；升级可以越级、日志里写明。
 */
class OtgQuotaTest {

    static final String OTG_DEVICE = "android0123456789abcdef0123456789abcdefotg";
    static final String IOS_DEVICE = "E2D58AAC93B74B0C8A1D2F3E4A5B6C7D";

    UserRepository userRepo;
    AgentRepository agentRepo;
    ActivationCodeRepository codeRepo;
    ActivationLogRepository actLogRepo;
    MemberChangeLogRepository changeLogRepo;
    QuotaLogRepository quotaLogRepo;
    ReferralService referral;
    ActivationCodeUtil codeUtil;
    MemberService members;
    ActivationService activation;
    Agent agent;

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        agentRepo = mock(AgentRepository.class);
        codeRepo = mock(ActivationCodeRepository.class);
        actLogRepo = mock(ActivationLogRepository.class);
        changeLogRepo = mock(MemberChangeLogRepository.class);
        quotaLogRepo = mock(QuotaLogRepository.class);
        referral = mock(ReferralService.class);
        SystemConfigService sys = mock(SystemConfigService.class);
        when(sys.getInt(anyString(), anyInt())).thenReturn(12);
        SrtPointsService srt = mock(SrtPointsService.class);
        codeUtil = new ActivationCodeUtil();
        ReflectionTestUtils.setField(codeUtil, "masterSecret", "unit-test-secret");

        members = new MemberService();
        ReflectionTestUtils.setField(members, "userRepository", userRepo);
        ReflectionTestUtils.setField(members, "agentRepository", agentRepo);
        ReflectionTestUtils.setField(members, "activationCodeRepository", codeRepo);
        ReflectionTestUtils.setField(members, "activationLogRepository", actLogRepo);
        ReflectionTestUtils.setField(members, "memberChangeLogRepository", changeLogRepo);
        ReflectionTestUtils.setField(members, "quotaLogRepository", quotaLogRepo);
        ReflectionTestUtils.setField(members, "referralService", referral);
        ReflectionTestUtils.setField(members, "systemConfigService", sys);
        ReflectionTestUtils.setField(members, "srtPointsService", srt);
        ReflectionTestUtils.setField(members, "memberOwnership", mock(MemberOwnership.class));
        ReflectionTestUtils.setField(members, "activationCodeUtil", codeUtil);
        ReflectionTestUtils.setField(members, "userExpireDays", 365);
        ReflectionTestUtils.setField(members, "codeExpireDays", 30);

        activation = new ActivationService();
        ReflectionTestUtils.setField(activation, "userRepository", userRepo);
        ReflectionTestUtils.setField(activation, "agentRepository", agentRepo);
        ReflectionTestUtils.setField(activation, "activationCodeRepository", codeRepo);
        ReflectionTestUtils.setField(activation, "activationLogRepository", actLogRepo);
        ReflectionTestUtils.setField(activation, "quotaLogRepository", quotaLogRepo);
        ReflectionTestUtils.setField(activation, "referralService", referral);
        ReflectionTestUtils.setField(activation, "systemConfigService", sys);
        ReflectionTestUtils.setField(activation, "srtPointsService", srt);
        ReflectionTestUtils.setField(activation, "activationCodeUtil", codeUtil);
        ReflectionTestUtils.setField(activation, "userExpireDays", 365);
        ReflectionTestUtils.setField(activation, "codeExpireDays", 30);

        agent = new Agent("shiji001", "x", "shiji");
        ReflectionTestUtils.setField(agent, "id", 5L);
        agent.setQuotaSd(5);
        agent.setQuotaHd(5);
        agent.setQuotaFhd(5);
        agent.setQuota4k(5);
        agent.setQuotaDailyTrial(5);
        agent.setQuotaUpgradeHd(5);
        agent.setQuotaUpgradeFhd(5);
        agent.setQuotaUpgrade4k(5);
        when(agentRepo.findById(5L)).thenReturn(Optional.of(agent));
        when(codeRepo.findUnusedUpgradeCode(anyLong(), anyInt(), anyInt(), any())).thenReturn(List.of());
        when(codeRepo.existsByCode(anyString())).thenReturn(false);
    }

    User user(long id, String name, String deviceId, Integer level) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername(name);
        u.setNickname(name);
        u.setUserType(UserType.VIP_VIEW);
        u.setDeviceId(deviceId);
        if (level != null) {
            u.setActivated(1);
            u.setActivationLevel(level);
            u.setActivationExpireAt(LocalDateTime.now().plusDays(100));
        }
        when(userRepo.findById(id)).thenReturn(Optional.of(u));
        when(userRepo.findByUsername(name)).thenReturn(Optional.of(u));
        return u;
    }

    QuotaLog onlyQuotaLog() {
        ArgumentCaptor<QuotaLog> c = ArgumentCaptor.forClass(QuotaLog.class);
        verify(quotaLogRepo, times(1)).save(c.capture());
        return c.getValue();
    }

    ActivationCode firstSavedCode() {
        ArgumentCaptor<ActivationCode> c = ArgumentCaptor.forClass(ActivationCode.class);
        verify(codeRepo, atLeastOnce()).save(c.capture());
        return c.getAllValues().get(0);
    }

    String onlyChangeRemark() {
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changeLogRepo, times(1)).save(c.capture());
        return c.getValue().getRemark();
    }

    /** 现成的码：签名用真工具算，App 输码要验签 */
    ActivationCode existingCode(int level, int codeType) {
        String code = codeUtil.generateCode(5L, level, codeType);
        ActivationCode ac = new ActivationCode(code, level, codeType, 5L, LocalDateTime.now().plusDays(30),
                codeUtil.generateSignature(code, 5L, level, codeType));
        when(codeRepo.findByCode(code)).thenReturn(Optional.of(ac));
        return ac;
    }

    // ---------- 后台激活 ----------

    @Test
    void otgAccountBackendActivateUsesOtgQuota() {
        User u = user(1L, "otguser", OTG_DEVICE, null);
        agent.addOtgQuotaByLevel(2, 3);

        Map<String, Object> res = members.activateByAgentWithLevel(5L, 1L, 2, 1, null, "张三", "1.1.1.1");

        assertEquals(2, agent.getOtgQuotaByLevel(2), "扣 OTG-2 配额");
        assertEquals(5, agent.getQuotaHd(), "主版超清配额不动");
        assertEquals(2, u.getActivationLevel());
        assertTrue(u.isActivationValid());
        ActivationCode saved = firstSavedCode();
        assertEquals(ActivationCode.CODE_TYPE_OTG, saved.getCodeType(), "生成的是 OTG码");
        assertEquals(2, saved.getLevel());
        assertEquals(1, saved.getStatus());
        QuotaLog ql = onlyQuotaLog();
        assertEquals(14, ql.getLevel(), "配额流水记 OTG-2（类型 14）");
        assertEquals(-1, ql.getAmount());
        assertTrue(ql.getReason().contains("后台激活 otguser"));
        assertTrue(onlyChangeRemark().contains("消耗OTG-2配额"));
        assertEquals(ActivationCode.CODE_TYPE_OTG, res.get("codeType"));
        assertTrue(String.valueOf(res.get("message")).contains("OTG-2"));
        verify(referral, never()).onPaidActivation(any());
    }

    @Test
    void otgAccountBackendActivateFailsWithoutOtgQuotaEvenIfNormalQuotaLeft() {
        user(1L, "otguser", OTG_DEVICE, null);

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> members.activateByAgentWithLevel(5L, 1L, 2, 1, null, "张三", "1.1.1.1"));

        assertTrue(e.getMessage().contains("OTG-2配额不足"), e.getMessage());
        assertEquals(5, agent.getQuotaHd());
        verify(quotaLogRepo, never()).save(any());
        verify(codeRepo, never()).save(any());
    }

    @Test
    void otgAccountCannotOpenLevel5() {
        user(1L, "otguser", OTG_DEVICE, null);
        agent.setQuotaLv5(3);

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> members.activateByAgentWithLevel(5L, 1L, 5, 1, null, "张三", "1.1.1.1"));

        assertTrue(e.getMessage().contains("OTG 专版只有 OTG-1~OTG-4"), e.getMessage());
        assertEquals(3, agent.getQuotaLv5());
    }

    @Test
    void normalAccountBackendActivateUnchangedAndLogged() {
        User u = user(2L, "iosuser", IOS_DEVICE, null);
        agent.addOtgQuotaByLevel(2, 3);

        members.activateByAgentWithLevel(5L, 2L, 2, 1, "备注", "张三", "1.1.1.1");

        assertEquals(4, agent.getQuotaHd(), "扣主版超清配额");
        assertEquals(3, agent.getOtgQuotaByLevel(2), "OTG 配额不动");
        assertEquals(2, u.getActivationLevel());
        assertEquals(ActivationCode.CODE_TYPE_NORMAL, firstSavedCode().getCodeType());
        QuotaLog ql = onlyQuotaLog();
        assertEquals(2, ql.getLevel());
        assertEquals(-1, ql.getAmount());
        verify(referral, times(1)).onPaidActivation(u);
    }

    @Test
    void dailyTrialOnOtgAccountStillUsesDailyTrialQuota() {
        user(1L, "otguser", OTG_DEVICE, null);
        agent.addOtgQuotaByLevel(4, 3);

        members.activateByAgentWithLevel(5L, 1L, 4, 3, null, "张三", "1.1.1.1");

        assertEquals(4, agent.getQuotaDailyTrial());
        assertEquals(3, agent.getOtgQuotaByLevel(4));
        assertEquals(ActivationCode.CODE_TYPE_DAILY_TRIAL, firstSavedCode().getCodeType());
        assertEquals(8, onlyQuotaLog().getLevel(), "日试用配额类型 8");
    }

    // ---------- 后台升级 ----------

    @Test
    void otgAccountBackendUpgradeUsesOtgUpgradeQuotaAndAllowsSkip() {
        User u = user(1L, "otguser", OTG_DEVICE, 1);
        agent.addOtgUpgradeQuotaByLevel(4, 2);

        Map<String, Object> res = members.upgradeByAgentWithLevel(5L, 1L, 4, "1.1.1.1");

        assertEquals(4, u.getActivationLevel(), "1 → 4 一次到位");
        assertEquals(1, agent.getOtgUpgradeQuotaByLevel(4), "扣 1 张 OTG-4 升级码");
        assertEquals(5, agent.getQuotaUpgrade4k(), "主版超高帧升级码配额不动");
        assertEquals(ActivationCode.CODE_TYPE_OTG_UPGRADE, firstSavedCode().getCodeType());
        QuotaLog ql = onlyQuotaLog();
        assertEquals(22, ql.getLevel(), "配额流水记 OTG-4 升级码（类型 22）");
        assertEquals(-1, ql.getAmount());
        assertTrue(ql.getReason().contains("越级"), ql.getReason());
        String remark = onlyChangeRemark();
        assertTrue(remark.contains("OTG-4升级码") && remark.contains("高清 → 超高帧（越级）"), remark);
        assertEquals(1, res.get("remainingQuota"));
        verify(codeRepo).findUnusedUpgradeCode(eq(5L), eq(4), eq(ActivationCode.CODE_TYPE_OTG_UPGRADE), any());
    }

    @Test
    void otgAccountBackendUpgradeFailsWithoutOtgUpgradeQuota() {
        User u = user(1L, "otguser", OTG_DEVICE, 1);

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> members.upgradeByAgentWithLevel(5L, 1L, 3, "1.1.1.1"));

        assertTrue(e.getMessage().contains("OTG-3升级码配额不足"), e.getMessage());
        assertEquals(1, u.getActivationLevel());
        assertEquals(5, agent.getQuotaUpgradeFhd());
        verify(quotaLogRepo, never()).save(any());
    }

    @Test
    void normalAccountBackendUpgradeSkipLoggedWithQuotaType() {
        User u = user(2L, "iosuser", IOS_DEVICE, 1);

        members.upgradeByAgentWithLevel(5L, 2L, 4, "1.1.1.1");

        assertEquals(4, u.getActivationLevel());
        assertEquals(4, agent.getQuotaUpgrade4k(), "只扣 1 张超高帧升级码");
        assertEquals(5, agent.getQuotaUpgradeHd());
        assertEquals(5, agent.getQuotaUpgradeFhd());
        assertEquals(ActivationCode.CODE_TYPE_UPGRADE, firstSavedCode().getCodeType());
        QuotaLog ql = onlyQuotaLog();
        assertEquals(7, ql.getLevel(), "超高帧升级码配额类型 7");
        assertTrue(ql.getReason().contains("高清 → 超高帧（越级）"), ql.getReason());
        assertTrue(onlyChangeRemark().contains("（越级）"));
    }

    @Test
    void oneStepUpgradeIsNotMarkedAsSkip() {
        user(2L, "iosuser", IOS_DEVICE, 3);

        members.upgradeByAgentWithLevel(5L, 2L, 4, "1.1.1.1");

        assertFalse(onlyChangeRemark().contains("越级"));
        assertFalse(onlyQuotaLog().getReason().contains("越级"));
    }

    @Test
    void existingUpgradeCodeIsUsedWithoutSecondQuotaLog() {
        User u = user(2L, "iosuser", IOS_DEVICE, 2);
        ActivationCode ready = existingCode(4, ActivationCode.CODE_TYPE_UPGRADE);
        when(codeRepo.findUnusedUpgradeCode(eq(5L), eq(4), eq(ActivationCode.CODE_TYPE_UPGRADE), any())).thenReturn(List.of(ready));

        members.upgradeByAgentWithLevel(5L, 2L, 4, "1.1.1.1");

        assertEquals(4, u.getActivationLevel());
        assertEquals(5, agent.getQuotaUpgrade4k(), "用现成的码不再扣配额");
        assertEquals(1, ready.getStatus());
        verify(quotaLogRepo, never()).save(any());
        assertTrue(onlyChangeRemark().contains("使用已有"));
    }

    @Test
    void upgradeWithCodeChecksOtgMatchBothWays() {
        User otg = user(1L, "otguser", OTG_DEVICE, 1);
        User ios = user(2L, "iosuser", IOS_DEVICE, 1);
        ActivationCode normalUp = existingCode(3, ActivationCode.CODE_TYPE_UPGRADE);
        ActivationCode otgUp = existingCode(3, ActivationCode.CODE_TYPE_OTG_UPGRADE);

        RuntimeException e1 = assertThrows(RuntimeException.class,
                () -> members.upgradeByAgentWithCode(5L, 1L, normalUp.getCode(), "1.1.1.1"));
        assertTrue(e1.getMessage().contains("请使用 OTG升级码"), e1.getMessage());
        RuntimeException e2 = assertThrows(RuntimeException.class,
                () -> members.upgradeByAgentWithCode(5L, 2L, otgUp.getCode(), "1.1.1.1"));
        assertTrue(e2.getMessage().contains("只能用于 OTG 专版账号"), e2.getMessage());
        assertEquals(1, otg.getActivationLevel());
        assertEquals(1, ios.getActivationLevel());

        members.upgradeByAgentWithCode(5L, 1L, otgUp.getCode(), "1.1.1.1");
        members.upgradeByAgentWithCode(5L, 2L, normalUp.getCode(), "1.1.1.1");
        assertEquals(3, otg.getActivationLevel());
        assertEquals(3, ios.getActivationLevel());
        assertEquals(1, otgUp.getStatus());
        assertEquals(1, normalUp.getStatus());
        verify(actLogRepo, times(2)).save(any());
    }

    // ---------- 生成码 / App 输码 ----------

    @Test
    void generateOtgUpgradeCodesDeductsOtgUpgradeQuota() {
        agent.addOtgUpgradeQuotaByLevel(3, 4);

        List<String> codes = activation.generateCodes(5L, 3, ActivationCode.CODE_TYPE_OTG_UPGRADE, 2);

        assertEquals(2, codes.size());
        assertEquals(2, agent.getOtgUpgradeQuotaByLevel(3));
        assertEquals(5, agent.getQuotaUpgradeFhd());
        assertEquals('T', codes.get(0).replace("-", "").charAt(10), "OTG升级码类型位 T");
        QuotaLog ql = onlyQuotaLog();
        assertEquals(21, ql.getLevel());
        assertEquals(-2, ql.getAmount());
        assertEquals("生成OTG-3升级码", ql.getReason());
        assertThrows(RuntimeException.class, () -> activation.generateCodes(5L, 1, ActivationCode.CODE_TYPE_OTG_UPGRADE, 1));
        assertThrows(RuntimeException.class, () -> activation.generateCodes(5L, 4, ActivationCode.CODE_TYPE_OTG_UPGRADE, 1));
    }

    @Test
    void generateUpgradeAndDailyCodesLogTheirOwnQuotaType() {
        activation.generateCodes(5L, 3, ActivationCode.CODE_TYPE_UPGRADE, 1);
        activation.generateCodes(5L, 4, ActivationCode.CODE_TYPE_DAILY_TRIAL, 1);
        activation.generateCodes(5L, 2, ActivationCode.CODE_TYPE_NORMAL, 1);

        ArgumentCaptor<QuotaLog> c = ArgumentCaptor.forClass(QuotaLog.class);
        verify(quotaLogRepo, times(3)).save(c.capture());
        assertEquals(6, c.getAllValues().get(0).getLevel(), "超高清升级码 = 6");
        assertEquals(8, c.getAllValues().get(1).getLevel(), "日试用码 = 8");
        assertEquals(2, c.getAllValues().get(2).getLevel(), "超清 = 2");
    }

    @Test
    void appRedeemOtgUpgradeCodeOnlyOnOtgDevice() {
        User otg = user(1L, "otguser", OTG_DEVICE, 1);
        User ios = user(2L, "iosuser", IOS_DEVICE, 1);
        ActivationCode otgUp = existingCode(3, ActivationCode.CODE_TYPE_OTG_UPGRADE);
        ActivationCode normalUp = existingCode(3, ActivationCode.CODE_TYPE_UPGRADE);

        RuntimeException e1 = assertThrows(RuntimeException.class,
                () -> activation.activate("iosuser", otgUp.getCode(), "1.1.1.1", "app"));
        assertTrue(e1.getMessage().contains("OTG升级码只能在 OTG 专版"), e1.getMessage());
        RuntimeException e2 = assertThrows(RuntimeException.class,
                () -> activation.activate("otguser", normalUp.getCode(), "1.1.1.1", "app"));
        assertTrue(e2.getMessage().contains("请使用 OTG升级码"), e2.getMessage());
        assertEquals(1, ios.getActivationLevel());

        LocalDateTime expireBefore = otg.getActivationExpireAt();
        Map<String, Object> res = activation.activate("otguser", otgUp.getCode(), "1.1.1.1", "app");

        assertEquals(3, otg.getActivationLevel(), "1 → 3 越级");
        assertEquals(expireBefore, otg.getActivationExpireAt(), "升级不改到期");
        assertEquals(1, otgUp.getStatus());
        assertEquals(Boolean.TRUE, res.get("isOtg"));
        assertEquals(ActivationCode.CODE_TYPE_OTG_UPGRADE, res.get("codeType"));
        verify(referral, never()).onPaidActivation(any());
    }
}
