package com.example.aidevicecontrol.dto;

import jakarta.validation.constraints.NotBlank;

public class LoginRequest {
    
    @NotBlank(message = "用户名不能为空")
    private String username;
    
    @NotBlank(message = "密码不能为空")
    private String password;
    
    // 可选：控制端登录时指定要控制的设备账号
    private String deviceUsername;
    
    // 可选：PC端设备号（控制端登录时传入）
    private String pcDeviceId;
    
    // 可选：PC端请求等级 1=豪华版, 2=至尊版（控制端登录时传入）
    private Integer pcLevel;
    
    // 可选：客户端类型 "main"=主程序 / "subprocess"=子进程（PC端登录时传入）
    private String clientType;

    // 可选：设备端硬件ID（iOS/Android登录时传入，用于设备验证开关启用时的一机一码校验）
    private String deviceId;

    // 可选：客户端版本号（PC主进程登录时传入，如 "8.2.1"）。开启"强制版本号"开关后，主进程无此字段则拒绝登录
    private String clientVersion;

    // ⭐ §56.22 可选：PC 客户端变体 ""/null=主版(SRS) / "otg"=看家Otg版本（强更走 app.update.config.pcotg 块）
    private String clientVariant;
    
    // 可选：设备机型（§56.9 Android 端登录时上报，如 "Xiaomi 14 Pro"，登录成功后保存到用户）
    private String deviceModel;

    // ⭐ §71 可选：安装实例ID（App 首启随机 UUID，Android 存 SharedPreferences / iOS 存 Keychain）。
    //   deviceId 可被克隆党改成一样，但两台手机的 installId 必然不同——用于同 deviceId 单活互踢
    private String installId;

    // ⭐ §72 可选：硬件密钥三件套（AndroidKeyStore/TEE 不可导出密钥）。
    //   hwPub=公钥(SPKI DER Base64)，hwSign=对 "deviceId|installId|hwTs" 的 SHA256withECDSA 签名，hwTs=毫秒时间戳
    private String hwPub;
    private String hwSign;
    private String hwTs;
    // ⭐ §75 客户端自报私钥实际存放位置：tee/strongbox=硬件安全区，software=回退软件密钥（总后台展示用）
    private String hwLevel;
    // ⭐ §76 登录前领的一次性挑战值（已拼进签名 payload），服务端验签后即焚，防抓包重放
    private String hwChal;

    // 可选：PC 二级密码（账号开了二级密码、新电脑第一次登录时 PC 弹框收集后带上）
    private String pcSecondaryPassword;

    public String getPcSecondaryPassword() { return pcSecondaryPassword; }
    public void setPcSecondaryPassword(String v) { this.pcSecondaryPassword = v; }

    // PC 登录图形验证码（GET /api/auth/captcha 领的 captchaId + 点选 / 滑块轨迹 {bgImageWidth, bgImageHeight, trackList[...]}，
    //   数字计算填 captchaAnswer）
    private String captchaId;
    private java.util.Map<String, Object> captchaTrack;
    private String captchaAnswer;

    public String getCaptchaId() { return captchaId; }
    public void setCaptchaId(String v) { this.captchaId = v; }
    public java.util.Map<String, Object> getCaptchaTrack() { return captchaTrack; }
    public void setCaptchaTrack(java.util.Map<String, Object> v) { this.captchaTrack = v; }
    public String getCaptchaAnswer() { return captchaAnswer; }
    public void setCaptchaAnswer(String v) { this.captchaAnswer = v; }

    // PC 主界面「切换账户 / 切换设备」时带上当前已登录的 token：这台电脑正登着的 PC 账号发起的切换不要图形验证码
    private String switchToken;

    public String getSwitchToken() { return switchToken; }
    public void setSwitchToken(String v) { this.switchToken = v; }
    
    // 构造函数
    public LoginRequest() {}
    
    public LoginRequest(String username, String password) {
        this.username = username;
        this.password = password;
    }
    
    public LoginRequest(String username, String password, String deviceUsername) {
        this.username = username;
        this.password = password;
        this.deviceUsername = deviceUsername;
    }
    
    // Getters and Setters
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getDeviceUsername() { return deviceUsername; }
    public void setDeviceUsername(String deviceUsername) { this.deviceUsername = deviceUsername; }
    
    public String getPcDeviceId() { return pcDeviceId; }
    public void setPcDeviceId(String pcDeviceId) { this.pcDeviceId = pcDeviceId; }
    
    public Integer getPcLevel() { return pcLevel; }
    public void setPcLevel(Integer pcLevel) { this.pcLevel = pcLevel; }

    public String getClientType() { return clientType; }
    public void setClientType(String clientType) { this.clientType = clientType; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getClientVersion() { return clientVersion; }
    public void setClientVersion(String clientVersion) { this.clientVersion = clientVersion; }

    public String getClientVariant() { return clientVariant; }
    public void setClientVariant(String clientVariant) { this.clientVariant = clientVariant; }
    
    public String getDeviceModel() { return deviceModel; }
    public void setDeviceModel(String deviceModel) { this.deviceModel = deviceModel; }

    public String getInstallId() { return installId; }
    public void setInstallId(String installId) { this.installId = installId; }

    public String getHwPub() { return hwPub; }
    public void setHwPub(String hwPub) { this.hwPub = hwPub; }

    public String getHwSign() { return hwSign; }
    public void setHwSign(String hwSign) { this.hwSign = hwSign; }

    public String getHwTs() { return hwTs; }
    public void setHwTs(String hwTs) { this.hwTs = hwTs; }

    public String getHwLevel() { return hwLevel; }
    public void setHwLevel(String hwLevel) { this.hwLevel = hwLevel; }

    public String getHwChal() { return hwChal; }
    public void setHwChal(String hwChal) { this.hwChal = hwChal; }
}