package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.Agent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 搜会员搜全网还是名下，跟着权限走（12-31） */
class SearchScopeTest {

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    static Agent agent(boolean global) {
        Agent a = new Agent();
        a.setId(7L);
        a.setCanUpgradeAllMembers(global);
        return a;
    }

    static void login(Map<String, Integer> perms) { SubAccountContext.set(new SubAccountContext.Current(1L, 7L, "小王", "代理", perms)); }

    @Test
    void 二级代理_有任何一项全网权限就搜全网() {
        assertTrue(SubAccountPerms.canSearchAll(agent(true)));
        assertFalse(SubAccountPerms.canSearchAll(agent(false)));
        Agent lv5 = agent(false);
        lv5.setPermLv5Scope(2);
        assertTrue(SubAccountPerms.canSearchAll(lv5));
    }

    @Test
    void 子帐户_要自己开了全网_并且二级代理也有() {
        login(Map.of());
        assertFalse(SubAccountPerms.canSearchAll(agent(true)));
        login(Map.of("scopeAllStaff", 1));
        assertFalse(SubAccountPerms.canSearchAll(agent(true)), "全部员工只到二级代理名下");
        login(Map.of("scopeAllStaff", 1, "scopeGlobal", 1));
        assertTrue(SubAccountPerms.canSearchAll(agent(true)));
        assertFalse(SubAccountPerms.canSearchAll(agent(false)), "二级代理自己没有全网，分不出去");
    }
}
