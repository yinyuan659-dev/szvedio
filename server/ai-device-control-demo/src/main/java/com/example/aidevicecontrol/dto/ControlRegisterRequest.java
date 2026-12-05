package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class ControlRegisterRequest {
    
    @NotBlank(message = "用户名不能为空")
    @Size(min = 11, max = 24, message = "用户名必须是11-24位")
    @Pattern(regexp = "^[a-zA-Z0-9_-]+$", message = "用户名只能包含字母、数字、下划线和横线")
    private String username;
    
    @NotBlank(message = "密码不能为空")
    @Size(min = 1, max = 20, message = "密码长度必须在1-20位之间")
    private String password;
    
    @NotBlank(message = "昵称不能为空")
    @Size(min = 1, max = 30, message = "昵称长度必须在1-30位之间")
    private String nickname;

    private String pcDeviceId;
    
    // Getters and Setters
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }

    public String getPcDeviceId() { return pcDeviceId; }
    public void setPcDeviceId(String pcDeviceId) { this.pcDeviceId = pcDeviceId; }
}
