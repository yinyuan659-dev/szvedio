package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ChangePasswordRequest {
    
    @NotBlank(message = "原密码不能为空")
    private String oldPassword;
    
    @NotBlank(message = "新密码不能为空")
    @Size(min = 1, max = 20, message = "新密码长度必须在1-20个字符之间")
    private String newPassword;
    
    // 二级密码（iOS设备端修改密码时必填）
    private String secondaryPassword;

    // PC 账号改密码的图形验证码（开关同 PC 登录验证码）：点选 / 滑块交 captchaTrack，数字计算交 captchaAnswer
    private String captchaId;
    private java.util.Map<String, Object> captchaTrack;
    private String captchaAnswer;

    public String getCaptchaId() { return captchaId; }
    public void setCaptchaId(String v) { this.captchaId = v; }
    public java.util.Map<String, Object> getCaptchaTrack() { return captchaTrack; }
    public void setCaptchaTrack(java.util.Map<String, Object> v) { this.captchaTrack = v; }
    public String getCaptchaAnswer() { return captchaAnswer; }
    public void setCaptchaAnswer(String v) { this.captchaAnswer = v; }
    
    public ChangePasswordRequest() {}
    
    public String getOldPassword() {
        return oldPassword;
    }
    
    public void setOldPassword(String oldPassword) {
        this.oldPassword = oldPassword;
    }
    
    public String getNewPassword() {
        return newPassword;
    }
    
    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }
    
    public String getSecondaryPassword() {
        return secondaryPassword;
    }
    
    public void setSecondaryPassword(String secondaryPassword) {
        this.secondaryPassword = secondaryPassword;
    }
}