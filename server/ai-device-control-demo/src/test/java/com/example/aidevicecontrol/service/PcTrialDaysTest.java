package com.example.aidevicecontrol.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 新 PC 账号第一次选「AI全能版」登录送的体验时长（天）：默认 365，总后台可调（system_config pc.trial.days）。
 * 原来写死 1 个月，后台「PC 端等级默认时长」改了对新注册的账号没作用。
 */
class PcTrialDaysTest {

    private static int days(String configured) {
        SystemConfigService cfg = mock(SystemConfigService.class);
        when(cfg.getInt(PcActivationService.CFG_PC_TRIAL_DAYS, PcActivationService.DEFAULT_PC_TRIAL_DAYS))
                .thenAnswer(inv -> {
                    if (configured == null) return PcActivationService.DEFAULT_PC_TRIAL_DAYS;
                    try {
                        return Integer.parseInt(configured);
                    } catch (NumberFormatException e) {
                        return PcActivationService.DEFAULT_PC_TRIAL_DAYS;
                    }
                });
        return PcActivationService.trialDays(cfg);
    }

    @Test
    void defaultIs365WhenNotConfigured() {
        assertEquals(365, days(null));
    }

    @Test
    void usesConfiguredValue() {
        assertEquals(30, days("30"));
        assertEquals(1, days("1"));
        assertEquals(3650, days("3650"));
    }

    @Test
    void invalidValuesFallBackTo365() {
        assertEquals(365, days("0"));
        assertEquals(365, days("-5"));
        assertEquals(365, days("3651"));
        assertEquals(365, days("abc"));
    }
}
