package com.example.aidevicecontrol.enums;

public enum UserStatus {
    ACTIVE("有效"),
    EXPIRED("已过期"),
    SUSPENDED("已暂停");
    
    private final String description;
    
    UserStatus(String description) {
        this.description = description;
    }
    
    public String getDescription() {
        return description;
    }
}