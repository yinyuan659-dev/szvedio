package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ⭐ §72 硬件级设备指纹（方案三·治本）。
 *
 * 背景：§71 的 installId 存在 SharedPreferences/UserDefaults，root 克隆整机数据时可以连 installId 一起抄走，
 * 两台手机就变成"同一个安装"，单活互踢失效。本服务把设备身份升级为**抄不走的硬件私钥**：
 * - Android：AndroidKeyStore（TEE）生成 EC P-256 不可导出密钥对；
 * - iOS：Secure Enclave 同款（模拟器/极老设备回退普通 Keychain 密钥）。
 * 首次登录客户端上传公钥认领（注册），以后每次登录用私钥对 "deviceId|installId|时间戳" 签名，
 * 服务端用已存公钥验签——私钥在芯片保险柜里复制不走，克隆机签不出有效签名。
 *
 * 灰度策略（开关 device.hwkey.required，默认关）：
 * - 关（灰度期）：无签名放行；签名与已存公钥不符但自洽（重装/换机）→ last-register-wins 静默换绑并记日志。
 * - 开（强制期）：无签名拒登（提示更新 App）；与已存公钥不符拒登（重装/换机需总后台重置该设备号密钥）。
 * 时间戳限 ±10 分钟防重放（手机时间不准会提示校准）。
 */
@Service
public class DeviceKeyService {

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private SystemConfigService systemConfigService;

    private static final String KEY_PREFIX = "device:pubkey:";
    // ⭐ §75 安全等级：客户端自报私钥到底存在哪（tee/strongbox=Android 硬件安全区，se=iOS Secure Enclave，
    //   software=回退的软件密钥）。只看有没有公钥分不出「真用上芯片」和「降级成软件密钥」，故单独存一份。
    private static final String LEVEL_PREFIX = "device:pubkey:level:";
    // ⭐ §76 一次性挑战值（防签名重放）：登录前客户端来领，签名 payload 带上，验签通过立即删除。
    //   没有它的话，抓包拿到的 hwSign 在 ±10 分钟时间窗内可以原样重放。
    private static final String CHALLENGE_PREFIX = "device:hwchal:";
    private static final long CHALLENGE_TTL_SEC = 180;
    private static final long TS_WINDOW_MS = 10 * 60 * 1000L;
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /**
     * ⭐ §76 下发一次性挑战值（登录前调用，无需 JWT）。
     * 绑定 deviceId 存 Redis，3 分钟过期；同一设备重复领取直接覆盖旧值（旧的立即失效）。
     */
    public String issueChallenge(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) return null;
        byte[] buf = new byte[24];
        RANDOM.nextBytes(buf);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
        try {
            redisTemplate.opsForValue().set(CHALLENGE_PREFIX + deviceId.trim(), challenge,
                    java.time.Duration.ofSeconds(CHALLENGE_TTL_SEC));
            return challenge;
        } catch (Exception e) {
            System.err.println("[挑战值§76] 下发异常: " + e.getMessage());
            return null;
        }
    }

    public long challengeTtlSeconds() {
        return CHALLENGE_TTL_SEC;
    }

    /**
     * 登录时校验/注册硬件密钥。
     * @return null=通过；非 null=拒登的错误文案
     */
    public String verifyLogin(String deviceId, String installId, String pubB64, String signB64, String tsStr) {
        return verifyLogin(deviceId, installId, pubB64, signB64, tsStr, null, null);
    }

    /**
     * 登录时校验/注册硬件密钥。
     * @param levelStr tee / strongbox / se / software，空=老客户端未上报（§75）
     * @param chalFromClient ⭐ §76 客户端本次登录前领到的一次性挑战值。带了就用新 payload 格式
     *                       `deviceId|installId|ts|challenge` 验签并在通过后立即焚毁；不带则退回
     *                       旧格式（灰度兼容），强制期一律拒登。
     * @return null=通过；非 null=拒登的错误文案
     */
    public String verifyLogin(String deviceId, String installId, String pubB64, String signB64, String tsStr,
                              String levelStr, String chalFromClient) {
        return verifyLogin(deviceId, installId, pubB64, signB64, tsStr, levelStr, chalFromClient, null);
    }

    /**
     * @param userMode 账号的芯片验证单独开关（User.hwkeyMode）：null=跟随总开关，1=强制开，0=强制关。
     *                 单独强制开时不要求一次性挑战值（§76 之前的 App 也能用），但签名必须对上已登记的公钥。
     */
    public String verifyLogin(String deviceId, String installId, String pubB64, String signB64, String tsStr,
                              String levelStr, String chalFromClient, Integer userMode) {
        if (deviceId == null || deviceId.isBlank()) return null;
        boolean global = systemConfigService.getBoolean(SystemConfigService.HWKEY_REQUIRED, false);
        boolean required = userMode != null ? userMode == 1 : global;
        boolean challengeRequired = userMode == null && global;
        boolean hasSig = signB64 != null && !signB64.isBlank() && tsStr != null && !tsStr.isBlank();

        if (!hasSig) {
            // 老版本/不支持硬件密钥的客户端
            return required ? "当前App版本过旧，请更新到最新版本后重新登录" : null;
        }

        long ts;
        try {
            ts = Long.parseLong(tsStr.trim());
        } catch (Exception e) {
            return required ? "设备安全校验失败（时间戳格式错误）" : null;
        }
        if (Math.abs(System.currentTimeMillis() - ts) > TS_WINDOW_MS) {
            return required ? "设备安全校验失败：手机时间与服务器偏差过大，请校准手机时间后重试" : null;
        }

        String dev = deviceId.trim();

        // ⭐ §76 挑战值校验：必须是本设备刚领、且还没用过的那一个。
        //   不匹配的情况=已用过（重放）/已过期/伪造/Redis 被清——强制期拒登，灰度期放行不误伤。
        boolean hasChal = chalFromClient != null && !chalFromClient.isBlank();
        if (hasChal) {
            String storedChal = null;
            try {
                storedChal = redisTemplate.opsForValue().get(CHALLENGE_PREFIX + dev);
            } catch (Exception e) {
                System.err.println("[挑战值§76] 读取异常: " + e.getMessage());
            }
            if (storedChal == null || !storedChal.equals(chalFromClient.trim())) {
                System.out.println("[挑战值§76] 校验失败(重放/过期/伪造): deviceId=" + dev);
                return required ? "设备安全校验失败：安全校验已失效，请重新登录" : null;
            }
        } else if (challengeRequired) {
            // 强制期必须带挑战值：不带说明是没有 §76 的老版本
            return "当前App版本过旧，请更新到最新版本后重新登录";
        }

        String payload = dev + "|" + (installId == null ? "" : installId.trim()) + "|" + ts
                + (hasChal ? "|" + chalFromClient.trim() : "");

        try {
            String stored = redisTemplate.opsForValue().get(KEY_PREFIX + dev);
            if (stored != null && !stored.isBlank()) {
                if (verify(stored, payload, signB64)) {
                    burnChallenge(dev, hasChal);   // 用完即焚，同一签名再也不能重放
                    recordLevel(dev, levelStr);    // 每次登录刷新，客户端换系统版本/换机型时等级会变
                    return null;                   // 与已存公钥匹配，正常
                }

                // 签名与已存公钥不符：重装（Android 重装丢 Keystore）/换机/克隆
                if (pubB64 != null && !pubB64.isBlank() && verify(pubB64, payload, signB64)) {
                    if (!required) {
                        // 灰度期：last-register-wins 换绑（同 §71 新登录抢占语义），记日志便于回溯
                        redisTemplate.opsForValue().set(KEY_PREFIX + dev, pubB64.trim());
                        burnChallenge(dev, hasChal);
                        recordLevel(dev, levelStr);
                        System.out.println("[硬件密钥§72] deviceId=" + dev + " 灰度期重注册公钥（重装/换机）");
                        return null;
                    }
                    return "设备安全校验失败：该设备号已绑定其他手机的安全密钥。如您更换或重装了手机，请联系客服重置";
                }
                return required ? "设备安全校验失败：签名无效" : null;
            }

            // 无已存公钥：首次认领（自洽验签通过才收）
            if (pubB64 != null && !pubB64.isBlank() && verify(pubB64, payload, signB64)) {
                redisTemplate.opsForValue().set(KEY_PREFIX + dev, pubB64.trim());
                burnChallenge(dev, hasChal);
                recordLevel(dev, levelStr);
                System.out.println("[硬件密钥§72] deviceId=" + dev + " 首次注册硬件公钥, 安全等级="
                        + (levelStr == null || levelStr.isBlank() ? "未上报" : levelStr));
                return null;
            }
            return required ? "设备安全校验失败：安全密钥无效" : null;
        } catch (Exception e) {
            System.err.println("[硬件密钥§72] 校验异常: " + e.getMessage());
            // 服务端异常不误伤用户：仅强制期拦截
            return required ? "设备安全校验失败，请稍后重试" : null;
        }
    }

    /** 总后台重置：清除设备号绑定的硬件公钥（用户换机/重装后由客服操作，下次登录重新认领） */
    public void clearKey(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) return;
        String dev = deviceId.trim();
        redisTemplate.delete(KEY_PREFIX + dev);
        redisTemplate.delete(LEVEL_PREFIX + dev);
        redisTemplate.delete(CHALLENGE_PREFIX + dev);
        // 计算器换过号的，老号那份也清掉，不然装回老版本还是对不上
        String twin = com.example.aidevicecontrol.util.DevicePlatform.jfqTwin(dev);
        if (twin != null) {
            redisTemplate.delete(KEY_PREFIX + twin);
            redisTemplate.delete(LEVEL_PREFIX + twin);
        }
        System.out.println("[硬件密钥§72] deviceId=" + dev + " 公钥已由总后台重置");
    }

    public boolean hasKey(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) return false;
        String v = redisTemplate.opsForValue().get(KEY_PREFIX + deviceId.trim());
        return v != null && !v.isBlank();
    }

    /** ⭐ §76 用完即焚：验签通过后立即删掉挑战值，同一组 hwSign 再送来也验不过（重放窗口=0） */
    private void burnChallenge(String dev, boolean hasChal) {
        if (!hasChal) return;
        try {
            redisTemplate.delete(CHALLENGE_PREFIX + dev);
        } catch (Exception ignored) {}
    }

    private void recordLevel(String dev, String levelStr) {
        if (levelStr == null || levelStr.isBlank()) return;
        try {
            redisTemplate.opsForValue().set(LEVEL_PREFIX + dev, levelStr.trim().toLowerCase());
        } catch (Exception ignored) {}
    }

    /**
     * ⭐ §75 批量查询设备的硬件密钥状态（用户管理列表用，一次 mget 拿完，避免每行一次往返）。
     * @return deviceId → 状态：tee/strongbox/se/software=已注册且客户端报了等级；
     *         registered=有公钥但老客户端没报等级；none=没注册。
     */
    public Map<String, String> keyStatusByDevice(Collection<String> deviceIds) {
        Map<String, String> result = new HashMap<>();
        if (deviceIds == null || deviceIds.isEmpty()) return result;

        List<String> devs = deviceIds.stream()
                .filter(d -> d != null && !d.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (devs.isEmpty()) return result;

        try {
            List<String> pubKeys = redisTemplate.opsForValue()
                    .multiGet(devs.stream().map(d -> KEY_PREFIX + d).toList());
            List<String> levels = redisTemplate.opsForValue()
                    .multiGet(devs.stream().map(d -> LEVEL_PREFIX + d).toList());

            for (int i = 0; i < devs.size(); i++) {
                String pub = (pubKeys != null && i < pubKeys.size()) ? pubKeys.get(i) : null;
                if (pub == null || pub.isBlank()) {
                    result.put(devs.get(i), "none");
                    continue;
                }
                String lvl = (levels != null && i < levels.size()) ? levels.get(i) : null;
                result.put(devs.get(i), (lvl == null || lvl.isBlank()) ? "registered" : lvl);
            }
        } catch (Exception e) {
            System.err.println("[硬件密钥§75] 批量查询异常: " + e.getMessage());
        }
        return result;
    }

    private boolean verify(String pubB64, String payload, String signB64) {
        try {
            PublicKey pk = parsePublicKey(Base64.getDecoder().decode(pubB64.trim()));
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initVerify(pk);
            sig.update(payload.getBytes(StandardCharsets.UTF_8));
            return sig.verify(Base64.getDecoder().decode(signB64.trim()));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 兼容两种公钥编码：
     * - Android AndroidKeyStore：X.509/SPKI DER（java 标准 getEncoded()）
     * - iOS Secure Enclave：X9.63 裸格式（0x04‖X‖Y，P-256 共 65 字节）
     */
    private PublicKey parsePublicKey(byte[] data) throws Exception {
        if (data.length == 65 && data[0] == 0x04) {
            byte[] x = Arrays.copyOfRange(data, 1, 33);
            byte[] y = Arrays.copyOfRange(data, 33, 65);
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec ecSpec = params.getParameterSpec(ECParameterSpec.class);
            ECPoint point = new ECPoint(new BigInteger(1, x), new BigInteger(1, y));
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, ecSpec));
        }
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(data));
    }
}
