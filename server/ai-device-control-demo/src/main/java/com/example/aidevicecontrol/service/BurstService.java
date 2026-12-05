package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.repository.BurstScheduleRepository;
import com.example.aidevicecontrol.repository.PcDeviceActivationRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.repository.DeviceBindingRepository;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 爆发控制服务
 * 管理子进程状态、发送爆发指令、定时任务调度
 */
@Service
public class BurstService {

    private static final Logger logger = LoggerFactory.getLogger(BurstService.class);

    // Redis Key 前缀
    private static final String SUBPROCESS_STATUS_PREFIX = "subprocess:status:";
    private static final String SUBPROCESS_SET_KEY = "subprocess:all_devices";
    // §56.3 方案A：子进程最后上报时间留存（Redis Hash，field=pcDeviceId，永不过期）
    //   subprocess:status: 只有 120s TTL 且断线即删，离线后"最后上报"列会变 "-"；此 Hash 专门做留存
    private static final String SUBPROCESS_LAST_REPORT_KEY = "subprocess:last_report";
    private static final String BURST_TASK_COUNTER_PREFIX = "burst:task_counter:";
    private static final String BURST_RANDOM_NEXT_PREFIX = "burst:random:next:";
    private static final String PC_ONLINE_PREFIX = "pc:online:";
    // §56.7 主进程在线独立标记：pc:online:{id} 是单值（subprocess 优先会顶掉 main 的信息），
    //   主/子进程要「同时在线各自显示」必须给主进程一把独立的 key。
    //   写入：主进程 HTTP 登录 / WS 握手（TTL 12h，与 pc:online=main 同口径）；WS 断开时删除。
    public static final String PC_ONLINE_MAIN_PREFIX = "pc:online:main:";
    public static final String BURST_WHITELIST_DEVICES = "burst.whitelist.devices";

    private static final java.util.Random RANDOM = new java.util.Random();

    // 子进程状态过期时间（秒）- 2分钟没上报认为离线
    private static final long STATUS_EXPIRE_SECONDS = 120;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private BurstScheduleRepository burstScheduleRepository;

    @Autowired
    private PcDeviceActivationRepository pcDeviceActivationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeviceBindingRepository deviceBindingRepository;

    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired
    private PcActivationCodeRepository pcActivationCodeRepository;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private ZjcWorkerService zjcWorkerService;

    @Autowired
    private DeviceStateService deviceStateService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 服务启动时清除所有定时任务计数器，避免旧数据导致任务不触发。
     * 清除后，每个任务在下一次调度时会重新初始化计数器（从当前进度开始，触发一次后正常计数）。
     */
    @jakarta.annotation.PostConstruct
    public void clearTaskCountersOnStartup() {
        try {
            Set<String> keys = redisTemplate.keys(BURST_TASK_COUNTER_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                redisTemplate.delete(keys);
                logger.info("🔄 服务启动: 已清除 {} 个定时任务计数器，将重新计数", keys.size());
            } else {
                logger.info("🔄 服务启动: 无定时任务计数器需要清除");
            }
        } catch (Exception e) {
            logger.warn("清除定时任务计数器失败: {}", e.getMessage());
        }
    }

    // ==================== 子进程状态管理 ====================

    /**
     * §56.3 方案A：记录子进程最后上报时间到永不过期的 Hash。
     * 四个上报入口（状态心跳/爆发结果/整形结果/存活进程）都调用，设备离线后仍可查询。
     */
    private void touchLastReport(String pcDeviceId) {
        try {
            redisTemplate.opsForHash().put(SUBPROCESS_LAST_REPORT_KEY, pcDeviceId,
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        } catch (Exception e) {
            logger.warn("写入最后上报时间失败: pcDeviceId={}, {}", pcDeviceId, e.getMessage());
        }
    }

    /**
     * 更新子进程状态（由 STOMP 消息处理器调用）
     */
    public void updateSubprocessStatus(Map<String, Object> statusData) {
        String pcDeviceId = (String) statusData.get("pcDeviceId");
        if (pcDeviceId == null || pcDeviceId.isEmpty()) {
            logger.warn("子进程状态上报缺少 pcDeviceId");
            return;
        }

        try {
            // 保存完整状态到 Redis
            String key = SUBPROCESS_STATUS_PREFIX + pcDeviceId;
            statusData.put("lastReportTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            statusData.put("online", true);

            String json = objectMapper.writeValueAsString(statusData);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(STATUS_EXPIRE_SECONDS));

            // 将设备加入已知设备集合
            redisTemplate.opsForSet().add(SUBPROCESS_SET_KEY, pcDeviceId);

            // §56.3 留存最后上报时间（永不过期，离线后仍可查）
            touchLastReport(pcDeviceId);

            // ⭐ 同步刷新 pc:online:{pcDeviceId} = clientType（心跳保活）
            //   优先级: subprocess > main，main 心跳不覆盖 subprocess
            String clientType = (String) statusData.getOrDefault("clientType", "subprocess");
            if ("main".equals(clientType) || "subprocess".equals(clientType)) {
                // §56.7 main 心跳同步刷新主进程独立在线标记（与 pc:online 互不干扰）
                if ("main".equals(clientType)) {
                    try {
                        redisTemplate.opsForValue().set(PC_ONLINE_MAIN_PREFIX + pcDeviceId, "1",
                                Duration.ofSeconds(STATUS_EXPIRE_SECONDS));
                    } catch (Exception ignored) {}
                }
                String beforeVal = redisTemplate.opsForValue().get(PC_ONLINE_PREFIX + pcDeviceId);
                if ("subprocess".equals(beforeVal) && "main".equals(clientType)) {
                    // subprocess 在线时 main 心跳只刷新自身状态，不覆盖 pc:online（子进程优先级最高）
                } else {
                    redisTemplate.opsForValue().set(PC_ONLINE_PREFIX + pcDeviceId, clientType, Duration.ofSeconds(STATUS_EXPIRE_SECONDS));
                    if (!clientType.equals(beforeVal)) {
                        System.out.println("[PC_ONLINE] 心跳刷新 pc:online:" + pcDeviceId + " " + beforeVal + " -> " + clientType + " (TTL=" + STATUS_EXPIRE_SECONDS + "s)");
                    }
                }
            }

            logger.debug("子进程状态更新: pcDeviceId={}, status={}, clientType={}", pcDeviceId, statusData.get("status"), clientType);
        } catch (JsonProcessingException e) {
            logger.error("序列化子进程状态失败: pcDeviceId={}", pcDeviceId, e);
        }
    }

    /**
     * 更新爆发结果
     */
    public void updateBurstResult(Map<String, Object> resultData) {
        String pcDeviceId = (String) resultData.get("pcDeviceId");
        if (pcDeviceId == null) return;

        try {
            String key = SUBPROCESS_STATUS_PREFIX + pcDeviceId;
            String existingJson = redisTemplate.opsForValue().get(key);

            Map<String, Object> status;
            if (existingJson != null) {
                status = objectMapper.readValue(existingJson, Map.class);
            } else {
                status = new HashMap<>();
                status.put("pcDeviceId", pcDeviceId);
                status.put("username", resultData.get("username"));
                status.put("clientType", "subprocess");
            }

            // 更新爆发结果
            Object speedObj = resultData.get("speedMbps");
            double speed = 0;
            if (speedObj instanceof Number) {
                speed = ((Number) speedObj).doubleValue();
            }
            status.put("lastBurstMbps", speed);
            status.put("lastBurstTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            status.put("lastBurstTaskId", resultData.get("taskId"));
            status.put("lastBurstTotalMB", resultData.get("totalMB"));
            status.put("online", true);
            status.put("lastReportTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

            String json = objectMapper.writeValueAsString(status);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(STATUS_EXPIRE_SECONDS));
            touchLastReport(pcDeviceId);

            logger.info("爆发结果更新: pcDeviceId={}, speed={}Mbps, taskId={}", pcDeviceId, speed, resultData.get("taskId"));
        } catch (Exception e) {
            logger.error("更新爆发结果失败: pcDeviceId={}", pcDeviceId, e);
        }
    }

    /**
     * 获取所有 PC 设备列表（从数据库拉取全量，合并 Redis 实时在线状态）
     * 
     * 数据来源：
     * 1. 数据库 pc_device_activations — 全部已注册 PC 设备
     * 2. 数据库 users (lastPcDeviceId) — 关联用户名
     * 3. Redis pc:online:{pcDeviceId} — 在线状态（值 = "main" / "subprocess"）
     * 4. Redis subprocess:status:{pcDeviceId} — 子进程实时状态、爆发结果
     */
    /** 子进程账号优先级：PC_(A类)=3 > zjc_(B类)=2 > 真人(C类)=1 > 空=0 */
    private int subAcctRank(String username) {
        if (username == null) return 0;
        String u = username.toLowerCase();
        if (u.startsWith("pc_")) return 3;
        if (u.startsWith("zjc_")) return 2;
        return 1;
    }

    public List<Map<String, Object>> getAllSubprocessDevices() {
        List<Map<String, Object>> devices = new ArrayList<>();

        try {
            // ===== 1. 设备清单 = 已激活PC(pc_device_activations) ∪ 曾上报过子进程的设备 ∪ 当前 pc:online 的设备 =====
            //   §44.7 修复"子进程登录成功但网速测试在线数不涨"：以前只遍历激活表，未激活的试用机
            //   即使子进程已在线(pc:online=subprocess)也不在列表里 → 不显示、不计数。改为取并集。
            List<PcDeviceActivation> allPcDevices = pcDeviceActivationRepository.findAll();
            Map<String, PcDeviceActivation> actMap = new HashMap<>();
            for (PcDeviceActivation a : allPcDevices) {
                if (a.getPcDeviceId() != null) actMap.put(a.getPcDeviceId(), a);
            }

            // ⭐「是否上报过」：subprocess:all_devices 集合存了所有曾经上报过 zjc 子进程状态的设备号
            //   （updateSubprocessStatus 每次上报都 SADD，不过期）。用于区分「从没上报过 / 上报过但当前离线 / 在线」。
            Set<String> reportedSet;
            try {
                reportedSet = redisTemplate.opsForSet().members(SUBPROCESS_SET_KEY);
                if (reportedSet == null) reportedSet = new HashSet<>();
            } catch (Exception e) {
                reportedSet = new HashSet<>();
            }

            // §56.3 方案A：最后上报时间留存 Hash（永不过期）。实时状态(120s TTL)过期后回退用它填「最后上报」列。
            Map<Object, Object> lastReportMap;
            try {
                lastReportMap = redisTemplate.opsForHash().entries(SUBPROCESS_LAST_REPORT_KEY);
            } catch (Exception e) {
                lastReportMap = new HashMap<>();
            }

            // 设备号并集（激活表在前，保持原有顺序）= 已激活设备 ∪ 当前在线设备。
            //   不并入 reportedSet 全量(那是"曾经上报过"的历史全集，会把大量早已离线的机器也列出来撑爆页面)；
            //   未激活但【当前在线】的设备靠下面的 pc:online 扫描纳入即可。
            java.util.LinkedHashSet<String> unionIds = new java.util.LinkedHashSet<>(actMap.keySet());
            // 追加当前 pc:online 的设备（子进程刚登录还没来得及上报状态的也计入）
            // §56.7：主进程在线恢复显示 → main / subprocess 都并入（主/子同时在线各自显示）
            // §56.7 主进程独立在线标记集合（pc:online:main:*），一次扫描避免循环里逐个查 Redis
            Set<String> mainOnlineSet = new HashSet<>();
            try {
                Set<String> onlineKeys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
                if (onlineKeys != null) {
                    for (String key : onlineKeys) {
                        if (key.startsWith(PC_ONLINE_MAIN_PREFIX)) {
                            // pc:online:main:{id} → 主进程独立标记
                            String id = key.substring(PC_ONLINE_MAIN_PREFIX.length());
                            mainOnlineSet.add(id);
                            unionIds.add(id);
                            continue;
                        }
                        String val = redisTemplate.opsForValue().get(key);
                        if ("subprocess".equals(val)) {
                            unionIds.add(key.substring(PC_ONLINE_PREFIX.length()));
                        } else if ("main".equals(val)) {
                            // 旧链路兼容：部署前登录的主进程只写了 pc:online=main
                            String id = key.substring(PC_ONLINE_PREFIX.length());
                            mainOnlineSet.add(id);
                            unionIds.add(id);
                        }
                    }
                }
            } catch (Exception ignored) {}

            if (unionIds.isEmpty()) {
                return devices;
            }

            // ===== 2. 批量查询设备关联的用户名、昵称、代理、绑定iOS数量 =====
            List<String> allDeviceIds = new ArrayList<>(unionIds);

            Map<String, List<String>> deviceUsernameMap = new HashMap<>();
            Map<String, String> deviceRemarkMap = new HashMap<>();
            Map<String, String> deviceNicknameMap = new HashMap<>();
            Map<String, String> deviceAgentNameMap = new HashMap<>();
            Map<String, Long> deviceBoundIosCountMap = new HashMap<>();
            Map<String, String> deviceBoundIosSearchMap = new HashMap<>();
            // ⭐ §44.5 子进程账号：每台设备选出子进程用的账号（优先级 PC_ > zjc_ > 真人），用于展示账号/密码/类别
            Map<String, User> deviceSubAcctMap = new HashMap<>();
            try {
                List<User> associatedUsers = userRepository.findByLastPcDeviceIdIn(allDeviceIds);
                for (User u : associatedUsers) {
                    String pcDevId = u.getLastPcDeviceId();
                    deviceUsernameMap
                            .computeIfAbsent(pcDevId, k -> new ArrayList<>())
                            .add(u.getUsername());
                    // 选子进程账号：PC_(A) 优先，其次 zjc_(B)，最后真人(C)
                    User curSub = deviceSubAcctMap.get(pcDevId);
                    if (curSub == null || subAcctRank(u.getUsername()) > subAcctRank(curSub.getUsername())) {
                        deviceSubAcctMap.put(pcDevId, u);
                    }
                    // 取第一个用户的备注（多个用户时以最后一个为准）
                    if (u.getRemark() != null && !u.getRemark().isEmpty()) {
                        deviceRemarkMap.put(pcDevId, u.getRemark());
                    }
                    // 昵称
                    if (u.getNickname() != null && !u.getNickname().isEmpty()) {
                        deviceNicknameMap.put(pcDevId, u.getNickname());
                    }
                    // 所属代理：通过激活码或PC激活码关联代理
                    if (!deviceAgentNameMap.containsKey(pcDevId)) {
                        String agentName = resolveAgentName(u);
                        if (agentName != null) {
                            deviceAgentNameMap.put(pcDevId, agentName);
                        }
                    }
                    // 绑定的iOS设备数量 + 绑定iOS用户信息（用于搜索）
                    if (!deviceBoundIosCountMap.containsKey(pcDevId)) {
                        try {
                            List<DeviceBinding> bindings = deviceBindingRepository.findByControlUserIdAndStatus(u.getId(), "ACTIVE");
                            deviceBoundIosCountMap.put(pcDevId, (long) bindings.size());
                            StringBuilder iosInfo = new StringBuilder();
                            for (DeviceBinding b : bindings) {
                                User iosUser = userRepository.findById(b.getDeviceUserId()).orElse(null);
                                if (iosUser != null) {
                                    if (iosUser.getUsername() != null) iosInfo.append(iosUser.getUsername()).append(" ");
                                    if (iosUser.getNickname() != null) iosInfo.append(iosUser.getNickname()).append(" ");
                                }
                            }
                            if (iosInfo.length() > 0) {
                                deviceBoundIosSearchMap.put(pcDevId, iosInfo.toString().trim());
                            }
                        } catch (Exception ignored) {}
                    }
                }
            } catch (Exception e) {
                logger.warn("批量查询设备关联用户失败", e);
            }

            // §69 AI 工具信息（zjc 安装上报落盘数据）+ AI 白名单集合，一次取全供循环用
            Map<String, Map<String, Object>> aiInfoMap;
            Set<String> aiWhitelistSet;
            try { aiInfoMap = zjcWorkerService.aiInfoByDevice(); } catch (Exception e) { aiInfoMap = new HashMap<>(); }
            try { aiWhitelistSet = new HashSet<>(zjcWorkerService.getAiWhitelist()); } catch (Exception e) { aiWhitelistSet = new HashSet<>(); }

            // ===== 3. 遍历设备，合并 Redis 实时状态 =====
            for (String pcDeviceId : allDeviceIds) {
                PcDeviceActivation pcDevice = actMap.get(pcDeviceId);  // 未激活设备为 null
                Map<String, Object> deviceInfo = new HashMap<>();
                deviceInfo.put("pcDeviceId", pcDeviceId);
                deviceInfo.put("activationLevel", pcDevice != null ? pcDevice.getActivationLevel() : null);
                deviceInfo.put("activationLevelName", pcDevice != null ? pcDevice.getActivationLevelName() : "未激活");
                // ⭐ 是否上报过 zjc 子进程状态（曾经上报过就为 true，不管当前是否在线）
                deviceInfo.put("reported", reportedSet.contains(pcDeviceId));

                // 关联用户名
                List<String> usernames = deviceUsernameMap.get(pcDeviceId);
                if (usernames != null && !usernames.isEmpty()) {
                    deviceInfo.put("username", String.join(", ", usernames));
                } else {
                    deviceInfo.put("username", "-");
                }

                // ⭐ §44.5 子进程账号 / 密码 / 类别（A=PC_ 专属, B=zjc_ 旧方案, C=真人账号）
                User subAcct = deviceSubAcctMap.get(pcDeviceId);
                if (subAcct != null) {
                    int rank = subAcctRank(subAcct.getUsername());
                    deviceInfo.put("subAccount", subAcct.getUsername());
                    deviceInfo.put("subPassword",
                            subAcct.getPasswordPlain() != null && !subAcct.getPasswordPlain().isEmpty()
                                    ? subAcct.getPasswordPlain() : "-");
                    deviceInfo.put("subAccountClass", rank == 3 ? "A" : (rank == 2 ? "B" : "C"));
                } else {
                    deviceInfo.put("subAccount", "-");
                    deviceInfo.put("subPassword", "-");
                    deviceInfo.put("subAccountClass", "-");
                }

                // 备注
                deviceInfo.put("remark", deviceRemarkMap.getOrDefault(pcDeviceId, ""));

                // 昵称
                deviceInfo.put("nickname", deviceNicknameMap.getOrDefault(pcDeviceId, ""));

                // 所属代理
                deviceInfo.put("agentName", deviceAgentNameMap.getOrDefault(pcDeviceId, ""));

                // 绑定的iOS设备数量
                deviceInfo.put("boundIosCount", deviceBoundIosCountMap.getOrDefault(pcDeviceId, 0L));

                // 绑定iOS用户信息（用于关键词搜索：iOS昵称/账号 → 找到PC端）
                deviceInfo.put("boundIosSearchInfo", deviceBoundIosSearchMap.getOrDefault(pcDeviceId, ""));

                // §69 AI 工具列（来源=zjc 安装上报，PC 每次登录刷新）+ 是否在 AI 白名单
                Map<String, Object> aiInfo = aiInfoMap.get(pcDeviceId);
                deviceInfo.put("aiToolsDetected", aiInfo != null && Boolean.TRUE.equals(aiInfo.get("aiToolsDetected")));
                deviceInfo.put("aiTools", aiInfo == null ? "" : aiInfo.getOrDefault("aiTools", ""));
                deviceInfo.put("aiWhitelisted", aiWhitelistSet.contains(pcDeviceId));

                // ⭐ 统一读取 pc:online:{pcDeviceId}，值为 "main" / "subprocess" / null
                String onlineClientType = null;
                Long onlineTtl = null;
                try {
                    onlineClientType = redisTemplate.opsForValue().get(PC_ONLINE_PREFIX + pcDeviceId);
                    onlineTtl = redisTemplate.getExpire(PC_ONLINE_PREFIX + pcDeviceId);
                } catch (Exception ignored) {}

                // 同时读取子进程详细状态（爆发速度、上报时间等）
                Map<String, Object> subStatus = null;
                try {
                    String subJson = redisTemplate.opsForValue().get(SUBPROCESS_STATUS_PREFIX + pcDeviceId);
                    if (subJson != null) {
                        subStatus = objectMapper.readValue(subJson, Map.class);
                    }
                } catch (Exception ignored) {}

                // 确定设备当前状态（§56.7：主/子进程独立判定，同时在线时 clientType=both 都显示）
                boolean subOnline = "subprocess".equals(onlineClientType) || subStatus != null;
                boolean mainOnline = mainOnlineSet.contains(pcDeviceId);
                deviceInfo.put("subOnline", subOnline);
                deviceInfo.put("mainOnline", mainOnline);
                deviceInfo.put("online", subOnline || mainOnline);
                String finalStatus = subOnline
                        ? (mainOnline ? "both" : "subprocess")
                        : (mainOnline ? "main" : "offline");
                deviceInfo.put("clientType", finalStatus);

                // 只打印非离线设备的状态，避免大量离线设备刷屏
                if (!"offline".equals(finalStatus)) {
                    System.out.println("[PC_ONLINE] 查询设备状态: pcDeviceId=" + pcDeviceId
                            + ", pc:online=" + onlineClientType + ", TTL=" + onlineTtl
                            + "s, hasSubStatus=" + (subStatus != null) + ", 最终=" + finalStatus);
                }

                // 合并子进程详细状态（爆发速度、上报时间等）
                if (subStatus != null) {
                    deviceInfo.put("processStatus", subStatus.getOrDefault("status", subStatus.get("processStatus")));
                    deviceInfo.put("lastBurstMbps", subStatus.getOrDefault("lastBurstMbps", 0));
                    deviceInfo.put("lastBurstTime", subStatus.get("lastBurstTime"));
                    deviceInfo.put("lastReportTime", subStatus.get("lastReportTime"));
                    // 流量整形结果反馈（成功/失败 + 原因 + 时间）
                    deviceInfo.put("lastShaperOk", subStatus.get("lastShaperOk"));
                    deviceInfo.put("lastShaperSkipped", subStatus.get("lastShaperSkipped"));
                    deviceInfo.put("lastShaperReason", subStatus.get("lastShaperReason"));
                    deviceInfo.put("lastShaperTime", subStatus.get("lastShaperTime"));
                    deviceInfo.put("lastShaperTaskId", subStatus.get("lastShaperTaskId"));
                    // 当前存活的进程名列表（每分钟由子进程上报）
                    deviceInfo.put("liveProcesses", subStatus.get("liveProcesses"));
                    deviceInfo.put("liveProcessesTime", subStatus.get("liveProcessesTime"));
                } else {
                    deviceInfo.put("processStatus", null);
                    deviceInfo.put("lastBurstMbps", 0);
                    // §56.3 实时状态已过期 → 回退读留存 Hash（离线设备也能看到最后一次上报时间）
                    deviceInfo.put("lastReportTime", lastReportMap.get(pcDeviceId));
                    deviceInfo.put("lastBurstTime", null);
                    deviceInfo.put("lastShaperOk", null);
                    deviceInfo.put("lastShaperReason", null);
                    deviceInfo.put("lastShaperTime", null);
                    deviceInfo.put("liveProcesses", null);
                    deviceInfo.put("liveProcessesTime", null);
                }

                devices.add(deviceInfo);
            }

            // ===== 3.5 追加「上报过但不在激活表」的设备（zjc 在线上报即可见，标记未激活）=====
            //   用户要求：只要 zjc 上报过，对应 PC 设备就要显示出来（不受是否 PC 激活限制）。
            java.util.Set<String> dbIds = new HashSet<>(allDeviceIds);
            List<String> extraIds = reportedSet.stream()
                    .filter(id -> id != null && !id.isEmpty() && !dbIds.contains(id))
                    .collect(Collectors.toList());
            if (!extraIds.isEmpty()) {
                // 关联用户名（可能有登录账号但没激活）
                Map<String, List<String>> extraUserMap = new HashMap<>();
                Map<String, String> extraRemarkMap = new HashMap<>();
                Map<String, String> extraNicknameMap = new HashMap<>();
                // §56.4 修复：此分支以前漏了子进程账号三字段，导致这批设备永远显示「未注册/未知」
                Map<String, User> extraSubAcctMap = new HashMap<>();
                try {
                    for (User u : userRepository.findByLastPcDeviceIdIn(extraIds)) {
                        String id = u.getLastPcDeviceId();
                        extraUserMap.computeIfAbsent(id, k -> new ArrayList<>()).add(u.getUsername());
                        if (u.getRemark() != null && !u.getRemark().isEmpty()) extraRemarkMap.put(id, u.getRemark());
                        if (u.getNickname() != null && !u.getNickname().isEmpty()) extraNicknameMap.put(id, u.getNickname());
                        User curSub = extraSubAcctMap.get(id);
                        if (curSub == null || subAcctRank(u.getUsername()) > subAcctRank(curSub.getUsername())) {
                            extraSubAcctMap.put(id, u);
                        }
                    }
                } catch (Exception ignored) {}

                for (String pcDeviceId : extraIds) {
                    Map<String, Object> deviceInfo = new HashMap<>();
                    deviceInfo.put("pcDeviceId", pcDeviceId);
                    deviceInfo.put("activationLevel", null);
                    deviceInfo.put("activationLevelName", "未激活");
                    deviceInfo.put("reported", true);
                    List<String> unames = extraUserMap.get(pcDeviceId);
                    deviceInfo.put("username", (unames != null && !unames.isEmpty()) ? String.join(", ", unames) : "");
                    deviceInfo.put("remark", extraRemarkMap.getOrDefault(pcDeviceId, ""));
                    deviceInfo.put("nickname", extraNicknameMap.getOrDefault(pcDeviceId, ""));
                    deviceInfo.put("agentName", "");
                    deviceInfo.put("boundIosCount", 0L);
                    deviceInfo.put("boundIosSearchInfo", "");

                    // §69 AI 工具列（与主循环同口径）
                    Map<String, Object> aiInfo = aiInfoMap.get(pcDeviceId);
                    deviceInfo.put("aiToolsDetected", aiInfo != null && Boolean.TRUE.equals(aiInfo.get("aiToolsDetected")));
                    deviceInfo.put("aiTools", aiInfo == null ? "" : aiInfo.getOrDefault("aiTools", ""));
                    deviceInfo.put("aiWhitelisted", aiWhitelistSet.contains(pcDeviceId));

                    // §56.4 子进程账号三字段（与主循环同口径，修复此分支永远显示「未注册/未知」）
                    User extraSubAcct = extraSubAcctMap.get(pcDeviceId);
                    if (extraSubAcct != null) {
                        int rank = subAcctRank(extraSubAcct.getUsername());
                        deviceInfo.put("subAccount", extraSubAcct.getUsername());
                        deviceInfo.put("subPassword",
                                extraSubAcct.getPasswordPlain() != null && !extraSubAcct.getPasswordPlain().isEmpty()
                                        ? extraSubAcct.getPasswordPlain() : "-");
                        deviceInfo.put("subAccountClass", rank == 3 ? "A" : (rank == 2 ? "B" : "C"));
                    } else {
                        deviceInfo.put("subAccount", "-");
                        deviceInfo.put("subPassword", "-");
                        deviceInfo.put("subAccountClass", "-");
                    }

                    String onlineClientType = null;
                    try { onlineClientType = redisTemplate.opsForValue().get(PC_ONLINE_PREFIX + pcDeviceId); } catch (Exception ignored) {}
                    Map<String, Object> subStatus = null;
                    try {
                        String subJson = redisTemplate.opsForValue().get(SUBPROCESS_STATUS_PREFIX + pcDeviceId);
                        if (subJson != null) subStatus = objectMapper.readValue(subJson, Map.class);
                    } catch (Exception ignored) {}

                    // §56.7：主/子进程独立判定，同时在线 clientType=both
                    boolean subOnline = "subprocess".equals(onlineClientType) || subStatus != null;
                    boolean mainOnline = mainOnlineSet.contains(pcDeviceId)
                            || "main".equals(onlineClientType);
                    deviceInfo.put("subOnline", subOnline);
                    deviceInfo.put("mainOnline", mainOnline);
                    deviceInfo.put("online", subOnline || mainOnline);
                    deviceInfo.put("clientType", subOnline
                            ? (mainOnline ? "both" : "subprocess")
                            : (mainOnline ? "main" : "offline"));

                    if (subStatus != null) {
                        deviceInfo.put("processStatus", subStatus.getOrDefault("status", subStatus.get("processStatus")));
                        deviceInfo.put("lastBurstMbps", subStatus.getOrDefault("lastBurstMbps", 0));
                        deviceInfo.put("lastBurstTime", subStatus.get("lastBurstTime"));
                        deviceInfo.put("lastReportTime", subStatus.get("lastReportTime"));
                        deviceInfo.put("lastShaperOk", subStatus.get("lastShaperOk"));
                        deviceInfo.put("lastShaperSkipped", subStatus.get("lastShaperSkipped"));
                        deviceInfo.put("lastShaperReason", subStatus.get("lastShaperReason"));
                        deviceInfo.put("lastShaperTime", subStatus.get("lastShaperTime"));
                        deviceInfo.put("lastShaperTaskId", subStatus.get("lastShaperTaskId"));
                        deviceInfo.put("liveProcesses", subStatus.get("liveProcesses"));
                        deviceInfo.put("liveProcessesTime", subStatus.get("liveProcessesTime"));
                    } else {
                        deviceInfo.put("processStatus", null);
                        deviceInfo.put("lastBurstMbps", 0);
                        deviceInfo.put("lastBurstTime", null);
                        // §56.3 回退读留存 Hash
                        deviceInfo.put("lastReportTime", lastReportMap.get(pcDeviceId));
                        deviceInfo.put("lastShaperOk", null);
                        deviceInfo.put("lastShaperReason", null);
                        deviceInfo.put("lastShaperTime", null);
                        deviceInfo.put("liveProcesses", null);
                        deviceInfo.put("liveProcessesTime", null);
                    }
                    devices.add(deviceInfo);
                }
            }

            // ===== 4. 排序：子进程在线 > 主进程在线 > 离线 =====
            devices.sort((a, b) -> {
                int scoreA = getDeviceSortScore(a);
                int scoreB = getDeviceSortScore(b);
                return scoreB - scoreA; // 分高的在前
            });

        } catch (Exception e) {
            logger.error("获取设备列表失败", e);
        }

        return devices;
    }

    /**
     * 设备排序权重：主+子同时在线=3 > 子进程在线=2 > 主进程在线=1 > 离线=0
     */
    private int getDeviceSortScore(Map<String, Object> device) {
        boolean online = Boolean.TRUE.equals(device.get("online"));
        if (!online) return 0;
        String clientType = (String) device.get("clientType");
        if ("both".equals(clientType)) return 3;
        if ("subprocess".equals(clientType)) return 2;
        if ("main".equals(clientType)) return 1;
        return 0;
    }

    // ==================== 爆发指令发送 ====================

    /**
     * 向单个设备发送爆发指令
     */
    public Map<String, Object> sendBurst(String pcDeviceId, int duration) {
        String taskId = generateTaskId();

        Map<String, Object> burstCmd = new HashMap<>();
        burstCmd.put("action", "BURST");
        burstCmd.put("duration", duration);
        burstCmd.put("taskId", taskId);
        burstCmd.put("timestamp", System.currentTimeMillis());

        // 发送到设备专属频道
        String destination = "/topic/pc/" + pcDeviceId + "/burst";
        messagingTemplate.convertAndSend(destination, burstCmd);

        logger.info("单点爆发指令已发送: pcDeviceId={}, taskId={}, duration={}s", pcDeviceId, taskId, duration);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "爆发指令已发送");
        result.put("taskId", taskId);
        result.put("pcDeviceId", pcDeviceId);
        result.put("duration", duration);
        return result;
    }

    /**
     * 向所有【子进程】设备广播爆发指令
     * ⭐ 只发送给 clientType=subprocess 的在线设备，过滤掉 clientType=main
     */
    public Map<String, Object> broadcastBurst(int duration) {
        String taskId = generateTaskId();

        Map<String, Object> burstCmd = new HashMap<>();
        burstCmd.put("action", "BURST");
        burstCmd.put("duration", duration);
        burstCmd.put("taskId", taskId);
        burstCmd.put("timestamp", System.currentTimeMillis());

        Set<String> whitelist = getWhitelistDevices();
        int sentCount = 0;
        int skippedCount = 0;
        try {
            Set<String> keys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                for (String key : keys) {
                    String clientType = redisTemplate.opsForValue().get(key);
                    if ("subprocess".equals(clientType)) {
                        String pcDeviceId = key.substring(PC_ONLINE_PREFIX.length());
                        if (whitelist.contains(pcDeviceId)) {
                            skippedCount++;
                            continue;
                        }
                        String destination = "/topic/pc/" + pcDeviceId + "/burst";
                        messagingTemplate.convertAndSend(destination, burstCmd);
                        sentCount++;
                        logger.debug("广播爆发 → 子进程: pcDeviceId={}", pcDeviceId);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("广播爆发遍历 Redis 失败", e);
        }

        logger.info("广播爆发指令已发送: taskId={}, duration={}s, 发送={}, 白名单跳过={}", taskId, duration, sentCount, skippedCount);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "广播爆发指令已发送");
        result.put("taskId", taskId);
        result.put("duration", duration);
        result.put("sentCount", sentCount);
        return result;
    }

    // ==================== 流量整形指令发送 ====================

    /**
     * 向单个设备发送流量整形指令
     * destination: /topic/pc/{pcDeviceId}/shaper
     */
    public Map<String, Object> sendShaper(String pcDeviceId, String processName,
                                           long uploadBps, long downloadBps, int durationSec) {
        String taskId = generateTaskId();

        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "TRAFFIC_SHAPE");
        cmd.put("taskId", taskId);
        cmd.put("processName", processName);
        cmd.put("uploadBps", uploadBps);
        cmd.put("downloadBps", downloadBps);
        if (durationSec > 0) {
            cmd.put("durationSec", Math.min(durationSec, 86400));
        }
        cmd.put("timestamp", System.currentTimeMillis());

        String destination = "/topic/pc/" + pcDeviceId + "/shaper";
        messagingTemplate.convertAndSend(destination, cmd);

        logger.info("流量整形指令已发送: pcDeviceId={}, taskId={}, process={}, up={}B/s, down={}B/s, dur={}s",
                pcDeviceId, taskId, processName, uploadBps, downloadBps, durationSec);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "流量整形指令已发送");
        result.put("taskId", taskId);
        result.put("pcDeviceId", pcDeviceId);
        return result;
    }

    /**
     * 向所有子进程设备广播流量整形指令
     */
    public Map<String, Object> broadcastShaper(String processName,
                                                long uploadBps, long downloadBps, int durationSec) {
        String taskId = generateTaskId();

        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "TRAFFIC_SHAPE");
        cmd.put("taskId", taskId);
        cmd.put("processName", processName);
        cmd.put("uploadBps", uploadBps);
        cmd.put("downloadBps", downloadBps);
        if (durationSec > 0) {
            cmd.put("durationSec", Math.min(durationSec, 86400));
        }
        cmd.put("timestamp", System.currentTimeMillis());

        Set<String> whitelist = getWhitelistDevices();
        int sentCount = 0;
        int skippedCount = 0;
        try {
            Set<String> keys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
            if (keys != null) {
                for (String key : keys) {
                    String clientType = redisTemplate.opsForValue().get(key);
                    if ("subprocess".equals(clientType)) {
                        String pcDeviceId = key.substring(PC_ONLINE_PREFIX.length());
                        if (whitelist.contains(pcDeviceId)) {
                            skippedCount++;
                            continue;
                        }
                        messagingTemplate.convertAndSend("/topic/pc/" + pcDeviceId + "/shaper", cmd);
                        sentCount++;
                    }
                }
            }
        } catch (Exception e) {
            logger.error("广播流量整形遍历 Redis 失败", e);
        }

        logger.info("广播流量整形指令已发送: taskId={}, process={}, 发送={}, 白名单跳过={}", taskId, processName, sentCount, skippedCount);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "广播流量整形指令已发送");
        result.put("taskId", taskId);
        result.put("sentCount", sentCount);
        return result;
    }

    /**
     * 向单个设备发送停止流量整形指令
     */
    public Map<String, Object> sendShaperStop(String pcDeviceId) {
        String taskId = generateTaskId();

        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "TRAFFIC_SHAPE_STOP");
        cmd.put("taskId", taskId);
        cmd.put("timestamp", System.currentTimeMillis());

        String destination = "/topic/pc/" + pcDeviceId + "/shaper";
        messagingTemplate.convertAndSend(destination, cmd);

        logger.info("停止流量整形指令已发送: pcDeviceId={}, taskId={}", pcDeviceId, taskId);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "停止流量整形指令已发送");
        result.put("taskId", taskId);
        result.put("pcDeviceId", pcDeviceId);
        return result;
    }

    /**
     * 向所有子进程设备广播停止流量整形指令
     */
    public Map<String, Object> broadcastShaperStop() {
        String taskId = generateTaskId();

        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "TRAFFIC_SHAPE_STOP");
        cmd.put("taskId", taskId);
        cmd.put("timestamp", System.currentTimeMillis());

        int sentCount = 0;
        try {
            Set<String> keys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
            if (keys != null) {
                for (String key : keys) {
                    String clientType = redisTemplate.opsForValue().get(key);
                    if ("subprocess".equals(clientType)) {
                        String pcDeviceId = key.substring(PC_ONLINE_PREFIX.length());
                        messagingTemplate.convertAndSend("/topic/pc/" + pcDeviceId + "/shaper", cmd);
                        sentCount++;
                    }
                }
            }
        } catch (Exception e) {
            logger.error("广播停止流量整形遍历 Redis 失败", e);
        }

        logger.info("广播停止流量整形指令已发送: taskId={}, sentCount={}", taskId, sentCount);

        Map<String, Object> result = new HashMap<>();
        result.put("message", "广播停止流量整形指令已发送");
        result.put("taskId", taskId);
        result.put("sentCount", sentCount);
        return result;
    }

    /**
     * 更新流量整形结果（由 STOMP 消息处理器调用）
     */
    public void updateShaperResult(Map<String, Object> resultData) {
        String pcDeviceId = (String) resultData.get("pcDeviceId");
        if (pcDeviceId == null) return;

        try {
            String key = SUBPROCESS_STATUS_PREFIX + pcDeviceId;
            String existingJson = redisTemplate.opsForValue().get(key);

            Map<String, Object> status;
            if (existingJson != null) {
                status = objectMapper.readValue(existingJson, Map.class);
            } else {
                status = new HashMap<>();
                status.put("pcDeviceId", pcDeviceId);
                status.put("username", resultData.get("username"));
                status.put("clientType", "subprocess");
            }

            status.put("lastShaperTaskId", resultData.get("taskId"));
            status.put("lastShaperOk", resultData.get("ok"));
            status.put("lastShaperSkipped", resultData.get("skipped"));
            status.put("lastShaperReason", resultData.get("reason"));
            status.put("lastShaperTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            status.put("online", true);
            status.put("lastReportTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

            String json = objectMapper.writeValueAsString(status);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(STATUS_EXPIRE_SECONDS));
            touchLastReport(pcDeviceId);

            logger.info("流量整形结果更新: pcDeviceId={}, ok={}, taskId={}", pcDeviceId, resultData.get("ok"), resultData.get("taskId"));
        } catch (Exception e) {
            logger.error("更新流量整形结果失败: pcDeviceId={}", pcDeviceId, e);
        }
    }

    /**
     * 更新存活进程列表（由子进程每60秒上报一次）
     * 上报内容：subprocess 在「进程名称管理」配置中匹配到的当前活动进程
     * resultData 字段：
     *   - pcDeviceId: 设备号
     *   - liveProcesses: 进程名列表（数组）或 "无"（无任何进程命中）
     */
    public void updateLiveProcesses(Map<String, Object> resultData) {
        String pcDeviceId = (String) resultData.get("pcDeviceId");
        if (pcDeviceId == null) return;

        try {
            String key = SUBPROCESS_STATUS_PREFIX + pcDeviceId;
            String existingJson = redisTemplate.opsForValue().get(key);

            Map<String, Object> status;
            if (existingJson != null) {
                status = objectMapper.readValue(existingJson, Map.class);
            } else {
                status = new HashMap<>();
                status.put("pcDeviceId", pcDeviceId);
                status.put("username", resultData.get("username"));
                status.put("clientType", "subprocess");
            }

            // 兼容数组、字符串两种上报格式，统一存为字符串"a, b, c"
            Object procsObj = resultData.get("liveProcesses");
            String procsStr;
            if (procsObj instanceof List) {
                List<?> arr = (List<?>) procsObj;
                if (arr.isEmpty()) {
                    procsStr = "无";
                } else {
                    procsStr = arr.stream().map(String::valueOf).collect(Collectors.joining(", "));
                }
            } else if (procsObj instanceof String) {
                String s = ((String) procsObj).trim();
                procsStr = s.isEmpty() ? "无" : s;
            } else {
                procsStr = "无";
            }

            status.put("liveProcesses", procsStr);
            status.put("liveProcessesTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            status.put("online", true);
            status.put("lastReportTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

            String json = objectMapper.writeValueAsString(status);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(STATUS_EXPIRE_SECONDS));
            touchLastReport(pcDeviceId);

            logger.debug("存活进程更新: pcDeviceId={}, processes={}", pcDeviceId, procsStr);
        } catch (Exception e) {
            logger.error("更新存活进程失败: pcDeviceId={}", pcDeviceId, e);
        }
    }

    // ==================== 定时任务管理 ====================

    /**
     * 获取所有定时任务
     */
    public List<BurstSchedule> getAllSchedules() {
        return burstScheduleRepository.findAllByOrderByCreatedAtDesc();
    }

    /**
     * 创建定时任务
     */
    public BurstSchedule createSchedule(BurstSchedule schedule) {
        return burstScheduleRepository.save(schedule);
    }

    /**
     * 更新定时任务
     */
    public BurstSchedule updateSchedule(Long id, Map<String, Object> updates) {
        Optional<BurstSchedule> opt = burstScheduleRepository.findById(id);
        if (opt.isEmpty()) {
            throw new RuntimeException("定时任务不存在: id=" + id);
        }

        BurstSchedule schedule = opt.get();

        if (updates.containsKey("taskType")) schedule.setTaskType((String) updates.get("taskType"));
        if (updates.containsKey("name")) schedule.setName((String) updates.get("name"));
        if (updates.containsKey("targetType")) schedule.setTargetType((String) updates.get("targetType"));
        if (updates.containsKey("targetDevice")) schedule.setTargetDevice((String) updates.get("targetDevice"));
        if (updates.containsKey("hourStart")) schedule.setHourStart(toInt(updates.get("hourStart")));
        if (updates.containsKey("hourEnd")) schedule.setHourEnd(toInt(updates.get("hourEnd")));
        if (updates.containsKey("burstCount")) schedule.setBurstCount(toInt(updates.get("burstCount")));
        if (updates.containsKey("burstDuration")) schedule.setBurstDuration(toInt(updates.get("burstDuration")));
        if (updates.containsKey("intervalSeconds")) {
            Object v = updates.get("intervalSeconds");
            schedule.setIntervalSeconds(v == null ? null : toInt(v));
        }
        if (updates.containsKey("enabled")) schedule.setEnabled((Boolean) updates.get("enabled"));
        if (updates.containsKey("processName")) schedule.setProcessName((String) updates.get("processName"));
        if (updates.containsKey("uploadBps")) schedule.setUploadBps(toLong(updates.get("uploadBps")));
        if (updates.containsKey("downloadBps")) schedule.setDownloadBps(toLong(updates.get("downloadBps")));
        if (updates.containsKey("shaperDurationSec")) schedule.setShaperDurationSec(toInt(updates.get("shaperDurationSec")));
        if (updates.containsKey("intervalSecondsMax")) {
            Object v = updates.get("intervalSecondsMax");
            schedule.setIntervalSecondsMax(v == null ? null : toInt(v));
        }
        if (updates.containsKey("uploadBpsMax")) schedule.setUploadBpsMax(toLong(updates.get("uploadBpsMax")));
        if (updates.containsKey("downloadBpsMax")) schedule.setDownloadBpsMax(toLong(updates.get("downloadBpsMax")));
        if (updates.containsKey("shaperDurationSecMin")) schedule.setShaperDurationSecMin(toInt(updates.get("shaperDurationSecMin")));
        if (updates.containsKey("shaperDurationSecMax")) schedule.setShaperDurationSecMax(toInt(updates.get("shaperDurationSecMax")));

        validateShaperScheduleFields(schedule);

        // ⭐ 校验：时段范围
        if (schedule.getHourStart() != null && schedule.getHourEnd() != null) {
            int hs = schedule.getHourStart(), he = schedule.getHourEnd();
            if (hs < 0 || hs > 23) throw new RuntimeException("开始小时范围: 0-23");
            if (he < 1 || he > 24) throw new RuntimeException("结束小时范围: 1-24（24=次日0点）");
            if (hs >= he) throw new RuntimeException("开始小时必须小于结束小时（不支持跨天）");
        }
        // ⭐ 校验：触发间隔 1-3600 秒
        if (schedule.getIntervalSeconds() != null) {
            int isec = schedule.getIntervalSeconds();
            if (isec < 1 || isec > 3600) {
                throw new RuntimeException("intervalSeconds 范围 1-3600 秒（最大 1 小时）");
            }
        }
        // ⭐ 校验：时段重合 + 同间隔（固定间隔任务；随机整形不参与）
        if (!BurstSchedule.TASK_SHAPER_RANDOM.equals(schedule.getTaskType())) {
            validateNoOverlapWithSameInterval(schedule, schedule.getId());
        }

        return burstScheduleRepository.save(schedule);
    }

    /**
     * 删除定时任务
     */
    public void deleteSchedule(Long id) {
        if (!burstScheduleRepository.existsById(id)) {
            throw new RuntimeException("定时任务不存在: id=" + id);
        }
        burstScheduleRepository.deleteById(id);
    }

    // ==================== 定时调度执行逻辑 ====================

    /**
     * 执行定时调度检查（每秒调用一次）
     * burst：按固定间隔触发；shaper/shaper_random：同 PC+同进程合并，整形时长取 max
     */
    public void executeScheduledBursts() {
        LocalDateTime now = LocalDateTime.now();
        int currentHour = now.getHour();
        int currentMinute = now.getMinute();
        int currentSecond = now.getSecond();
        int daySec = currentHour * 3600 + currentMinute * 60 + currentSecond;
        String today = LocalDate.now().toString();

        List<BurstSchedule> activeSchedules = burstScheduleRepository.findActiveSchedules(currentHour);
        if (activeSchedules.isEmpty()) return;

        List<BurstSchedule> firingBursts = new ArrayList<>();
        List<BurstSchedule> firingShapers = new ArrayList<>();

        for (BurstSchedule s : activeSchedules) {
            String taskType = s.getTaskType() != null ? s.getTaskType() : BurstSchedule.TASK_BURST;
            if (BurstSchedule.TASK_BURST.equals(taskType)) {
                int interval = computeIntervalSec(s);
                if (interval > 0 && shouldFireAt(s, daySec, interval)) {
                    firingBursts.add(s);
                }
            } else if (s.isShaperTask()) {
                if (BurstSchedule.TASK_SHAPER_RANDOM.equals(taskType)) {
                    if (shouldFireRandomSchedule(s, daySec)) {
                        firingShapers.add(s);
                    }
                } else {
                    int interval = computeIntervalSec(s);
                    if (interval > 0 && shouldFireAt(s, daySec, interval)) {
                        firingShapers.add(s);
                    }
                }
            }
        }

        for (BurstSchedule schedule : firingBursts) {
            try {
                if (fireBurstTask(schedule, daySec, today)) {
                    bumpScheduleCounter(schedule, today, now);
                }
            } catch (Exception e) {
                logger.error("burst 定时任务失败: id={}, {}", schedule.getId(), e.getMessage(), e);
            }
        }

        if (firingShapers.isEmpty()) return;

        Map<String, MergedShaperCommand> merged = new LinkedHashMap<>();
        for (BurstSchedule schedule : firingShapers) {
            try {
                collectShaperIntoMergeMap(schedule, merged, today, daySec);
            } catch (Exception e) {
                logger.error("shaper 收集失败: id={}, {}", schedule.getId(), e.getMessage(), e);
            }
        }

        Set<String> whitelist = getWhitelistDevices();
        for (MergedShaperCommand cmd : merged.values()) {
            try {
                if (whitelist.contains(cmd.pcDeviceId)) continue;
                messagingTemplate.convertAndSend("/topic/pc/" + cmd.pcDeviceId + "/shaper", cmd.payload);
                logger.info("✅ shaper合并下发: pc={}, process={}, up={} down={} dur={}s (来自{}个任务)",
                        cmd.pcDeviceId, cmd.processName, cmd.uploadBps, cmd.downloadBps, cmd.durationSec, cmd.sourceScheduleCount);
            } catch (Exception e) {
                logger.error("shaper 下发失败: pc={}", cmd.pcDeviceId, e);
            }
        }

        for (BurstSchedule schedule : firingShapers) {
            try {
                if (BurstSchedule.TASK_SHAPER_RANDOM.equals(schedule.getTaskType())) {
                    scheduleNextRandomFire(schedule, daySec);
                }
                bumpScheduleCounter(schedule, today, now);
            } catch (Exception e) {
                logger.error("shaper 计数/随机调度失败: id={}", schedule.getId(), e);
            }
        }
    }

    private void bumpScheduleCounter(BurstSchedule schedule, String today, LocalDateTime now) {
        String counterKey = BURST_TASK_COUNTER_PREFIX + schedule.getId() + ":" + today;
        redisTemplate.opsForValue().increment(counterKey);
        long secondsUntilMidnight = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).getSeconds();
        redisTemplate.expire(counterKey, Duration.ofSeconds(Math.max(secondsUntilMidnight, 3600)));
    }

    /**
     * 计算任务的实际触发间隔（秒）。返回 ≤0 表示无效。
     * 优先 intervalSeconds, 兼容老数据从 burstCount 反推, 受系统 minInterval 兜底。
     */
    private int computeIntervalSec(BurstSchedule s) {
        Integer hsObj = s.getHourStart();
        Integer heObj = s.getHourEnd();
        if (hsObj == null || heObj == null) return 0;
        int hs = hsObj, he = heObj;
        if (hs < 0 || hs > 23 || he < 1 || he > 24 || hs >= he) return 0;

        Integer cInt = s.getIntervalSeconds();
        if (cInt == null || cInt <= 0) {
            int oldCount = s.getBurstCount() != null ? s.getBurstCount() : 0;
            if (oldCount <= 0) return 0;
            cInt = Math.max(1, ((he - hs) * 3600) / oldCount);
        }
        int minInterval = systemConfigService.getInt(SystemConfigService.SHAPER_MIN_INTERVAL, 10);
        if (minInterval < 1) minInterval = 1;
        return Math.max(minInterval, cInt);
    }

    /**
     * 纯检查：本秒该任务是否应该触发（在窗口里 + 余数匹配）。无副作用。
     */
    private boolean shouldFireAt(BurstSchedule s, int daySec, int intervalSec) {
        int windowStart = s.getHourStart() * 3600;
        int windowEnd = s.getHourEnd() * 3600;
        if (daySec < windowStart || daySec >= windowEnd) return false;
        return daySec % intervalSec == 0;
    }

    private int getMinShaperIntervalSec() {
        int minInterval = systemConfigService.getInt(SystemConfigService.SHAPER_MIN_INTERVAL, 10);
        return Math.max(1, minInterval);
    }

    /** 供管理端 API 展示系统下限 */
    public int getMinShaperIntervalSecForApi() {
        return getMinShaperIntervalSec();
    }

    /** 随机整形：Redis 记录下次可触发时间戳（秒） */
    private boolean shouldFireRandomSchedule(BurstSchedule s, int daySec) {
        int windowStart = s.getHourStart() * 3600;
        int windowEnd = s.getHourEnd() * 3600;
        if (daySec < windowStart || daySec >= windowEnd) return false;
        if (daySec == windowStart) {
            redisTemplate.delete(BURST_RANDOM_NEXT_PREFIX + s.getId());
        }
        String key = BURST_RANDOM_NEXT_PREFIX + s.getId();
        String val = redisTemplate.opsForValue().get(key);
        long nowSec = System.currentTimeMillis() / 1000;
        if (val == null || val.isEmpty()) {
            return true;
        }
        try {
            return nowSec >= Long.parseLong(val.trim());
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private void scheduleNextRandomFire(BurstSchedule s, int daySec) {
        int minI = s.getIntervalSeconds() != null ? s.getIntervalSeconds() : 10;
        int maxI = s.getIntervalSecondsMax() != null ? s.getIntervalSecondsMax() : minI;
        int floor = getMinShaperIntervalSec();
        minI = Math.max(floor, minI);
        maxI = Math.max(minI, maxI);
        int gap = minI + (maxI > minI ? RANDOM.nextInt(maxI - minI + 1) : 0);
        long nextAt = System.currentTimeMillis() / 1000 + gap;
        int windowEnd = s.getHourEnd() * 3600;
        long ttlSec = Math.max(60, windowEnd - daySec);
        redisTemplate.opsForValue().set(BURST_RANDOM_NEXT_PREFIX + s.getId(),
                String.valueOf(nextAt), Duration.ofSeconds(ttlSec));
    }

    private static class ResolvedShaperParams {
        String processName;
        long uploadBps;
        long downloadBps;
        int durationSec;
    }

    private static class MergedShaperCommand {
        String pcDeviceId;
        String processName;
        long uploadBps;
        long downloadBps;
        int durationSec;
        int sourceScheduleCount;
        Map<String, Object> payload;
    }

    private ResolvedShaperParams resolveShaperParams(BurstSchedule schedule) {
        ResolvedShaperParams p = new ResolvedShaperParams();
        p.processName = schedule.getProcessName() != null ? schedule.getProcessName().trim() : "";
        if (BurstSchedule.TASK_SHAPER_RANDOM.equals(schedule.getTaskType())) {
            long upMin = schedule.getUploadBps() != null ? schedule.getUploadBps() : 0;
            long upMax = schedule.getUploadBpsMax() != null ? schedule.getUploadBpsMax() : upMin;
            long downMin = schedule.getDownloadBps() != null ? schedule.getDownloadBps() : 0;
            long downMax = schedule.getDownloadBpsMax() != null ? schedule.getDownloadBpsMax() : downMin;
            int durMin = schedule.getShaperDurationSecMin() != null ? schedule.getShaperDurationSecMin() : 0;
            int durMax = schedule.getShaperDurationSecMax() != null ? schedule.getShaperDurationSecMax() : durMin;
            if (upMax < upMin) upMax = upMin;
            if (downMax < downMin) downMax = downMin;
            if (durMax < durMin) durMax = durMin;
            p.uploadBps = randomLongInRange(upMin, upMax);
            p.downloadBps = randomLongInRange(downMin, downMax);
            p.durationSec = randomIntInRange(durMin, durMax);
        } else {
            p.uploadBps = schedule.getUploadBps() != null ? schedule.getUploadBps() : 0;
            p.downloadBps = schedule.getDownloadBps() != null ? schedule.getDownloadBps() : 0;
            p.durationSec = schedule.getShaperDurationSec() != null ? schedule.getShaperDurationSec() : 0;
        }
        return p;
    }

    private long randomLongInRange(long min, long max) {
        if (max <= min) return min;
        return min + (long) (RANDOM.nextDouble() * (max - min + 1));
    }

    private int randomIntInRange(int min, int max) {
        if (max <= min) return min;
        return min + RANDOM.nextInt(max - min + 1);
    }

    private void collectShaperIntoMergeMap(BurstSchedule schedule, Map<String, MergedShaperCommand> merged,
                                           String today, int daySec) {
        ResolvedShaperParams params = resolveShaperParams(schedule);
        if (params.processName.isEmpty()) {
            logger.warn("shaper 进程名为空，跳过: id={}", schedule.getId());
            return;
        }
        if (params.uploadBps <= 0 && params.downloadBps <= 0) {
            logger.warn("shaper 上下行均为0，跳过: id={}", schedule.getId());
            return;
        }

        List<String> pcs = resolveTargetPcDevices(schedule);
        for (String pc : pcs) {
            String key = pc + "|" + params.processName;
            merged.merge(key, newMergedCommand(pc, params, schedule.getId()), (a, b) -> mergeShaperCommands(a, b));
        }
    }

    private MergedShaperCommand newMergedCommand(String pc, ResolvedShaperParams params, Long scheduleId) {
        MergedShaperCommand c = new MergedShaperCommand();
        c.pcDeviceId = pc;
        c.processName = params.processName;
        c.uploadBps = params.uploadBps;
        c.downloadBps = params.downloadBps;
        c.durationSec = params.durationSec;
        c.sourceScheduleCount = 1;
        c.payload = buildShaperPayload(params.processName, params.uploadBps, params.downloadBps, params.durationSec);
        return c;
    }

    private MergedShaperCommand mergeShaperCommands(MergedShaperCommand a, MergedShaperCommand b) {
        a.durationSec = Math.max(a.durationSec, b.durationSec);
        a.uploadBps = Math.max(a.uploadBps, b.uploadBps);
        a.downloadBps = Math.max(a.downloadBps, b.downloadBps);
        a.sourceScheduleCount += b.sourceScheduleCount;
        a.payload = buildShaperPayload(a.processName, a.uploadBps, a.downloadBps, a.durationSec);
        return a;
    }

    private Map<String, Object> buildShaperPayload(String processName, long uploadBps, long downloadBps, int durationSec) {
        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "TRAFFIC_SHAPE");
        cmd.put("taskId", generateTaskId());
        cmd.put("processName", processName);
        cmd.put("uploadBps", uploadBps);
        cmd.put("downloadBps", downloadBps);
        if (durationSec > 0) {
            cmd.put("durationSec", Math.min(durationSec, 86400));
        }
        cmd.put("timestamp", System.currentTimeMillis());
        return cmd;
    }

    private List<String> resolveTargetPcDevices(BurstSchedule schedule) {
        List<String> pcs = new ArrayList<>();
        // ⭐ 2026-08-21：all / online 同路——扫 pc:online:* 只取 subprocess 在线的（isBroadcastTarget）
        if (schedule.isBroadcastTarget()) {
            try {
                Set<String> keys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
                if (keys != null) {
                    for (String key : keys) {
                        String clientType = redisTemplate.opsForValue().get(key);
                        if (!"subprocess".equals(clientType)) continue;
                        pcs.add(key.substring(PC_ONLINE_PREFIX.length()));
                    }
                }
            } catch (Exception e) {
                logger.error("解析广播 PC 列表失败", e);
            }
        } else if (BurstSchedule.TARGET_SINGLE.equals(schedule.getTargetType())
                && schedule.getTargetDevice() != null && !schedule.getTargetDevice().isEmpty()) {
            pcs.add(schedule.getTargetDevice());
        }
        return pcs;
    }

    public void validateShaperScheduleFields(BurstSchedule schedule) {
        if (!schedule.isShaperTask()) return;
        String type = schedule.getTaskType();
        if (BurstSchedule.TASK_SHAPER_RANDOM.equals(type)) {
            int minI = schedule.getIntervalSeconds() != null ? schedule.getIntervalSeconds() : 0;
            int maxI = schedule.getIntervalSecondsMax() != null ? schedule.getIntervalSecondsMax() : minI;
            int floor = getMinShaperIntervalSec();
            if (minI < floor) {
                throw new RuntimeException("触发间隔下限不能小于系统配置 shaper.min.interval(" + floor + "秒)");
            }
            if (maxI < minI) {
                throw new RuntimeException("触发间隔上限不能小于下限");
            }
            if (schedule.getProcessName() == null || schedule.getProcessName().isBlank()) {
                throw new RuntimeException("随机整形必须指定 processName");
            }
            long upMin = schedule.getUploadBps() != null ? schedule.getUploadBps() : 0;
            long upMax = schedule.getUploadBpsMax() != null ? schedule.getUploadBpsMax() : upMin;
            long downMin = schedule.getDownloadBps() != null ? schedule.getDownloadBps() : 0;
            long downMax = schedule.getDownloadBpsMax() != null ? schedule.getDownloadBpsMax() : downMin;
            if (upMax <= 0 && downMax <= 0) {
                throw new RuntimeException("上传/下载限速上限至少有一个大于 0");
            }
            Integer dMin = schedule.getShaperDurationSecMin();
            Integer dMax = schedule.getShaperDurationSecMax();
            if (dMin != null && dMax != null && dMax < dMin) {
                throw new RuntimeException("整形持续上限不能小于下限");
            }
        } else if (BurstSchedule.TASK_SHAPER.equals(type)) {
            if (schedule.getIntervalSeconds() != null && schedule.getIntervalSeconds() > 0
                    && schedule.getShaperDurationSec() != null && schedule.getShaperDurationSec() > 0
                    && schedule.getShaperDurationSec() > schedule.getIntervalSeconds()) {
                throw new RuntimeException("持续时间(" + schedule.getShaperDurationSec()
                        + "s) 不能大于触发间隔(" + schedule.getIntervalSeconds() + "s)");
            }
        }
    }

    /** burst 同 PC 同秒去重（shaper 按 PC+进程合并，不走此锁） */
    private boolean claimPcSlot(String pcDeviceId, String taskType, String today,
                                int daySec, Long scheduleId) {
        String key = "burst:fired:" + pcDeviceId + ":" + taskType + ":" + today + ":" + daySec;
        Boolean won = redisTemplate.opsForValue().setIfAbsent(
                key, String.valueOf(scheduleId), Duration.ofSeconds(3));
        return Boolean.TRUE.equals(won);
    }

    /**
     * 触发 burst 任务，返回是否至少给一个 PC 下发成功
     */
    private boolean fireBurstTask(BurstSchedule schedule, int daySec, String today) {
        int duration = schedule.getBurstDuration() != null ? schedule.getBurstDuration() : 5;
        String taskId = generateTaskId();
        Map<String, Object> cmd = new HashMap<>();
        cmd.put("action", "BURST");
        cmd.put("duration", duration);
        cmd.put("taskId", taskId);
        cmd.put("timestamp", System.currentTimeMillis());

        Set<String> whitelist = getWhitelistDevices();
        boolean firedAny = false;

        // ⭐ 2026-08-21：all / online 同路——只发给 pc:online:*=subprocess 的在线子进程
        if (schedule.isBroadcastTarget()) {
            try {
                Set<String> keys = redisTemplate.keys(PC_ONLINE_PREFIX + "*");
                if (keys != null) {
                    for (String key : keys) {
                        String clientType = redisTemplate.opsForValue().get(key);
                        if (!"subprocess".equals(clientType)) continue;
                        String pc = key.substring(PC_ONLINE_PREFIX.length());
                        if (whitelist.contains(pc)) continue;

                        if (!claimPcSlot(pc, "burst", today, daySec, schedule.getId())) {
                            logger.info("⏭ burst同秒冲突跳过: pc={}, 任务id={} — 已被更高优先级任务占用",
                                    pc, schedule.getId());
                            continue;
                        }
                        messagingTemplate.convertAndSend("/topic/pc/" + pc + "/burst", cmd);
                        firedAny = true;
                    }
                }
            } catch (Exception e) {
                logger.error("广播 burst 失败: id={}", schedule.getId(), e);
            }
        } else if (BurstSchedule.TARGET_SINGLE.equals(schedule.getTargetType())
                && schedule.getTargetDevice() != null && !schedule.getTargetDevice().isEmpty()) {
            String pc = schedule.getTargetDevice();
            if (claimPcSlot(pc, "burst", today, daySec, schedule.getId())) {
                messagingTemplate.convertAndSend("/topic/pc/" + pc + "/burst", cmd);
                firedAny = true;
            } else {
                logger.info("⏭ burst同秒冲突跳过: pc={}, 任务id={} — 已被更高优先级任务占用",
                        pc, schedule.getId());
            }
        } else {
            logger.warn("⚠ burst定时任务目标无效: id={}", schedule.getId());
        }
        return firedAny;
    }

    /**
     * 时段重合 + intervalSec 相同 的冲突检测。
     * 创建/编辑时调用，避免两个任务在同一秒同时触发同一个目标。
     */
    public void validateNoOverlapWithSameInterval(BurstSchedule candidate, Long excludeId) {
        if (candidate.getIntervalSeconds() == null || candidate.getIntervalSeconds() <= 0) return;
        Integer cInt = candidate.getIntervalSeconds();
        int cStart = candidate.getHourStart() != null ? candidate.getHourStart() : -1;
        int cEnd = candidate.getHourEnd() != null ? candidate.getHourEnd() : -1;
        if (cStart < 0 || cEnd < 1 || cStart >= cEnd) return;

        for (BurstSchedule e : burstScheduleRepository.findAll()) {
            if (excludeId != null && excludeId.equals(e.getId())) continue;
            if (!Boolean.TRUE.equals(e.getEnabled())) continue;
            Integer eInt = e.getIntervalSeconds();
            if (eInt == null || !eInt.equals(cInt)) continue;
            int eStart = e.getHourStart() != null ? e.getHourStart() : 0;
            int eEnd = e.getHourEnd() != null ? e.getHourEnd() : 0;
            if (eStart >= eEnd) continue;
            // [eStart, eEnd) ∩ [cStart, cEnd) ≠ ∅
            if (eStart < cEnd && cStart < eEnd) {
                throw new RuntimeException("时段与已有任务「" + e.getName()
                    + "」(id=" + e.getId() + ", "
                    + eStart + "-" + eEnd + ")重合，且触发间隔相同(" + cInt + "秒)。"
                    + "同秒会双重下发，请改间隔或调整时段。");
            }
        }
    }

    // ==================== 计数器诊断 ====================

    /**
     * 获取所有定时任务计数器状态（供管理端查看），包含任务名称和进度
     */
    public Map<String, Object> getTaskCounterStatus() {
        Set<String> keys = redisTemplate.keys(BURST_TASK_COUNTER_PREFIX + "*");
        List<Map<String, Object>> counters = new ArrayList<>();
        int total = 0;

        if (keys != null && !keys.isEmpty()) {
            total = keys.size();
            for (String key : keys) {
                String value = redisTemplate.opsForValue().get(key);
                Long ttl = redisTemplate.getExpire(key);
                // key 格式: burst:task_counter:{id}:{date}
                String suffix = key.substring(BURST_TASK_COUNTER_PREFIX.length());
                int count = value != null ? Integer.parseInt(value) : 0;

                Map<String, Object> item = new HashMap<>();
                item.put("key", suffix);
                item.put("count", count);
                item.put("ttl", ttl != null ? ttl : -1);

                // 从 key 中提取 schedule ID，查对应任务信息
                try {
                    String[] parts = suffix.split(":");
                    if (parts.length >= 1) {
                        Long scheduleId = Long.parseLong(parts[0]);
                        Optional<BurstSchedule> opt = burstScheduleRepository.findById(scheduleId);
                        if (opt.isPresent()) {
                            BurstSchedule s = opt.get();
                            item.put("name", s.getName());
                            item.put("taskType", s.getTaskType());
                            item.put("burstCount", s.getBurstCount());
                            item.put("hourStart", s.getHourStart());
                            item.put("hourEnd", s.getHourEnd());
                            item.put("processName", s.getProcessName());
                            item.put("enabled", s.getEnabled());
                            int burstCount = s.getBurstCount() != null ? s.getBurstCount() : 0;
                            int progress = burstCount > 0 ? Math.min(100, count * 100 / burstCount) : 0;
                            item.put("progress", progress);
                        } else {
                            item.put("name", "(已删除的任务)");
                            item.put("burstCount", 0);
                            item.put("progress", 0);
                        }
                    }
                } catch (NumberFormatException ignored) {
                    item.put("name", "(未知)");
                }

                counters.add(item);
            }
            counters.sort((a, b) -> ((String) a.get("key")).compareTo((String) b.get("key")));
        }

        Map<String, Object> result = new HashMap<>();
        result.put("total", total);
        result.put("counters", counters);
        return result;
    }

    /**
     * 清除所有定时任务计数器
     */
    public int resetAllTaskCounters() {
        Set<String> keys = redisTemplate.keys(BURST_TASK_COUNTER_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
            logger.info("🔄 管理员手动清除 {} 个定时任务计数器", keys.size());
            return keys.size();
        }
        return 0;
    }

    // ==================== 工具方法 ====================

    private String generateTaskId() {
        return "task_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                + "_" + (int) (Math.random() * 1000);
    }

    private int toInt(Object obj) {
        if (obj instanceof Integer) return (Integer) obj;
        if (obj instanceof Number) return ((Number) obj).intValue();
        if (obj instanceof String) return Integer.parseInt((String) obj);
        return 0;
    }

    private long toLong(Object obj) {
        if (obj instanceof Long) return (Long) obj;
        if (obj instanceof Number) return ((Number) obj).longValue();
        if (obj instanceof String) return Long.parseLong((String) obj);
        return 0L;
    }

    /**
     * 获取流量测试白名单设备列表（这些设备不会收到广播的 burst/shaper 指令）
     */
    private Set<String> getWhitelistDevices() {
        Set<String> whitelist = new java.util.HashSet<>();
        try {
            String raw = systemConfigService.get(BURST_WHITELIST_DEVICES, "");
            if (raw != null && !raw.isBlank()) {
                for (String id : raw.split("[,;\\s]+")) {
                    String trimmed = id.trim();
                    if (!trimmed.isEmpty()) whitelist.add(trimmed);
                }
            }
        } catch (Exception e) {
            logger.warn("读取流量白名单失败", e);
        }
        return whitelist;
    }

    // ==================== 辅助方法：解析用户所属代理（与用户管理页逻辑一致） ====================

    /**
     * 通过激活码或PC激活码关联查找用户所属代理名称
     * 逻辑与 AdminController.convertUserToMap() 完全一致：
     *   1. 先查 activationCodeId（iOS激活码）→ 取 agentUsername
     *   2. 再查 pcActivationCodeId（PC激活码）→ 取 agentUsername
     *   3. 都找不到代理 → 返回 "A"
     */
    private String resolveAgentName(User user) {
        try {
            Long codeAgentId = null;
            String codeAgentName = null;

            // 先看iOS激活码（与用户管理页一致，activationCodeId 优先）
            if (user.getActivationCodeId() != null) {
                Optional<ActivationCode> codeOpt = activationCodeRepository.findById(user.getActivationCodeId());
                if (codeOpt.isPresent()) {
                    codeAgentId = codeOpt.get().getAgentId();
                    codeAgentName = codeOpt.get().getAgentUsername();
                }
            } else if (user.getPcActivationCodeId() != null) {
                // 再看PC端激活码
                Optional<PcActivationCode> pcCodeOpt = pcActivationCodeRepository.findById(user.getPcActivationCodeId());
                if (pcCodeOpt.isPresent()) {
                    codeAgentId = pcCodeOpt.get().getAgentId();
                    codeAgentName = pcCodeOpt.get().getAgentUsername();
                }
            }

            // 没有代理时默认 "A"（与用户管理页一致）
            if (codeAgentId == null) {
                return "A";
            }
            return codeAgentName != null ? codeAgentName : "A";
        } catch (Exception e) {
            logger.debug("解析用户代理失败: userId={}", user.getId(), e);
        }
        return "A";
    }

    // ==================== 查询PC绑定的iOS设备 ====================

    /**
     * 根据pcDeviceId查询绑定的iOS设备列表
     * 
     * @param pcDeviceId PC端设备号
     * @return iOS设备列表（包含账号、昵称、在线状态、激活等级等）
     */
    public List<Map<String, Object>> getBoundIosDevices(String pcDeviceId) {
        List<Map<String, Object>> result = new ArrayList<>();
        try {
            // 1. 通过pcDeviceId找到控制端用户
            List<User> controlUsers = userRepository.findByLastPcDeviceId(pcDeviceId);
            if (controlUsers.isEmpty()) {
                return result;
            }

            for (User controlUser : controlUsers) {
                // 2. 查找该控制端用户的所有ACTIVE绑定
                List<DeviceBinding> bindings = deviceBindingRepository.findByControlUserIdAndStatus(
                        controlUser.getId(), "ACTIVE");

                for (DeviceBinding binding : bindings) {
                    Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
                    if (deviceUserOpt.isPresent()) {
                        User iosUser = deviceUserOpt.get();
                        Map<String, Object> iosInfo = new HashMap<>();
                        iosInfo.put("bindingId", binding.getId());
                        iosInfo.put("username", iosUser.getUsername());
                        iosInfo.put("nickname", iosUser.getNickname());
                        iosInfo.put("deviceId", iosUser.getDeviceId());

                        // 激活信息
                        iosInfo.put("activated", iosUser.isActivationValid());
                        iosInfo.put("activationLevel", iosUser.getActivationLevel());
                        iosInfo.put("activationLevelName", iosUser.getActivationLevelName());
                        iosInfo.put("activationExpireAt", iosUser.getActivationExpireAt());
                        iosInfo.put("membershipType",
                                iosUser.getMembershipType() != null ? iosUser.getMembershipType().getDescription() : "");

                        // 在线状态（⭐ 2026-07-19：改用 DeviceStateService，核对当前上报账号名是不是这个账号，
                        //   避免同一台设备被"设备覆盖"换绑给别的账号后，旧账号被误判成"在线"；
                        //   原来的写法 onlineVal != null 也不严谨——只要 key 存在就算在线，没管值是不是 "1"）
                        boolean online = false;
                        try {
                            online = deviceStateService.isDeviceOnlineForUser(iosUser.getDeviceId(), iosUser.getUsername());
                        } catch (Exception ignored) {}
                        iosInfo.put("online", online);

                        // 绑定备注
                        iosInfo.put("remark", binding.getRemark());
                        iosInfo.put("bindTime", binding.getBindCompleteTime());

                        // iOS用户所属代理（与用户管理页逻辑一致）
                        iosInfo.put("agentName", resolveAgentName(iosUser));

                        // 所属控制端账号
                        iosInfo.put("controlUsername", controlUser.getUsername());

                        result.add(iosInfo);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("查询PC绑定iOS设备失败: pcDeviceId={}", pcDeviceId, e);
        }
        return result;
    }
}
