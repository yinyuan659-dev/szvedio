package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class DeviceRegistrationRequest {
    
    @NotBlank(message = "设备ID不能为空")
    @Size(max = 64, message = "设备ID长度不能超过64个字符")
    private String deviceId;
    
    @NotBlank(message = "密码不能为空")
    @Size(min = 1, max = 20, message = "密码长度必须在1-20个字符之间")
    private String password;
    
    private String deviceName;
    
    // 构造函数
    public DeviceRegistrationRequest() {}
    
    public DeviceRegistrationRequest(String deviceId, String password, String deviceName) {
        this.deviceId = deviceId;
        this.password = password;
        this.deviceName = deviceName;
    }
    
    // Getters and Setters
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
}