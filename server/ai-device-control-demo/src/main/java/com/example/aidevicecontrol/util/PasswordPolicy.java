package com.example.aidevicecontrol.util;

import java.util.Set;

/**
 * 后台 / 代理重置用户密码时的强度校验（2026-11-04：原来默认重置成 888888，被 103.214.175.86 批量撞库）
 */
public final class PasswordPolicy {

    private static final Set<String> WEAK = Set.of(
            "123456", "654321", "1234567", "12345678", "123456789", "1234567890", "87654321",
            "123123", "112233", "121212", "123321", "520520", "521521", "5201314", "1314520",
            "abc123", "abcdef", "qwerty", "qwe123", "password", "a123456", "123456a", "aa123456");

    private PasswordPolicy() {}

    /** 返回 null = 通过；否则返回给后台显示的原因 */
    public static String check(String password, String username) {
        if (password == null || password.trim().isEmpty()) {
            return "请输入新密码";
        }
        String p = password.trim();
        if (p.length() < 6 || p.length() > 20) {
            return "新密码长度需 6-20 位";
        }
        if (p.chars().distinct().count() == 1) {
            return "新密码不能是同一个字符重复（如 888888）";
        }
        if (WEAK.contains(p.toLowerCase())) {
            return "新密码太简单，请换一个";
        }
        if (username != null && p.equalsIgnoreCase(username.trim())) {
            return "新密码不能和账号相同";
        }
        return null;
    }
}
