package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class ConfirmBindingRequest {
    
    @NotNull(message = "绑定ID不能为空")
    private Long bindingId;
    
    @NotBlank(message = "二级密码不能为空")
    private String secondaryPassword;
    
    // Getters and Setters
    public Long getBindingId() { return bindingId; }
    public void setBindingId(Long bindingId) { this.bindingId = bindingId; }
    
    public String getSecondaryPassword() { return secondaryPassword; }
    public void setSecondaryPassword(String secondaryPassword) { this.secondaryPassword = secondaryPassword; }
}

