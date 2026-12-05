package com.example.aidevicecontrol.enums;

public enum UserType {
    COLLECTOR("采集端"),
    CONTROLLER("控制端"),
    VIP_VIEW("设备端/查看端"),      // iOS设备端
    VIP_CONTROL("控制端"),
    ANDROID_VIEW("Android设备端");  // Android设备端（新增）
    
    private final String description;
    
    UserType(String description) {
        this.description = description;
    }
    
    public String getDescription() {
        return description;
    }
    
    /**
     * 判断是否是设备端类型（iOS设备端 或 Android设备端）
     */
    public boolean isDeviceType() {
        return this == VIP_VIEW || this == ANDROID_VIEW;
    }
}