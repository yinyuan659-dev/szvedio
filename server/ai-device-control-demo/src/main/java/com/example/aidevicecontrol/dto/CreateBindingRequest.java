package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;

public class CreateBindingRequest {
    
    @NotBlank(message = "设备端用户名不能为空")
    private String deviceUsername;
    
    @NotBlank(message = "控制端用户名不能为空")
    private String controlUsername;
    
    // Getters and Setters
    public String getDeviceUsername() { return deviceUsername; }
    public void setDeviceUsername(String deviceUsername) { this.deviceUsername = deviceUsername; }
    
    public String getControlUsername() { return controlUsername; }
    public void setControlUsername(String controlUsername) { this.controlUsername = controlUsername; }
}

