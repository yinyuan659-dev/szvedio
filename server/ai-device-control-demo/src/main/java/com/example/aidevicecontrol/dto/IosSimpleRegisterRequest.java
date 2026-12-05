package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * iOS简化注册请求
 * 只需要用户名、密码、昵称、二级密码
 * 设备号后端自动生成，密保问题答案默认为1、2、3
 * 注册的账户不验证设备号
 */
public class IosSimpleRegisterRequest {
    
    @NotBlank(message = "用户名不能为空")
    @Size(min = 8, max = 15, message = "用户名必须是8-15位")
    @Pattern(regexp = "^[a-zA-Z0-9-]+$", message = "用户名只能包含字母、数字和横线")
    private String username;
    
    @NotBlank(message = "昵称不能为空")
    @Size(min = 1, max = 50, message = "昵称长度必须在1-50位之间")
    private String nickname;
    
    @NotBlank(message = "密码不能为空")
    @Size(min = 1, max = 20, message = "密码长度必须在1-20位之间")
    private String password;
    
    @NotBlank(message = "二级密码不能为空")
    @Size(min = 1, max = 20, message = "二级密码长度必须在1-20位之间")
    private String secondaryPassword;
    
    // Getters and Setters
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getSecondaryPassword() { return secondaryPassword; }
    public void setSecondaryPassword(String secondaryPassword) { this.secondaryPassword = secondaryPassword; }
}

