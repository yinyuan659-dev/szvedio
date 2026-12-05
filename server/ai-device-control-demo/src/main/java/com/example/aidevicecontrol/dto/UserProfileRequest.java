package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.Size;

public class UserProfileRequest {
    
    @Size(max = 50, message = "昵称长度不能超过50个字符")
    private String nickname;
    
    @Size(max = 500, message = "头像URL长度不能超过500个字符")
    private String avatar;
    
    public UserProfileRequest() {}
    
    public String getNickname() {
        return nickname;
    }
    
    public void setNickname(String nickname) {
        this.nickname = nickname;
    }
    
    public String getAvatar() {
        return avatar;
    }
    
    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }
}