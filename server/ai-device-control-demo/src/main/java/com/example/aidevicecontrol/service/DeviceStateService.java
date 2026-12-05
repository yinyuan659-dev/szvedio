package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设备状态服务
 * 管理设备在线状态到 Redis
 */
@Service
public class DeviceStateService {
    
    private static final Logger logger = LoggerFactory.getLogger(DeviceStateService.class);
    
    // Redis Key 前缀
    private static final String DEVICE_STATE_PREFIX = "device:state:";
    private static final String DEVICE_ONLINE_PREFIX = "device:online:";
    
    // 状态过期时间（秒）- 如果超过这个时间没有更新，认为设备离线
    // 增加到60秒，因为iOS端状态上报间隔可能较长（网络延迟、后台切换等）
    private static final long STATE_EXPIRE_SECONDS = 60;
    
    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    // ⭐ 需求#12（2026-07-31）：设备上/下线时向绑定的 PC 账号推送 DEVICE_PRESENCE。
    //   ⚠️ 必须 @Lazy：本服务被 StompMessageInterceptor 依赖，而 SimpMessagingTemplate 属于
    //   WebSocket Broker 配置，后者又依赖 StompMessageInterceptor —— 直接注入会形成
    //   stompMessageInterceptor → deviceStateService → WebSocket配置 → stompMessageInterceptor
    //   的循环依赖，应用直接起不来（2026-08-01 生产部署实锤）。@Lazy 注入代理、首次使用时才解析，破环。
    @Autowired
    @org.springframework.context.annotation.Lazy
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private UserRepository userRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    
    /**
     * 更新设备状态
     * @param deviceId 设备ID
     * @param username 用户名
     * @param state 状态信息
     */
    public void updateDeviceState(String deviceId, String username, Map<String, Object> state) {
        try {
            Object publishStatusObj = state.get("publishStatus");
            int publishStatus = 0;
            if (publishStatusObj instanceof Integer) {
                publishStatus = (Integer) publishStatusObj;
            } else if (publishStatusObj instanceof Number) {
                publishStatus = ((Number) publishStatusObj).intValue();
            }
            
            boolean isOnline = (publishStatus == 1);
            
            String stateKey = DEVICE_STATE_PREFIX + deviceId;
            Map<String, Object> fullState = new HashMap<>(state);
            fullState.put("deviceId", deviceId);
            fullState.put("username", username);
            fullState.put("online", isOnline);
            fullState.put("lastUpdateTime", System.currentTimeMillis());
            
            String stateJson = objectMapper.writeValueAsString(fullState);
            redisTemplate.opsForValue().set(stateKey, stateJson, Duration.ofSeconds(STATE_EXPIRE_SECONDS));
            
            String onlineKey = DEVICE_ONLINE_PREFIX + deviceId;
            // ⭐ 需求#12：写入前先读旧值，只在在线状态**跳变**时推送（心跳每秒一条，绝不能每条都推）
            String prevOnline = redisTemplate.opsForValue().get(onlineKey);
            redisTemplate.opsForValue().set(onlineKey, isOnline ? "1" : "0", Duration.ofSeconds(STATE_EXPIRE_SECONDS));
            boolean wasOnline = "1".equals(prevOnline);
            if (wasOnline != isOnline) {
                pushPresenceToBoundPcs(deviceId, username, isOnline);
            }
            
            logger.debug("设备状态更新: deviceId={}, user={}, online={}", deviceId, username, isOnline);
            
        } catch (JsonProcessingException e) {
            logger.error("序列化设备状态失败: deviceId={}", deviceId, e);
        } catch (Exception e) {
            logger.error("更新设备状态到Redis失败: deviceId={}", deviceId, e);
        }
    }
    
    /**
     * 设置设备离线
     * @param deviceId 设备ID
     */
    public void setDeviceOffline(String deviceId) {
        try {
            String onlineKey = DEVICE_ONLINE_PREFIX + deviceId;
            // ⭐ 需求#12：跳变检测（在线→离线才推送）
            String prevOnline = redisTemplate.opsForValue().get(onlineKey);
            redisTemplate.opsForValue().set(onlineKey, "0", Duration.ofSeconds(STATE_EXPIRE_SECONDS * 6));
            
            // 更新状态中的 online 字段
            String stateKey = DEVICE_STATE_PREFIX + deviceId;
            String stateJson = redisTemplate.opsForValue().get(stateKey);
            String stateUsername = null;
            if (stateJson != null) {
                Map<String, Object> state = objectMapper.readValue(stateJson, Map.class);
                Object u = state.get("username");
                if (u != null) stateUsername = u.toString();
                state.put("online", false);
                state.put("publishStatus", 0);
                state.put("lastUpdateTime", System.currentTimeMillis());
                redisTemplate.opsForValue().set(stateKey, objectMapper.writeValueAsString(state), Duration.ofSeconds(STATE_EXPIRE_SECONDS * 6));
            }
            
            if ("1".equals(prevOnline)) {
                pushPresenceToBoundPcs(deviceId, stateUsername, false);
            }
            
            logger.info("设备已设置为离线: deviceId={}", deviceId);
        } catch (Exception e) {
            logger.error("设置设备离线失败: deviceId={}", deviceId, e);
        }
    }

    /**
     * ⭐ 需求#12（2026-07-31）：设备上/下线**跳变**时，把 DEVICE_PRESENCE 推给所有绑定它的 PC 账号。
     *
     * 链路：绑定成功时后端会把 PC 账号（控制端 User）的 deviceId 写成该设备（DeviceBindingService:403），
     * 所以 findByDeviceId(deviceId) 里 userType 非设备端的记录 = 当前绑定这台设备的全部 PC 账号。
     * 推送走 PC 已订阅的 /user/{PC账号}/queue/binding 专属通道（与拉流/信令通道完全隔离，
     * PC 端只用它刷新「切换账号」弹框的在线圆点——不碰任何出画面逻辑）。
     * 只在状态跳变时触发（上/下线各一条），与 1s 心跳频率无关，无风暴风险。
     */
    private void pushPresenceToBoundPcs(String deviceId, String deviceUsername, boolean online) {
        try {
            List<User> users = userRepository.findByDeviceId(deviceId);
            if (users == null || users.isEmpty()) return;
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "DEVICE_PRESENCE");
            notification.put("deviceId", deviceId);
            notification.put("deviceUsername", deviceUsername == null ? "" : deviceUsername);
            notification.put("online", online);
            notification.put("timestamp", System.currentTimeMillis());
            int pushed = 0;
            for (User u : users) {
                if (u.getUserType() != null && u.getUserType().isDeviceType()) continue;  // 只推 PC/控制端
                messagingTemplate.convertAndSendToUser(u.getUsername(), "/queue/binding", notification);
                pushed++;
            }
            if (pushed > 0) {
                logger.info("📡 DEVICE_PRESENCE 已推送: deviceId={}, user={}, online={}, pc数={}",
                        deviceId, deviceUsername, online, pushed);
            }
        } catch (Exception e) {
            // 推送失败不影响状态写入（弹框刷新是锦上添花，绝不能反噬心跳处理链路）
            logger.warn("推送 DEVICE_PRESENCE 失败: deviceId={}, err={}", deviceId, e.getMessage());
        }
    }
    
    /**
     * 检查设备是否在线
     * @param deviceId 设备ID
     * @return true=在线（推流中），false=不在线
     */
    public boolean isDeviceOnline(String deviceId) {
        try {
            String onlineKey = DEVICE_ONLINE_PREFIX + deviceId;
            String value = redisTemplate.opsForValue().get(onlineKey);
            return "1".equals(value);
        } catch (Exception e) {
            logger.error("检查设备在线状态失败: deviceId={}", deviceId, e);
            return false;
        }
    }

    /**
     * 检查"指定账号"当前是否在线（⭐ 2026-07-19 新增）。
     * 跟 {@link #isDeviceOnline(String)} 的区别：不只看这个 deviceId 有没有在线标记，
     * 还要核对 Redis 里当前上报的 username 跟你查的这个账号名是否一致。
     *
     * 背景：同一个 deviceId（同一台物理设备）历史上可能先后绑定过多个不同的设备账号
     * （产品上允许"设备覆盖"，一台设备换绑给别的账号），如果只按 deviceId 判断在线，
     * 旧账号会被误判成"在线"——其实是另一个账号正在用这台设备，不是这个旧账号真的在线。
     *
     * @param deviceId 设备ID
     * @param username 要核对的账号名；传 null/空则退化为 {@link #isDeviceOnline(String)} 的行为
     */
    public boolean isDeviceOnlineForUser(String deviceId, String username) {
        if (!isDeviceOnline(deviceId)) {
            return false;
        }
        if (username == null || username.isEmpty()) {
            return true;
        }
        try {
            Map<String, Object> state = getDeviceState(deviceId);
            if (state == null) {
                // 拿不到详细状态（比如刚好过期），保守起见不判定为在线
                return false;
            }
            Object stateUsername = state.get("username");
            return username.equals(stateUsername);
        } catch (Exception e) {
            logger.error("检查账号在线状态失败: deviceId={}, username={}", deviceId, username, e);
            return false;
        }
    }
    
    /**
     * 获取设备完整状态
     * @param deviceId 设备ID
     * @return 状态信息，如果不存在返回 null
     */
    public Map<String, Object> getDeviceState(String deviceId) {
        try {
            String stateKey = DEVICE_STATE_PREFIX + deviceId;
            String stateJson = redisTemplate.opsForValue().get(stateKey);
            if (stateJson != null) {
                return objectMapper.readValue(stateJson, Map.class);
            }
        } catch (Exception e) {
            logger.error("获取设备状态失败: deviceId={}", deviceId, e);
        }
        return null;
    }
    
    /**
     * 获取所有在线设备的deviceId列表
     * 通过 Redis SCAN 命令扫描 device:online:* 键，找出值为"1"的设备
     * @return 在线设备ID列表
     */
    public List<String> getAllOnlineDeviceIds() {
        try {
            Set<String> keys = redisTemplate.keys(DEVICE_ONLINE_PREFIX + "*");
            if (keys == null || keys.isEmpty()) {
                return Collections.emptyList();
            }
            
            // 批量获取值，筛选出在线的
            List<String> values = redisTemplate.opsForValue().multiGet(keys);
            if (values == null) {
                return Collections.emptyList();
            }
            
            List<String> onlineDeviceIds = new java.util.ArrayList<>();
            int i = 0;
            for (String key : keys) {
                if (i < values.size() && "1".equals(values.get(i))) {
                    // 去掉前缀 "device:online:" 得到 deviceId
                    String deviceId = key.substring(DEVICE_ONLINE_PREFIX.length());
                    onlineDeviceIds.add(deviceId);
                }
                i++;
            }
            
            logger.info("扫描在线设备: 总key数={}, 在线数={}", keys.size(), onlineDeviceIds.size());
            return onlineDeviceIds;
        } catch (Exception e) {
            logger.error("获取在线设备列表失败", e);
            return Collections.emptyList();
        }
    }
    
    /**
     * 删除设备状态
     * @param deviceId 设备ID
     */
    public void removeDeviceState(String deviceId) {
        try {
            redisTemplate.delete(DEVICE_STATE_PREFIX + deviceId);
            redisTemplate.delete(DEVICE_ONLINE_PREFIX + deviceId);
            logger.info("设备状态已删除: deviceId={}", deviceId);
        } catch (Exception e) {
            logger.error("删除设备状态失败: deviceId={}", deviceId, e);
        }
    }
}

