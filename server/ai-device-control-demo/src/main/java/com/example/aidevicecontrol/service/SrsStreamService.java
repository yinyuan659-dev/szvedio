package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * SRS流媒体服务
 * 处理推流/播放的鉴权和观看人数限制
 */
@Service
public class SrsStreamService {

    @Autowired
    private RedisTemplate<String, String> redisTemplate;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private TrialTimeService trialTimeService;

    @Autowired
    private StreamViewerLimitService streamViewerLimitService;

    // Redis Key前缀
    // ⭐ §53.8：观看者集合从 Set 改成 **ZSET**（score=入场时间戳，用于按时间剔除陈旧成员）。
    //   **必须换 key 前缀**：线上正在用的 `srs:stream:viewers:*` 是 Set 类型，
    //   直接对它发 ZSET 命令会 WRONGTYPE 报错 → 回调 500 → SRS 拿不到 code → **反而拒播**，
    //   比原来的 bug 更糟。旧键自己按 TTL 过期（或 on_unpublish 删除），不用迁移。
    private static final String STREAM_VIEWERS_KEY = "srs:stream:viewers2:";     // 流的观看者（ZSET）
    // SRT直推（MediaMTX）鉴权放行 ≠ 连上：流没就绪 / ICE 失败时不会有 unread 回调，名额会一直挂着。
    //   放行时成员同时进这个待确认 ZSET（score=放行时间），收到 read 回调才移出；超时没确认的从名额里剔除。
    private static final String STREAM_VIEWERS_PENDING_KEY = "srs:stream:viewers2pending:";
    /** system_config：SRT直推每路流最大观看人数（与 SRS 的 max_viewers_per_stream 分开） */
    public static final String SRT_MAX_VIEWERS_KEY = "srt.max_viewers_per_stream";
    private static final String STREAM_PUBLISHER_KEY = "srs:stream:publisher:";  // 流的推流者
    private static final String PUBLISH_TOKEN_KEY = "srs:publish:token:";        // 推流Token（一次性）
    private static final String PUBLISH_TOKEN_USED_KEY = "srs:publish:used:";    // 已使用的Token
    
    // Token有效期（秒）
    private static final int TOKEN_EXPIRE_SECONDS = 300;  // 5分钟
    
    // 推流Token密钥（从配置读取）
    @Value("${srs.publish.secret:YuQiLin2026SrsSecret}")
    private String publishSecret;
    
    // 播放Token密钥（从配置读取）
    @Value("${srs.play.secret:YuQiLin2026PlaySecret}")
    private String playSecret;

    /**
     * 验证推流权限
     * 
     * @param stream 流名称
     * @param clientId SRS客户端ID
     * @param ip 客户端IP
     * @param token 推流Token
     * @param username 用户名
     * @return code=0 允许推流，code!=0 拒绝
     */
    public Map<String, Object> validatePublish(String stream, String clientId, String ip, 
                                                String token, String username) {
        Map<String, Object> result = new HashMap<>();
        
        // 1. 验证Token（简单示例：检查token是否有效）
        if (!validatePublishToken(token, username, stream)) {
            result.put("code", 1);
            result.put("msg", "推流Token无效");
            return result;
        }
        
        // 2. 验证用户是否存在且有权限
        if (username != null && !username.isEmpty()) {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                result.put("code", 2);
                result.put("msg", "用户不存在");
                return result;
            }
            
            User user = userOpt.get();
            // 检查用户是否被封禁
            if (user.isBanned()) {
                result.put("code", 3);
                result.put("msg", "用户已被封禁");
                return result;
            }

            // §112 今日试用已用完 → 服务端拒推。原先只在推流心跳里发 TryDisconnect 让客户端自停，
            //   黑客客户端无视或断开后重登重推即可无限推流（且后端无法调 SRS 管理 API 中途踢人）。
            //   范围严格对齐心跳计时 tickTrialTime：只限 VIP_VIEW；已激活/还有剩余次数一律放行。
            if (user.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                Map<String, Object> trial = trialTimeService.getTrialInfo(username);
                if (Boolean.TRUE.equals(trial.get("trialRequired"))
                        && Boolean.TRUE.equals(trial.get("trialEnded"))) {
                    result.put("code", 4);
                    result.put("msg", "今日试用次数已用完");
                    return result;
                }
            }
        }
        
        // 3. 记录推流者信息
        String publisherKey = STREAM_PUBLISHER_KEY + stream;
        redisTemplate.opsForValue().set(publisherKey, username != null ? username : clientId);
        redisTemplate.expire(publisherKey, 24, TimeUnit.HOURS);
        
        result.put("code", 0);
        result.put("msg", "允许推流");
        result.put("stream", stream);
        result.put("username", username);
        return result;
    }

    /**
     * 推流结束处理
     */
    public void onUnpublish(String stream, String clientId) {
        // 清理推流者记录
        String publisherKey = STREAM_PUBLISHER_KEY + stream;
        redisTemplate.delete(publisherKey);
        
        // 清理观看者记录（推流结束，所有观看者都应该断开）
        String viewersKey = STREAM_VIEWERS_KEY + stream;
        redisTemplate.delete(viewersKey);
        redisTemplate.delete(STREAM_VIEWERS_PENDING_KEY + stream);
        redisTemplate.delete("srs:stream:viewers:" + stream);   // §53.8：顺手清掉旧 Set 版本的残留键
        
        System.out.println("🔄 流 " + stream + " 推流结束，已清理状态");
    }

    /**
     * 验证播放权限 + 检查观看人数限制
     * 
     * @param stream 流名称
     * @param clientId SRS客户端ID
     * @param ip 客户端IP
     * @param token 播放Token
     * @param username 用户名
     * @return code=0 允许播放，code!=0 拒绝
     */
    public Map<String, Object> validatePlay(String stream, String clientId, String ip,
                                             String token, String username) {
        return validatePlay(stream, clientId, ip, token, username, null);
    }

    /**
     * 验证播放权限 + 检查观看人数限制
     *
     * @param srsHost 发起本次回调的 SRS 地址（仅用于日志定位是哪台机器）。
     *                ⚠️ **不会去调 SRS 管理 API**：生产 Nginx 对 `/api/v1/clients`、
     *                `/api/v1/streams` 一律 403（安全策略，不得放开），1986 只监听本机。
     *                所以本方法只能用自己的 Redis 状态判断，设计上必须"宁可放行、不可误拒"。
     */
    public Map<String, Object> validatePlay(String stream, String clientId, String ip,
                                             String token, String username, String srsHost) {
        Map<String, Object> result = new HashMap<>();
        
        // 1. 验证Token（唯一有真实安全意义的门槛，保持拒绝语义）
        if (!validatePlayToken(token, username, stream)) {
            result.put("code", 1);
            result.put("msg", "播放Token无效");
            return result;
        }
        
        // 2. 推流者记录：**只告警、不再拒播**（§53.8，2026-07-28 生产日志实锤）
        //
        //    这里原来是「Redis 里没有 publisher 记录 → 回 code=2 拒播」，是**线上最大的一条误拒**：
        //    生产 SRS 日志 `on_play failed ... code=2 流不存在或未开始推流` 累计 6096 次
        //    （占全部 on_play 失败的 60%，每天 20~120 次），现象正是用户说的
        //    「两端都在线、PC 连上却没画面」——SRS 被这个 code!=0 直接拒掉播放，
        //    PC 再按 1/2/3/4/5s 重试 5 次全被拒 → 黑屏。
        //
        //    为什么改成放行：这个检查**没有安全价值**，只有误伤。
        //      · 流名是 `VID_<32位随机>_<时间戳>`，猜不到，本身就是凭据；真正的门槛是上面的 token；
        //      · 真的没人推流时，SRS 自己就没有媒体可发，放行也拉不到画面，不存在"偷看"；
        //      · 而 Redis 里的 publisher 只是**镜像**：会因 TTL/驱逐/重启/推流与播放时序错位而缺失，
        //        一缺失就把**合法观众**全部挡在门外。
        //    权威来源本该是 SRS 自己，但管理 API 按安全策略对外 403（不放开），
        //    所以正确取舍是：**记一条告警日志然后放行**，把判断权交还给 SRS。
        String publisherKey = STREAM_PUBLISHER_KEY + stream;
        String publisher = redisTemplate.opsForValue().get(publisherKey);
        if (publisher == null) {
            System.out.println("⚠️ 流 " + stream + " 无本地推流记录（可能推流早于记录/记录已过期/Redis 重启）"
                    + "，按放行处理，交由 SRS 判断实际有无媒体。srs=" + srsHost + " client=" + clientId);
        }
        
        // 3. 观看人数限制：成员带时间戳，**陈旧成员自动过期**（§53.8）
        //
        //    原实现是「Set of clientId + 整键 TTL」，减数只靠 on_stop。on_stop 确实配了也基本能到
        //    （生产日志里失败仅 27 次），但只要漏一次，那个 clientId 就会一直占位到整键过期——
        //    生产日志 `观看人数已满（4/4）` 累计 3989 次（占 on_play 失败的 40%）。
        //    改为 ZSET（score=入场时间戳）：每次判满员前先剔除超过 staleMinutes 没换过的成员。
        //    偏差方向刻意选"少算"（可能多放一个人进来），绝不"多算"（把正常观众挡住）。
        // SRT直推（MediaMTX 鉴权回调，srsHost=mediamtx:节点）与 SRS 各一套上限，并按这路流当前分辨率细分
        //   （总后台「SRT管理 → 参数设置」配；默认 2K/4K 只许 1 人看，其余跟随各自全局）
        boolean srtDirect = srsHost != null && srsHost.startsWith("mediamtx:");
        Map<String, Object> limit = streamViewerLimitService.resolve(stream, publisher, srtDirect);
        int maxViewers = ((Number) limit.get("max")).intValue();
        String limitNote = limit.get("bucket") == null ? ""
                : "，" + limit.get("size") + " " + StreamViewerLimitService.bucketName((String) limit.get("bucket"))
                  + (maxViewers <= 1 ? " 禁止多人观看" : " 最多 " + maxViewers + " 人");
        int staleMinutes = systemConfigService.getInt("srs_viewer_stale_minutes", 30);
        String viewersKey = STREAM_VIEWERS_KEY + stream;
        long now = System.currentTimeMillis();

        Long pruned = redisTemplate.opsForZSet().removeRangeByScore(
                viewersKey, 0, now - staleMinutes * 60_000L);
        if (pruned != null && pruned > 0) {
            System.out.println("🧹 流 " + stream + " 剔除陈旧观看者 " + pruned
                    + " 个（超过 " + staleMinutes + " 分钟未刷新）");
        }
        String pendingKey = STREAM_VIEWERS_PENDING_KEY + stream;
        if (srtDirect) {
            // 2026-11-03 binbin19：手机断流重推的 20 秒里两台 PC 每秒重试几次 SRT 拉流，每次放行都记一条，
            //   流没就绪全没连上 → 几十条残留挂在它们 IP 下；其中一台真走了名额也不放，第三台被拒 2 小时
            int pendingSeconds = systemConfigService.getInt("srt_viewer_pending_seconds", 30);
            Set<String> unconfirmed = redisTemplate.opsForZSet().rangeByScore(
                    pendingKey, 0, now - pendingSeconds * 1000L);
            if (unconfirmed != null && !unconfirmed.isEmpty()) {
                Object[] arr = unconfirmed.toArray();
                redisTemplate.opsForZSet().remove(viewersKey, arr);
                redisTemplate.opsForZSet().remove(pendingKey, arr);
                System.out.println("🧹 流 " + stream + " 剔除放行后没连上的观看者 " + arr.length
                        + " 个（" + pendingSeconds + " 秒内没收到 MediaMTX read 回调）");
            }
        }

        // §96.5 观看人数按**客户端 IP 去重**，不再按 SRS clientId 计数。
        //    2026-09-04 晚高峰实锤：PC 端 DTLS 握手不启动 → 会话挂起无媒体 → PC 按 1/2/3/4/5s 重试，
        //    每次重试都是新 clientId 各占一个名额，僵尸会话要等 stun_timeout 才 on_stop 释放，
        //    结果一台 PC 自己的 3 个僵尸会话把 max_viewers=3 占满，它自己和别的观众全被
        //    「观看人数已满（3/3）」拒掉（当天后端 6h 拒播 2343 次，某流 122 次 on_play 仅 16 次放行）。
        //    成员格式 `ip|clientId`（score 仍是时间戳，陈旧剔除逻辑不变），满员判定数的是 **distinct IP**：
        //    同一 IP 反复重试永远只占 1 个名额；同一 NAT 后两台 PC 会被算成 1 人（偏差方向仍是"少算"）。
        Set<String> members = redisTemplate.opsForZSet().range(viewersKey, 0, -1);
        Set<String> distinctIps = new HashSet<>();
        boolean sameIpAlreadyIn = false;
        if (members != null) {
            for (String m : members) {
                String memberIp = viewerIp(m);
                distinctIps.add(memberIp);
                if (ip != null && ip.equals(memberIp)) sameIpAlreadyIn = true;
            }
        }
        int currentViewers = distinctIps.size();
        if (!sameIpAlreadyIn && currentViewers >= maxViewers) {
            result.put("code", 3);
            result.put("msg", "观看人数已满（" + currentViewers + "/" + maxViewers + limitNote + "）");
            result.put("currentViewers", currentViewers);
            result.put("maxViewers", maxViewers);
            return result;
        }
        
        // 4. 记录观看者（score=入场时间戳，供上面按时间剔除）
        redisTemplate.opsForZSet().add(viewersKey, viewerMember(ip, clientId), now);
        redisTemplate.expire(viewersKey, 6, TimeUnit.HOURS);
        if (srtDirect) {
            redisTemplate.opsForZSet().add(pendingKey, viewerMember(ip, clientId), now);
            redisTemplate.expire(pendingKey, 6, TimeUnit.HOURS);
        }
        
        long newViewerCount = sameIpAlreadyIn ? currentViewers : currentViewers + 1;
        
        result.put("code", 0);
        result.put("msg", "允许播放");
        result.put("stream", stream);
        result.put("currentViewers", newViewerCount);
        result.put("maxViewers", maxViewers);
        return result;
    }

    /** §96.5 观看者 ZSET 成员编码：`ip|clientId`；ip 缺失时退化为 `|clientId`。 */
    private static String viewerMember(String ip, String clientId) {
        return (ip != null ? ip : "") + "|" + clientId;
    }

    /** 从 ZSET 成员反解 IP；老格式（纯 clientId，无 `|`）按各自独立 IP 计，避免升级瞬间少算。 */
    private static String viewerIp(String member) {
        int i = member.indexOf('|');
        if (i < 0) return "legacy:" + member;
        String ip = member.substring(0, i);
        return ip.isEmpty() ? "noip:" + member.substring(i + 1) : ip;
    }

    /**
     * 播放结束处理
     */
    public void onStop(String stream, String clientId) {
        onStop(stream, clientId, null);
    }

    /**
     * 播放结束处理（§96.5：成员是 `ip|clientId`，按 clientId 后缀精确摘除该会话；
     * 同一 IP 其它会话仍在则该 IP 名额不释放）。
     */
    public void onStop(String stream, String clientId, String ip) {
        String viewersKey = STREAM_VIEWERS_KEY + stream;
        
        if (ip != null) {
            redisTemplate.opsForZSet().remove(viewersKey, viewerMember(ip, clientId));
        }
        // 兜底：ip 为空 / 旧格式成员 / on_play 与 on_stop 报的 ip 不一致，按 clientId 后缀扫一遍
        Set<String> members = redisTemplate.opsForZSet().range(viewersKey, 0, -1);
        if (members != null) {
            for (String m : members) {
                if (m.equals(clientId) || m.endsWith("|" + clientId)) {
                    redisTemplate.opsForZSet().remove(viewersKey, m);
                }
            }
        }
        removeByClientId(STREAM_VIEWERS_PENDING_KEY + stream, clientId);
        
        System.out.println("👁️ 流 " + stream + " 观看者离开，剩余: " + getViewerCount(stream));
    }

    /** MediaMTX read 回调：这次放行真的连上了，移出待确认，名额转正（之后只靠 unread / 陈旧剔除释放）。 */
    public void onReadStarted(String stream, String clientId) {
        removeByClientId(STREAM_VIEWERS_PENDING_KEY + stream, clientId);
    }

    private void removeByClientId(String key, String clientId) {
        Set<String> members = redisTemplate.opsForZSet().range(key, 0, -1);
        if (members == null) return;
        for (String m : members) {
            if (m.equals(clientId) || m.endsWith("|" + clientId)) {
                redisTemplate.opsForZSet().remove(key, m);
            }
        }
    }

    /**
     * ⚠️ §53.8 决策记录（别再往回改）：**不要调 SRS 管理 API 来对账**。
     *
     * 曾实现过「满员时问 SRS `/api/v1/clients/` 摘掉陈旧观看者」「无 publisher 记录时问 SRS 是否
     * 真有人在推」两处对账，实测走不通且已撤掉：生产 Nginx（`/etc/nginx/conf.d/nginx-srs-proxy.conf`）
     * 对 `/api/v1/clients`、`/api/v1/streams`、`/api/` 一律 **403**，SRS 的 `http_api` 只监听
     * `127.0.0.1:1986`。这是刻意做的安全加固，**不放开**。
     *
     * 因此本类只能依据自己的 Redis 状态判断，取舍原则固定为「宁可放行、不可误拒」：
     *   · publisher 记录缺失 → 只告警放行（见 validatePlay 第 2 步）；
     *   · 观看者用 ZSET+时间戳，陈旧成员按时间自动剔除（见第 3 步），偏差方向永远是"少算"。
     */

    /**
     * 获取流的当前观看人数
     */
    public int getViewerCount(String stream) {
        String viewersKey = STREAM_VIEWERS_KEY + stream;
        Set<String> members = redisTemplate.opsForZSet().range(viewersKey, 0, -1);   // §53.8：Set → ZSET
        if (members == null || members.isEmpty()) return 0;
        Set<String> ips = new HashSet<>();                                          // §96.5：按 IP 去重
        for (String m : members) ips.add(viewerIp(m));
        return ips.size();
    }

    /**
     * 获取流的推流者
     */
    public String getPublisher(String stream) {
        String publisherKey = STREAM_PUBLISHER_KEY + stream;
        return redisTemplate.opsForValue().get(publisherKey);
    }

    // ==================== Token生成 ====================
    
    /**
     * 生成推流Token（一次性，5分钟有效）
     * 
     * @param username 用户名
     * @param streamName 流名称
     * @return Token信息
     */
    public Map<String, Object> generatePublishToken(String username, String streamName) {
        // 生成唯一Token：md5(username + stream + secret + uuid + timestamp)
        String uuid = UUID.randomUUID().toString();
        long timestamp = System.currentTimeMillis();
        String raw = username + streamName + publishSecret + uuid + timestamp;
        String token = md5(raw);
        
        // 存入Redis（key = token，value = username:streamName）
        String redisKey = PUBLISH_TOKEN_KEY + token;
        String redisValue = username + ":" + streamName;
        redisTemplate.opsForValue().set(redisKey, redisValue, TOKEN_EXPIRE_SECONDS, TimeUnit.SECONDS);
        
        // 计算过期时间
        LocalDateTime expireAt = LocalDateTime.now().plusSeconds(TOKEN_EXPIRE_SECONDS);
        
        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("expireAt", expireAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        result.put("expireSeconds", TOKEN_EXPIRE_SECONDS);
        result.put("username", username);
        result.put("streamName", streamName);
        
        return result;
    }
    
    // ==================== Token验证 ====================
    
    /**
     * 验证推流Token（严格验证：一次性+时效）
     * 
     * 验证逻辑：
     * 1. Token不为空
     * 2. Token在Redis中存在（未过期）
     * 3. Token对应的username和stream匹配
     * 4. Token未被使用过
     * 5. 验证通过后标记为已使用
     */
    private boolean validatePublishToken(String token, String username, String stream) {
        // 检查是否强制要求Token（默认关闭，等iOS更新后在后台开启）
        boolean requireToken = systemConfigService.getBoolean("srs_require_publish_token", false);
        
        if (token == null || token.isEmpty()) {
            if (!requireToken) {
                System.out.println("⚠️ 推流Token为空，但未强制要求Token，放行");
                return true;
            }
            System.out.println("❌ 推流Token为空，拒绝");
            return false;
        }
        
        // 检查Token是否已使用
        String usedKey = PUBLISH_TOKEN_USED_KEY + token;
        if (Boolean.TRUE.equals(redisTemplate.hasKey(usedKey))) {
            System.out.println("❌ 推流Token已被使用: " + token);
            return false;
        }
        
        // 从Redis获取Token信息
        String redisKey = PUBLISH_TOKEN_KEY + token;
        String storedValue = redisTemplate.opsForValue().get(redisKey);
        
        if (storedValue == null) {
            System.out.println("❌ 推流Token不存在或已过期: " + token);
            return false;
        }
        
        // 验证username和stream是否匹配
        String expectedValue = username + ":" + stream;
        if (!storedValue.equals(expectedValue)) {
            System.out.println("❌ 推流Token不匹配: expected=" + expectedValue + ", stored=" + storedValue);
            return false;
        }
        
        // 验证通过，标记Token为已使用（防止重放攻击）
        redisTemplate.opsForValue().set(usedKey, "1", TOKEN_EXPIRE_SECONDS, TimeUnit.SECONDS);
        
        // 删除原Token（一次性）
        redisTemplate.delete(redisKey);
        
        System.out.println("✅ 推流Token验证通过: " + token);
        return true;
    }

    /**
     * 验证播放Token
     * 播放暂时不强制要求Token（因为流名难猜）
     */
    private boolean validatePlayToken(String token, String username, String stream) {
        boolean requireToken = systemConfigService.getBoolean("srs_require_play_token", false);
        
        if (token == null || token.isEmpty()) {
            return !requireToken;
        }
        
        // 播放Token暂时只检查非空即可
        // 后续可以实现类似推流Token的严格验证
        return true;
    }
    
    /**
     * MD5加密
     */
    private String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            // 不应该发生
            throw new RuntimeException("MD5加密失败", e);
        }
    }
}
