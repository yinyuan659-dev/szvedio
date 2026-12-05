package com.example.aidevicecontrol.util;

import com.example.aidevicecontrol.entity.User;

import java.time.LocalDateTime;

/**
 * 推流节点分组（SRS 节点 stream_ip_config.node_level / SRT 节点 srt_node.node_level 共用）。
 *
 * <p>先按会员 / 非会员分开，两组互不借用（2026-11-04：试用账号拿到的节点 IP 被攻击只影响非会员，
 * 要碰会员节点得真开通）：</p>
 * <ul>
 *   <li>会员 · 级别 1（位 1）：只能用 1920 以下的档位（超低网 / 高清 / 超清 / 超高帧，等级 1、2）。</li>
 *   <li>会员 · 级别 2（位 2）：能用 1920 及以上的档位（含超高清 1920×1080）—— 等级 ≥ 3，或 SRT全码有效、App 支持
 *       （2026-11-05 用户「1920 以上包含 1920 是会员级别 2」）。总后台「停用 SRT码档」只停 1920×1440 及以上，照样按这条判。</li>
 *   <li>非会员（位 4）：试用、日试用、邀请日卡、会员已到期；只开 SRT全码没开会员的也算非会员。</li>
 * </ul>
 * 节点上存的是位掩码，一台节点可以同时在几组里（1 / 2 / 3 / 4 / 5 / 6 / 7），NULL / 非法值按 1。
 * 三组互不借用（2026-11-05 用户「不要相互串」）：级别 2 没有节点不退回级别 1、满了也不溢出到级别 1，运营手动调节点。
 *
 * <p>OTG 专版（android 前缀 + otg 后缀）和 Android / iOS 分开（2026-11-05 用户「otg 的节点单独分离出来…分会员和非会员即可」）：
 * 只用 SRS 节点，看节点的 otg_group（位 1 = OTG 会员，2 = OTG 非会员，NULL / 0 = 不给 OTG），不看 node_level；
 * 会员 / 非会员口径同上，两组互不借用，没有 / 全满都回节点繁忙。{@link #OTG_MEMBER} / {@link #OTG_TRIAL} 只是分配时传的组号。</p>
 */
public final class NodeLevel {

    public static final int L1 = 1;
    public static final int L2 = 2;

    /** 节点同时在会员级别 1 和级别 2 */
    public static final int BOTH = 3;

    /** 非会员（试用 / 日试用 / 会员到期） */
    public static final int TRIAL = 4;

    public static final int ALL = 7;

    /** OTG 会员 / OTG 非会员（分配时的组号，不是 node_level 的位） */
    public static final int OTG_MEMBER = 8;
    public static final int OTG_TRIAL = 16;

    /** stream_ip_config.otg_group 的位 */
    public static final int OTG_BIT_MEMBER = 1;
    public static final int OTG_BIT_TRIAL = 2;
    public static final int OTG_BITS_ALL = 3;

    /** 超高清 p4k（1920×1080）起用的会员等级，与 ThinConfigService.isQualityTypeAccessible 一致 */
    private static final int P4K_MIN_LEVEL = 3;

    private NodeLevel() { }

    /** 节点上存的位掩码：只认 1~7，其余（含 NULL）按 1 */
    public static int norm(Integer mask) {
        return mask != null && mask >= L1 && mask <= ALL ? mask : L1;
    }

    /** 节点是否在这一组里 */
    public static boolean has(int mask, int level) {
        return (norm(mask) & level) != 0;
    }

    public static boolean isOtgGroup(int level) {
        return level == OTG_MEMBER || level == OTG_TRIAL;
    }

    /** otg_group 只认 0~3，其余（含 NULL）= 0（不给 OTG） */
    public static int normOtg(Integer mask) {
        return mask != null && mask >= 0 && mask <= OTG_BITS_ALL ? mask : 0;
    }

    /** 节点是否在这个 OTG 组里（level = OTG_MEMBER / OTG_TRIAL） */
    public static boolean hasOtg(Integer otgMask, int level) {
        int bit = level == OTG_MEMBER ? OTG_BIT_MEMBER : level == OTG_TRIAL ? OTG_BIT_TRIAL : 0;
        return (normOtg(otgMask) & bit) != 0;
    }

    /** 账号该分到哪一组：OTG 专版单独两组；其余非会员一律 TRIAL，会员再看级别 */
    public static int of(User u, boolean member) {
        if (u != null && DevicePlatform.isOtg(u.getDeviceId())) return member ? OTG_MEMBER : OTG_TRIAL;
        if (!member) return TRIAL;
        if (u == null) return L1;
        String dev = u.getDeviceId();
        if (u.getActivationLevel() != null && u.getActivationLevel() >= P4K_MIN_LEVEL) return L2;
        boolean srtFull = DevicePlatform.supportsSrtFull(dev)
                && u.getSrtFullActivated() != null && u.getSrtFullActivated() == 1
                && (u.getSrtFullExpireAt() == null || u.getSrtFullExpireAt().isAfter(LocalDateTime.now()));
        return srtFull ? L2 : L1;
    }
}
