package com.example.aidevicecontrol.dto;

import com.example.aidevicecontrol.security.SubAccountContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 二级代理后台（网页 + 记事本）各个列表共用的搜索条件，直接从请求参数里取，没传 / 传空 = 不限。所有条件是「并且」。
 *
 *   keyword       关键词
 *   keywordField  关键词搜哪一项：nickname 昵称 / deviceId 设备号 / remark 备注 / ownerRemark 账号所属人备注，不传 = 都搜
 *   userId        只看这一个账号
 *   platform      会员类型（和总后台用户管理同一套）：VIP_VIEW=iOS、ANDROID_VIEW、ANDROID_OTG_VIEW、ANDROID_SRT_VIEW、ANDROID_CS_VIEW、ANDROID_JFQ_VIEW
 *   level         等级，0 = 未开通 / 试用
 *   banned        1 封禁 / 0 正常
 *   openType      开通方式：normal 正式 / trial 日试用 / otg OTG码 / srt SRT全码 / upgraded 用过升级码
 *   sub           谁开通 / 操作的：none 二级代理本人 / any 任意子帐户 / 数字 = 某个子帐户的 id
 *   timeField     时间搜哪一项（会员列表）：created 注册 / activated 开通 / expire 到期 / login 最近登录
 *   from / to     yyyy-MM-dd 或 yyyy-MM-dd HH:mm，两头都包含
 *   type          日志各自的类型；success 开通日志的结果 1 / 0
 *   status        码的状态 / PC 账号的状态
 */
public record AgentSearchQuery(String keyword, String keywordField, Long userId, String platform, Integer level, Integer banned,
                               String openType, String sub, String timeField, LocalDateTime from, LocalDateTime toExclusive,
                               String type, Integer success, String status) {

    public static final String SUB_SELF = "none";
    public static final String SUB_ANY = "any";

    private static final Set<String> PLATFORMS = Set.of("VIP_VIEW", "ANDROID_VIEW", "ANDROID_OTG_VIEW", "ANDROID_SRT_VIEW",
            "ANDROID_CS_VIEW", "ANDROID_JFQ_VIEW");
    private static final Set<String> KEYWORD_FIELDS = Set.of("nickname", "deviceId", "remark", "ownerRemark");
    private static final Set<String> OPEN_TYPES = Set.of("normal", "trial", "otg", "srt", "upgraded");
    private static final Set<String> TIME_FIELDS = Set.of("created", "activated", "expire", "login");
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static AgentSearchQuery of(Map<String, String> p) {
        String sub = text(p, "sub");
        if (sub != null) {
            // 子帐户看不到「哪个子帐户开的」这个筛选：这是二级代理管自己人用的
            if (SubAccountContext.active()) throw new RuntimeException("只有二级代理可以按子帐户搜索");
            if (!SUB_SELF.equals(sub) && !SUB_ANY.equals(sub)) number(p, "sub");
        }
        LocalDateTime from = time(text(p, "from"), false);
        LocalDateTime to = time(text(p, "to"), true);
        if (from != null && to != null && !from.isBefore(to)) throw new RuntimeException("开始时间不能晚于结束时间");
        Long userId = number(p, "userId");
        Long level = number(p, "level");
        Long banned = number(p, "banned");
        Long success = number(p, "success");
        String keyword = text(p, "keyword");
        if (keyword != null && keyword.length() > 100) throw new RuntimeException("关键词太长");
        return new AgentSearchQuery(keyword, oneOf(p, "keywordField", KEYWORD_FIELDS), userId,
                oneOf(p, "platform", PLATFORMS), level == null ? null : level.intValue(), banned == null ? null : banned.intValue(),
                oneOf(p, "openType", OPEN_TYPES), sub, oneOf(p, "timeField", TIME_FIELDS), from, to,
                text(p, "type"), success == null ? null : success.intValue(), text(p, "status"));
    }

    /** 某个子帐户的 id；不是按具体子帐户搜时为 null */
    public Long subAccountId() {
        return sub == null || SUB_SELF.equals(sub) || SUB_ANY.equals(sub) ? null : Long.valueOf(sub);
    }

    /** type 是数字编号的（配额类型 / PC 操作类型 / 码类型），可以逗号分隔多个 */
    public List<Integer> typeNumbers() {
        if (type == null) return List.of();
        try {
            return java.util.Arrays.stream(type.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf).toList();
        } catch (NumberFormatException e) {
            throw new RuntimeException("类型参数不对");
        }
    }

    /** status 是数字编号的（码的状态） */
    public Integer statusNumber() {
        if (status == null) return null;
        try {
            return Integer.valueOf(status);
        } catch (NumberFormatException e) {
            throw new RuntimeException("搜索条件 status 不对");
        }
    }

    private static String text(Map<String, String> p, String key) {
        String v = p.get(key);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String oneOf(Map<String, String> p, String key, Set<String> allowed) {
        String v = text(p, key);
        if (v != null && !allowed.contains(v)) throw new RuntimeException("搜索条件 " + key + " 不对");
        return v;
    }

    private static Long number(Map<String, String> p, String key) {
        String v = text(p, key);
        if (v == null) return null;
        try {
            return Long.valueOf(v);
        } catch (NumberFormatException e) {
            throw new RuntimeException("搜索条件 " + key + " 不对");
        }
    }

    /** 终点返回「不含」的那一刻：只写日期 = 第二天 0 点，写到分 = 下一分钟 */
    private static LocalDateTime time(String v, boolean end) {
        if (v == null) return null;
        String s = v.replace('T', ' ');
        try {
            if (s.length() <= 10) {
                LocalDate d = LocalDate.parse(s);
                return (end ? d.plusDays(1) : d).atTime(LocalTime.MIDNIGHT);
            }
            LocalDateTime t = LocalDateTime.parse(s.substring(0, Math.min(16, s.length())), MINUTE);
            return end ? t.plusMinutes(1) : t;
        } catch (DateTimeParseException e) {
            throw new RuntimeException("时间格式不对：" + v);
        }
    }
}
