package com.example.aidevicecontrol.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DevicePlatformTest {

    @Test
    void displayName_matchesUserAdminLabels() {
        assertEquals("iOS", DevicePlatform.displayName("588EEE9AE9DE81BD50F92B08D68FA6F1"));
        assertEquals("Android", DevicePlatform.displayName("androidEC5F1C8B1868FC699E08D5CCF094A125"));
        assertEquals("Android-otg", DevicePlatform.displayName("androidEC5F1C8B1868FC699E08D5CCF094A125otg"));
        assertEquals("Android-srt", DevicePlatform.displayName("androidsrtABC"));
        assertEquals("Android-cs", DevicePlatform.displayName("androidcsABC"));
        assertEquals("Android-jfq", DevicePlatform.displayName("androidjfqABC"));
        assertEquals("-", DevicePlatform.displayName(""));
        assertEquals("-", DevicePlatform.displayName(null));
    }

    @Test
    void isJfh_excludesJfqAndCs() {
        assertTrue(DevicePlatform.isJfh("androidABC"));
        assertFalse(DevicePlatform.isJfh("androidcsABC"));
        assertFalse(DevicePlatform.isJfq("androidcsABC"));
        assertTrue(DevicePlatform.isJfq("androidjfqABC"));
        assertFalse(DevicePlatform.isJfh("androidjfqABC"));
        assertFalse(DevicePlatform.isCs("androidjfqABC"));
    }

    @Test
    void userListPlatform_hasJfq() {
        assertEquals("android_jfq", DevicePlatform.userListPlatform("androidjfqABC"));
        assertEquals("android_cs", DevicePlatform.userListPlatform("androidcsABC"));
        assertEquals("android", DevicePlatform.userListPlatform("androidABC"));
    }

    @Test
    void jfqTwin_onlyBetweenCsAndJfq() {
        assertEquals("androidjfqABC", DevicePlatform.jfqTwin("androidcsABC"));
        assertEquals("androidcsABC", DevicePlatform.jfqTwin("androidjfqABC"));
        assertNull(DevicePlatform.jfqTwin("androidABC"));
        assertNull(DevicePlatform.jfqTwin("androidsrtABC"));
        assertNull(DevicePlatform.jfqTwin(null));
        assertTrue(DevicePlatform.sameDevice("androidcsABC", "androidjfqABC"));
        assertFalse(DevicePlatform.sameDevice("androidcsABC", "androidjfqABD"));
        assertFalse(DevicePlatform.sameDevice("", ""));
    }

    @Test
    void searchable_至少6位_前缀不算() {
        for (String ok : new String[]{"5F3A9C", "androidcs5f3a9c", "ANDROIDJFQ5F3A9C11", "android5f3a9cotg", "PC_75D3F9", "5F3A-9C"})
            assertTrue(DevicePlatform.searchable(ok), ok);
        for (String no : new String[]{null, "", "android", "androidcs", "androidjfq", "androidsrt", "androidotg", "PC_75D", "5F3A9", "甲乙丙丁戊己"})
            assertFalse(DevicePlatform.searchable(no), String.valueOf(no));
    }
}
