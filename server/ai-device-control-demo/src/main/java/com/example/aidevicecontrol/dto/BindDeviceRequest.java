package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;

public class BindDeviceRequest {
    
    @NotBlank(message = "控制端用户名不能为空")
    private String controlUsername;
    
    @NotBlank(message = "二级密码不能为空")
    private String secondaryPassword;
    
    // Getters and Setters
    public String getControlUsername() { return controlUsername; }
    public void setControlUsername(String controlUsername) { this.controlUsername = controlUsername; }
    
    public String getSecondaryPassword() { return secondaryPassword; }
    public void setSecondaryPassword(String secondaryPassword) { this.secondaryPassword = secondaryPassword; }
}

