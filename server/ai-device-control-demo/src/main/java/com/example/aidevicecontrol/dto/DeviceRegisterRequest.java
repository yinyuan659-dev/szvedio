package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class DeviceRegisterRequest {
    
    @NotBlank(message = "用户名不能为空")
    @Size(min = 8, max = 15, message = "用户名必须是8-15位")
    @Pattern(regexp = "^[a-zA-Z0-9-]+$", message = "用户名只能包含字母、数字和横线")
    private String username;
    
    @NotBlank(message = "昵称不能为空")
    @Size(min = 1, max = 50, message = "昵称长度必须在1-50位之间")
    private String nickname;
    
    @NotBlank(message = "设备ID不能为空")
    @Size(max = 64, message = "设备ID长度不能超过64位")
    private String deviceId;
    
    @NotBlank(message = "密码不能为空")
    @Size(min = 1, max = 20, message = "密码长度必须在1-20位之间")
    private String password;
    
    @NotBlank(message = "二级密码不能为空")
    @Size(min = 1, max = 20, message = "二级密码长度必须在1-20位之间")
    private String secondaryPassword;
    
    @NotBlank(message = "密保问题1不能为空")
    private String securityQuestion1;
    
    @NotBlank(message = "密保答案1不能为空")
    private String securityAnswer1;
    
    @NotBlank(message = "密保问题2不能为空")
    private String securityQuestion2;
    
    @NotBlank(message = "密保答案2不能为空")
    private String securityAnswer2;
    
    @NotBlank(message = "密保问题3不能为空")
    private String securityQuestion3;
    
    @NotBlank(message = "密保答案3不能为空")
    private String securityAnswer3;
    
    // 可选：设备机型（§56.9 Android 端注册时上报，如 "Xiaomi 14 Pro"）
    @Size(max = 100, message = "机型长度不能超过100位")
    private String deviceModel;
    
    // Getters and Setters
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getSecondaryPassword() { return secondaryPassword; }
    public void setSecondaryPassword(String secondaryPassword) { this.secondaryPassword = secondaryPassword; }
    
    public String getSecurityQuestion1() { return securityQuestion1; }
    public void setSecurityQuestion1(String securityQuestion1) { this.securityQuestion1 = securityQuestion1; }
    
    public String getSecurityAnswer1() { return securityAnswer1; }
    public void setSecurityAnswer1(String securityAnswer1) { this.securityAnswer1 = securityAnswer1; }
    
    public String getSecurityQuestion2() { return securityQuestion2; }
    public void setSecurityQuestion2(String securityQuestion2) { this.securityQuestion2 = securityQuestion2; }
    
    public String getSecurityAnswer2() { return securityAnswer2; }
    public void setSecurityAnswer2(String securityAnswer2) { this.securityAnswer2 = securityAnswer2; }
    
    public String getSecurityQuestion3() { return securityQuestion3; }
    public void setSecurityQuestion3(String securityQuestion3) { this.securityQuestion3 = securityQuestion3; }
    
    public String getSecurityAnswer3() { return securityAnswer3; }
    public void setSecurityAnswer3(String securityAnswer3) { this.securityAnswer3 = securityAnswer3; }
    
    public String getDeviceModel() { return deviceModel; }
    public void setDeviceModel(String deviceModel) { this.deviceModel = deviceModel; }
}

