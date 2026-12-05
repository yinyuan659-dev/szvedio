package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.util.NodeLevel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NodeLevelGroupTest {

    User member(boolean srtFull, LocalDateTime srtExpire) {
        User u = new User();
        u.setDeviceId("androidsrtE8EA88AE8E42D69EAA501EE7A1D86D73");
        if (srtFull) {
            u.setSrtFullActivated(1);
            u.setSrtFullExpireAt(srtExpire);
        }
        return u;
    }

    User level(int lv) {
        User u = member(false, null);
        u.setActivationLevel(lv);
        u.setActivated(1);
        u.setActivationExpireAt(LocalDateTime.now().plusDays(3));
        return u;
    }

    @Test
    void accountGroup() {
        LocalDateTime future = LocalDateTime.now().plusDays(3);
        assertEquals(NodeLevel.TRIAL, NodeLevel.of(member(true, future), false), "只开 SRT全码没开会员 = 非会员");
        assertEquals(NodeLevel.TRIAL, NodeLevel.of(member(false, null), false));
        assertEquals(NodeLevel.L1, NodeLevel.of(member(false, null), true), "会员没 SRT全码 = 级别 1");

        assertEquals(NodeLevel.L1, NodeLevel.of(level(2), true), "等级 2 最高 1440×1080 = 级别 1");
        assertEquals(NodeLevel.L2, NodeLevel.of(level(3), true), "等级 3 能用 1920×1080 = 级别 2");
        assertEquals(NodeLevel.L2, NodeLevel.of(level(4), true), "等级 4 = 级别 2");
        assertEquals(NodeLevel.L2, NodeLevel.of(level(5), true), "第 5 级没开 SRT全码 = 级别 2");
        assertEquals(NodeLevel.TRIAL, NodeLevel.of(level(5), false), "第 5 级但不是会员 = 非会员");

        assertEquals(NodeLevel.L2, NodeLevel.of(member(true, future), true), "SRT全码有效 = 级别 2");
        assertEquals(NodeLevel.L2, NodeLevel.of(member(true, null), true), "SRT全码永久 = 级别 2");
        assertEquals(NodeLevel.L1, NodeLevel.of(member(true, LocalDateTime.now().minusMinutes(1)), true), "SRT全码过期、等级 < 3 = 级别 1");

        User blocked = member(true, future);
        blocked.setSrtHighDisabled(1);
        assertEquals(NodeLevel.L2, NodeLevel.of(blocked, true), "停用 SRT码档仍能用 1920×1080 = 级别 2");
        User blockedLv2 = level(2);
        blockedLv2.setSrtHighDisabled(1);
        assertEquals(NodeLevel.L1, NodeLevel.of(blockedLv2, true), "停用 SRT码档、等级 2 = 级别 1");

        User otg = member(true, future);
        otg.setDeviceId("android1234567890ABCDEFotg");
        otg.setActivationLevel(5);
        assertEquals(NodeLevel.OTG_MEMBER, NodeLevel.of(otg, true), "OTG 会员单独一组");
        assertEquals(NodeLevel.OTG_TRIAL, NodeLevel.of(otg, false), "OTG 非会员单独一组");
    }

    @Test
    void otgGroupsSeparate() {
        // 118 = 非会员 + OTG 非会员，211 = 会员级别1 + OTG 会员，103 = 会员级别1+2、不给 OTG
        StreamIpConfig n118 = srs(12, 4);
        n118.setOtgGroup(NodeLevel.OTG_BIT_TRIAL);
        StreamIpConfig n211 = srs(15, 1);
        n211.setOtgGroup(NodeLevel.OTG_BIT_MEMBER);
        StreamIpConfig n103 = srs(3, 3);
        StreamIpConfig both = srs(20, 3);
        both.setOtgGroup(NodeLevel.OTG_BITS_ALL);
        List<StreamIpConfig> s = List.of(n118, n211, n103, both);

        assertEquals(List.of(15L, 20L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.OTG_MEMBER)));
        assertEquals(List.of(12L, 20L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.OTG_TRIAL)));
        // Android / iOS 不看 otg_group
        assertEquals(List.of(15L, 3L, 20L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.L1)));
        assertEquals(List.of(12L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.TRIAL)));
        // 一台 OTG 节点都没有 = 空（不借 Android / iOS 的节点）
        assertEquals(List.of(), srsIds(StreamIpConfigService.levelGroup(List.of(n103), NodeLevel.OTG_MEMBER)));
        // 非法值按 0（不给 OTG）
        StreamIpConfig bad = srs(30, 1);
        bad.setOtgGroup(9);
        assertEquals(List.of(), srsIds(StreamIpConfigService.levelGroup(List.of(bad), NodeLevel.OTG_TRIAL)));
    }

    StreamIpConfig srs(long id, Integer mask) {
        StreamIpConfig n = new StreamIpConfig();
        ReflectionTestUtils.setField(n, "id", id);
        n.setNodeLevel(mask);
        return n;
    }

    SrtNode srt(long id, Integer mask) {
        SrtNode n = new SrtNode();
        ReflectionTestUtils.setField(n, "id", id);
        n.setNodeLevel(mask);
        return n;
    }

    List<Long> srsIds(List<StreamIpConfig> l) {
        List<Long> out = new ArrayList<>();
        for (StreamIpConfig n : l) out.add(n.getId());
        return out;
    }

    List<Long> srtIds(List<SrtNode> l) {
        List<Long> out = new ArrayList<>();
        for (SrtNode n : l) out.add(n.getId());
        return out;
    }

    @Test
    void nodeSetsDoNotCross() {
        // id = 掩码：1 只级别1、2 只级别2、3 级别1+2、4 只非会员、5 级别1+非会员、6 级别2+非会员、7 全部
        List<StreamIpConfig> s = new ArrayList<>();
        List<SrtNode> t = new ArrayList<>();
        for (int m = 1; m <= 7; m++) { s.add(srs(m, m)); t.add(srt(m, m)); }
        assertEquals(List.of(1L, 3L, 5L, 7L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.L1)));
        assertEquals(List.of(2L, 3L, 6L, 7L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.L2)));
        assertEquals(List.of(4L, 5L, 6L, 7L), srsIds(StreamIpConfigService.levelGroup(s, NodeLevel.TRIAL)));
        assertEquals(List.of(1L, 3L, 5L, 7L), srtIds(SrtNodeService.levelGroup(t, NodeLevel.L1)));
        assertEquals(List.of(2L, 3L, 6L, 7L), srtIds(SrtNodeService.levelGroup(t, NodeLevel.L2)));
        assertEquals(List.of(4L, 5L, 6L, 7L), srtIds(SrtNodeService.levelGroup(t, NodeLevel.TRIAL)));

        // 没有级别 2 节点：不退回级别 1
        List<StreamIpConfig> onlyL1 = List.of(srs(1, 1), srs(4, 4));
        assertEquals(List.of(), srsIds(StreamIpConfigService.levelGroup(onlyL1, NodeLevel.L2)));
        assertEquals(List.of(), srtIds(SrtNodeService.levelGroup(List.of(srt(1, 1), srt(4, 4)), NodeLevel.L2)));
        // 没有级别 1 节点：不借级别 2
        assertEquals(List.of(), srsIds(StreamIpConfigService.levelGroup(List.of(srs(2, 2)), NodeLevel.L1)));
        // NULL / 非法掩码按级别 1
        assertEquals(List.of(9L), srsIds(StreamIpConfigService.levelGroup(List.of(srs(9, null)), NodeLevel.L1)));
    }
}
