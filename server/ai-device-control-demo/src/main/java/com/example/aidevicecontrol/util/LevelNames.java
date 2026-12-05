package com.example.aidevicecontrol.util;

/**
 * 会员等级名称（1=高清 2=超清 3=超高清 4=超高帧 5=超超高帧）。
 * 1~4 级名字固定；第 5 级名字总后台可改（system_config {@link #LEVEL5_NAME_KEY}），
 * SystemConfigService 启动时和保存该键时刷新这里的缓存，实体类等静态场景直接取。
 */
public final class LevelNames {

    public static final String LEVEL5_NAME_KEY = "level5.name";
    public static final String LEVEL5_DEFAULT_NAME = "超超高帧";
    public static final int MAX_LEVEL = 5;

    private static volatile String level5Name = LEVEL5_DEFAULT_NAME;

    private LevelNames() { }

    public static void setLevel5Name(String name) {
        level5Name = (name == null || name.isBlank()) ? LEVEL5_DEFAULT_NAME : name.trim();
    }

    public static String level5() {
        return level5Name;
    }

    /** 等级名；未知返回 "未知" */
    public static String name(int level) {
        switch (level) {
            case 1: return "高清";
            case 2: return "超清";
            case 3: return "超高清";
            case 4: return "超高帧";
            case 5: return level5Name;
            default: return "未知";
        }
    }

    public static boolean isValidLevel(Integer level) {
        return level != null && level >= 1 && level <= MAX_LEVEL;
    }
}
