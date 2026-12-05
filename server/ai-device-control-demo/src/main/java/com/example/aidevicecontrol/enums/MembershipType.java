package com.example.aidevicecontrol.enums;

public enum MembershipType {
    TRIAL("试用"),
    PERMANENT("永久会员"),
    MONTHLY("按月会员");
    
    private final String description;
    
    MembershipType(String description) {
        this.description = description;
    }
    
    public String getDescription() {
        return description;
    }
}