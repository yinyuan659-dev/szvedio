package com.example.aidevicecontrol.dto;

public class AccountPairResponse {
    
    private String collectorAccount;
    private String controllerAccount;
    private String deviceId;
    private String accountSuffix;
    private String message;
    private String permanentToken;
    private String password;
    // 构造函数
    public AccountPairResponse() {}
    
    public AccountPairResponse(String collectorAccount, String controllerAccount, 
                             String deviceId, String accountSuffix, String message) {
        this.collectorAccount = collectorAccount;
        this.controllerAccount = controllerAccount;
        this.deviceId = deviceId;
        this.accountSuffix = accountSuffix;
        this.message = message;
    }
    
    // Getters and Setters
    public String getCollectorAccount() { return collectorAccount; }
    public void setCollectorAccount(String collectorAccount) { this.collectorAccount = collectorAccount; }
    
    public String getControllerAccount() { return controllerAccount; }
    public void setControllerAccount(String controllerAccount) { this.controllerAccount = controllerAccount; }
    
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public String getAccountSuffix() { return accountSuffix; }
    public void setAccountSuffix(String accountSuffix) { this.accountSuffix = accountSuffix; }
    
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }



    // Getter和Setter
    public String getPermanentToken() {
        return permanentToken;
    }

    public void setPermanentToken(String permanentToken) {
        this.permanentToken = permanentToken;
    }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}