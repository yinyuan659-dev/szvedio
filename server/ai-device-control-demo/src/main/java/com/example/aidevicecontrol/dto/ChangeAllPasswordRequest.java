package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改登录密码和二级密码的请求DTO
 */
public class ChangeAllPasswordRequest {
    
    @NotBlank(message = "原登录密码不能为空")
    private String oldPassword;
    
    // ⭐ 需求#2（2026-07-31）：改密不再要求输入管理密码（绑定码）。
    //   调用方已持 JWT 且需验证原登录密码，二级密码校验属于重复门槛。
    //   字段保留（老客户端仍会传），传了就照旧校验、不传/为空则跳过（见 UserService）。
    private String oldSecondaryPassword;
    
    @NotBlank(message = "新登录密码不能为空")
    @Size(min = 1, max = 20, message = "新登录密码长度必须在1-20个字符之间")
    private String newPassword;
    
    @NotBlank(message = "新二级密码不能为空")
    @Size(min = 1, max = 20, message = "新二级密码长度必须在1-20个字符之间")
    private String newSecondaryPassword;
    
    public ChangeAllPasswordRequest() {}
    
    public String getOldPassword() {
        return oldPassword;
    }
    
    public void setOldPassword(String oldPassword) {
        this.oldPassword = oldPassword;
    }
    
    public String getOldSecondaryPassword() {
        return oldSecondaryPassword;
    }
    
    public void setOldSecondaryPassword(String oldSecondaryPassword) {
        this.oldSecondaryPassword = oldSecondaryPassword;
    }
    
    public String getNewPassword() {
        return newPassword;
    }
    
    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }
    
    public String getNewSecondaryPassword() {
        return newSecondaryPassword;
    }
    
    public void setNewSecondaryPassword(String newSecondaryPassword) {
        this.newSecondaryPassword = newSecondaryPassword;
    }
}
