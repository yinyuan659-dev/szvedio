package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ResetSecondaryPasswordRequest {
    
    @NotBlank(message = "用户名不能为空")
    private String username;
    
    @NotBlank(message = "密保答案1不能为空")
    private String securityAnswer1;
    
    @NotBlank(message = "密保答案2不能为空")
    private String securityAnswer2;
    
    @NotBlank(message = "密保答案3不能为空")
    private String securityAnswer3;
    
    @NotBlank(message = "新二级密码不能为空")
    @Size(min = 1, max = 20, message = "二级密码长度必须在1-20位之间")
    private String newSecondaryPassword;
    
    // Getters and Setters
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getSecurityAnswer1() { return securityAnswer1; }
    public void setSecurityAnswer1(String securityAnswer1) { this.securityAnswer1 = securityAnswer1; }
    
    public String getSecurityAnswer2() { return securityAnswer2; }
    public void setSecurityAnswer2(String securityAnswer2) { this.securityAnswer2 = securityAnswer2; }
    
    public String getSecurityAnswer3() { return securityAnswer3; }
    public void setSecurityAnswer3(String securityAnswer3) { this.securityAnswer3 = securityAnswer3; }
    
    public String getNewSecondaryPassword() { return newSecondaryPassword; }
    public void setNewSecondaryPassword(String newSecondaryPassword) { this.newSecondaryPassword = newSecondaryPassword; }
}

