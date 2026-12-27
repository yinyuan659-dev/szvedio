package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.NodeLevel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 推流IP配置服务
 * 新逻辑：按节点容量分配，不再按运营商分配
 * - 后台添加SRS节点，设置最大推流人数
 * - 登录时自动分配未满的节点
 * - WebSocket断开时回收节点
 */
@Service
public class StreamIpConfigService {

    @Autowired
    private StreamIpConfigRepository streamIpConfigRepository;

    @Autowired
    private IpLocationService ipLocationService;
    
    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeviceStateService deviceStateService;

    @Autowired
    private NodeBandwidthService bandwidthService;

    // 默认推流IP（当数据库没有配置时使用）
    private static final String DEFAULT_STREAM_IP = "8.162.11.163";
    private static final int DEFAULT_STREAM_PORT = 1935;
    
    // ⭐ §101（2026-09-08）：节点"连接数"从 INCR/DECR 计数器改为派生值。
    //   旧实现 srs:node:connections:<id> 是一个纯计数器：登录 INCR、WS 断开 DECR，
    //   指定节点的账号每次登录都 +1、用户 key 24h 过期后断开不 -1、服务重启丢断开事件、
    //   负数钳 0 ……只涨不落，生产实测节点 4 显示 48 / 实际 3，节点 6 显示 23 / 实际 0。
    //   新实现：每个节点一个 Redis SET srs:node:users:<id>，成员是当前分到该节点的用户名。
    //   SADD 幂等（重复登录不会重复计），释放 SREM，连接数 = SCARD；定时/查看时按
    //   srs:user:node:<username> 是否仍存在做一次对账，把过期的成员剔掉，自愈。
    /** 旧计数器 key 前缀，仅用于启动时清理 */
    private static final String LEGACY_NODE_CONNECTIONS_KEY = "srs:node:connections:";
    /** 节点 → 用户名集合 */
    private static final String NODE_USERS_KEY = "srs:node:users:";
    // Redis Key前缀：记录用户分配的节点ID
    private static final String USER_NODE_KEY = "srs:user:node:";
    /** 用户分配记录有效期（小时）：每次登录/EXISTING 命中都刷新 */
    private static final long USER_NODE_TTL_HOURS = 24;
    private static final String LOG_TAG = "[NODE_CONN]";

    // ==================== 新逻辑：按容量分配节点 ====================
    
    /**
     * 为用户分配推流节点（新逻辑）
     * 1. 如果用户已有分配的节点，检查是否可用，可用则直接返回
     * 2. 否则查找所有启用的节点，选择一个未满的节点
     * 3. 记录用户分配的节点到Redis
     * 
     * @param username 用户名（用于记录分配关系）
     * @param assignedStreamIpId 用户指定的推流IP配置ID（可为null，后台手动指定时使用）
     * @return 推流服务器配置
     */
    public Map<String, Object> allocateNodeForUser(String username, Long assignedStreamIpId) {
        return allocateNodeForUser(username, assignedStreamIpId, NodeLevel.L1);
    }

    /**
     * @param level 账号该去的节点级别（{@link NodeLevel#of}）。后台指定节点不看级别；沿用 / 自动分配只认该级别的节点，
     *              组内按优先级取第一台「人数没满、带宽没到上限（{@link NodeBandwidthService}）」的。会员级别 1 / 2 互不借用
     *              （没有或全满都不去另一级）；人数没满、只是带宽都到上限时会员去占用最低的那台，人数全满走默认节点。
     *              原来就在的节点带宽到上限了，有别的空节点才换，没有就留在原来的。手动指定的节点只看人数，不看带宽。
     */
    public Map<String, Object> allocateNodeForUser(String username, Long assignedStreamIpId, int level) {
        Map<String, Object> result = new HashMap<>();
        List<StreamIpConfig> enabledNodes = streamIpConfigRepository.findByEnabledTrueOrderByPriorityAsc();
        List<StreamIpConfig> primary = levelGroup(enabledNodes, level);
        
        // 用户当前已持有的分配记录（可能为 null）
        Long existingNodeId = getUserNodeId(username);

        // 1. 如果用户有指定的节点（后台手动指定），优先使用
        if (assignedStreamIpId != null) {
            Optional<StreamIpConfig> configOpt = streamIpConfigRepository.findById(assignedStreamIpId);
            if (configOpt.isPresent() && configOpt.get().getEnabled()) {
                StreamIpConfig config = configOpt.get();
                int maxConnections = config.getMaxConnections() != null ? config.getMaxConnections() : 50;
                // ⭐ §101：已经分在这个指定节点上 → 只续期，不重复计数（旧代码这里每次登录都 INCR，是漂移主因）
                if (config.getId().equals(existingNodeId)) {
                    touchUserNode(username, config.getId());
                    int currentConnections = getCurrentConnections(config.getId());
                    System.out.println(LOG_TAG + " 用户 " + username + " 指定节点 " + config.getIpAddress()
                            + " 已持有，续期 (" + currentConnections + "/" + maxConnections + ", ASSIGNED-EXISTING)");
                    return buildNodeResult(config, "ASSIGNED", currentConnections, maxConnections);
                }
                int currentConnections = getCurrentConnections(config.getId());
                if (currentConnections < maxConnections) {
                    int after = allocateNode(username, config.getId(), existingNodeId, "ASSIGNED");
                    return buildNodeResult(config, "ASSIGNED", after, maxConnections);
                }
                System.out.println(LOG_TAG + " 用户 " + username + " 指定节点 " + config.getIpAddress()
                        + " 已满 (" + currentConnections + "/" + maxConnections + ")，转自动分配");
                // 指定的节点已满，继续尝试自动分配
            }
        }
        
        // 2. 检查用户是否已有分配的节点（之前登录分配的）
        StreamIpConfig existingOver = null;   // 原节点还能用，只是带宽到上限了
        if (existingNodeId != null) {
            Optional<StreamIpConfig> configOpt = streamIpConfigRepository.findById(existingNodeId);
            // 级别对得上才沿用：本级别组里的节点（账号级别变了 / 节点改了级别 → 重新分配）
            boolean levelOk = configOpt.isPresent() && containsNode(primary, existingNodeId);
            if (configOpt.isPresent() && configOpt.get().getEnabled() && !levelOk) {
                System.out.println(LOG_TAG + " 用户 " + username + " 原节点 " + configOpt.get().getIpAddress()
                        + " 是级别" + configOpt.get().getNodeLevel() + "，账号该走级别" + level + " → 重新分配");
            }
            if (configOpt.isPresent() && configOpt.get().getEnabled() && levelOk) {
                StreamIpConfig config = configOpt.get();
                if (!bandwidthService.of(config).over()) return keepExisting(username, config);
                existingOver = config;
            }
            // 原节点已禁用/删除：继续自动分配，allocateNode 会把用户从原节点集合里移掉
        }
        
        // 3. 自动分配：只在本级别组里找未满的节点
        StreamIpConfig leastBusy = null;     // 人数没满、只是带宽到上限的里面占用最低的
        double leastRatio = 0;
        for (StreamIpConfig node : primary) {
            int currentConnections = getCurrentConnections(node.getId());
            int maxConnections = node.getMaxConnections() != null ? node.getMaxConnections() : 50;
            
            if (currentConnections < maxConnections) {
                NodeBandwidthService.Usage bw = bandwidthService.of(node);
                if (bw.over()) {
                    System.out.println("↪️ [节点带宽] SRS " + username + " 跳过 " + node.getIpAddress() + "：" + bw.text());
                    if (leastBusy == null || bw.ratio() < leastRatio) {
                        leastBusy = node;
                        leastRatio = bw.ratio();
                    }
                    continue;
                }
                // 找到未满的节点，分配给用户
                String how = "AUTO-L" + level;
                int after = allocateNode(username, node.getId(), existingNodeId, how);
                System.out.println("🎯 用户 " + username + " 分配到节点: " + node.getIpAddress() + 
                        " (" + after + "/" + maxConnections + ", " + how + ")");
                return buildNodeResult(node, "AUTO", after, maxConnections);
            }
        }
        
        // 没有别的空节点：原来就在的那台继续用
        if (existingOver != null) return keepExisting(username, existingOver);

        // 4. 非会员节点没有 / 都满了：不借会员节点、也不给默认节点（会员节点 IP 不能给到试用账号），登录回「节点繁忙」；
        //    OTG 两组同样处理（用户「满了提示节点繁忙，不借别的节点」）
        if (level == NodeLevel.TRIAL || NodeLevel.isOtgGroup(level)) {
            String group = level == NodeLevel.TRIAL ? "非会员" : level == NodeLevel.OTG_MEMBER ? "OTG会员" : "OTG非会员";
            System.err.println("⚠️ [节点分组] " + group + "节点" + (primary.isEmpty() ? "一台都没有" : "全满") + "，用户 " + username + " 不分配");
            result.put("busy", true);
            result.put("matchType", level == NodeLevel.TRIAL ? "TRIAL_BUSY" : "OTG_BUSY");
            return result;
        }
        if (leastBusy != null) {
            int after = allocateNode(username, leastBusy.getId(), existingNodeId, "AUTO-L" + level + "-BWFULL");
            System.err.println("⚠️ [节点带宽] 级别" + level + " 的 SRS 节点带宽都到上限，用户 " + username + " 用占用最低的 " + leastBusy.getIpAddress());
            return buildNodeResult(leastBusy, "AUTO", after, leastBusy.getMaxConnections() != null ? leastBusy.getMaxConnections() : 50);
        }
        // 会员节点都满了，返回默认配置（但记录警告）
        System.err.println("⚠️ 所有SRS节点已满！用户 " + username + " 使用默认节点");
        result.put("streamIp", DEFAULT_STREAM_IP);
        result.put("streamPort", DEFAULT_STREAM_PORT);
        result.put("matchType", "DEFAULT_FULL");
        result.put("configId", null);
        result.put("remark", "所有节点已满，使用默认配置");
        result.put("currentConnections", 0);
        result.put("maxConnections", 0);
        return result;
    }
    
    /** 沿用原节点。⭐ §101：续期用户记录 + 保证在集合里（幂等），不重复计数 */
    private Map<String, Object> keepExisting(String username, StreamIpConfig config) {
        touchUserNode(username, config.getId());
        int currentConnections = getCurrentConnections(config.getId());
        int maxConnections = config.getMaxConnections() != null ? config.getMaxConnections() : 50;
        System.out.println(LOG_TAG + " 用户 " + username + " 沿用节点 " + config.getIpAddress()
                + " (" + currentConnections + "/" + maxConnections + ", EXISTING)");
        return buildNodeResult(config, "EXISTING", currentConnections, maxConnections);
    }

    /** 该组的启用节点（保持优先级顺序）；各组互不退回，某组一台都没有就是空。OTG 两组看 otg_group，其余看 node_level */
    static List<StreamIpConfig> levelGroup(List<StreamIpConfig> enabled, int level) {
        List<StreamIpConfig> group = new ArrayList<>();
        boolean otg = NodeLevel.isOtgGroup(level);
        for (StreamIpConfig n : enabled) {
            if (otg ? NodeLevel.hasOtg(n.getOtgGroup(), level) : NodeLevel.has(n.getNodeLevel(), level)) group.add(n);
        }
        return group;
    }

    private static boolean containsNode(List<StreamIpConfig> nodes, Long id) {
        for (StreamIpConfig n : nodes) if (n.getId().equals(id)) return true;
        return false;
    }

    /**
     * 构建节点返回结果
     */
    private Map<String, Object> buildNodeResult(StreamIpConfig config, String matchType, 
                                                 int currentConnections, int maxConnections) {
        Map<String, Object> result = new HashMap<>();
        result.put("streamIp", config.getIpAddress());
        result.put("streamPort", config.getPort());
        result.put("matchType", matchType);
        result.put("configId", config.getId());
        result.put("remark", config.getRemark());
        result.put("currentConnections", currentConnections);
        result.put("maxConnections", maxConnections);
        return result;
    }
    
    /** 读用户当前持有的节点 ID，没有/非法返回 null */
    private Long getUserNodeId(String username) {
        String v = redisTemplate.opsForValue().get(USER_NODE_KEY + username);
        if (v == null) return null;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 续期用户分配记录，并保证用户在节点集合里（SADD 幂等）。
     * 用于 EXISTING / ASSIGNED-EXISTING 命中：不改变计数，只防止 24h 过期后断开时找不到记录。
     */
    private void touchUserNode(String username, Long nodeId) {
        String userKey = USER_NODE_KEY + username;
        redisTemplate.opsForValue().set(userKey, String.valueOf(nodeId), USER_NODE_TTL_HOURS, TimeUnit.HOURS);
        redisTemplate.opsForSet().add(NODE_USERS_KEY + nodeId, username);
    }

    /**
     * 分配节点给用户：加入节点集合 + 记录用户节点关系。
     * 若用户之前在别的节点上，先从旧节点集合移除（换节点不会在旧节点留下幽灵）。
     * @return 分配后该节点的连接数（SCARD）
     */
    private int allocateNode(String username, Long nodeId, Long previousNodeId, String how) {
        if (previousNodeId != null && !previousNodeId.equals(nodeId)) {
            redisTemplate.opsForSet().remove(NODE_USERS_KEY + previousNodeId, username);
            System.out.println(LOG_TAG + " 用户 " + username + " 从节点 " + previousNodeId + " 迁到 " + nodeId
                    + "，旧节点剩余 " + getCurrentConnections(previousNodeId));
        }
        Long added = redisTemplate.opsForSet().add(NODE_USERS_KEY + nodeId, username);
        redisTemplate.opsForValue().set(USER_NODE_KEY + username, String.valueOf(nodeId), USER_NODE_TTL_HOURS, TimeUnit.HOURS);
        int after = getCurrentConnections(nodeId);
        System.out.println(LOG_TAG + " ALLOC user=" + username + " node=" + nodeId + " how=" + how
                + " newMember=" + (added != null && added > 0) + " count=" + after);
        return after;
    }
    
    /**
     * 释放用户的节点（WebSocket断开时调用）
     * @param username 用户名
     */
    public void releaseNodeForUser(String username) {
        String userKey = USER_NODE_KEY + username;
        Long nodeId = getUserNodeId(username);
        redisTemplate.delete(userKey);

        if (nodeId != null) {
            Long removed = redisTemplate.opsForSet().remove(NODE_USERS_KEY + nodeId, username);
            int after = getCurrentConnections(nodeId);
            System.out.println("🔓 用户 " + username + " 释放节点: " + nodeId + "，当前连接数: " + after);
            System.out.println(LOG_TAG + " RELEASE user=" + username + " node=" + nodeId
                    + " removed=" + (removed != null && removed > 0) + " count=" + after);
        } else {
            // 用户记录已过期/不存在：兜底扫一遍所有节点集合，确保不留幽灵
            int swept = 0;
            for (StreamIpConfig node : streamIpConfigRepository.findAll()) {
                Long removed = redisTemplate.opsForSet().remove(NODE_USERS_KEY + node.getId(), username);
                if (removed != null && removed > 0) swept++;
            }
            // PC 账号断开也会走到这里（它们从不分配节点），只有真的扫到残留才打日志，免得刷屏
            if (swept > 0) {
                System.out.println(LOG_TAG + " RELEASE user=" + username + " node=none(记录已过期) sweptFromSets=" + swept);
            }
        }
    }
    
    /**
     * 获取节点当前连接数 = 分到该节点、尚未断开 WS 的账号数（SCARD）
     */
    public int getCurrentConnections(Long nodeId) {
        Long size = redisTemplate.opsForSet().size(NODE_USERS_KEY + nodeId);
        return size == null ? 0 : size.intValue();
    }

    /** 节点集合成员列表（对账/统计用） */
    private Set<String> getNodeUsers(Long nodeId) {
        Set<String> members = redisTemplate.opsForSet().members(NODE_USERS_KEY + nodeId);
        return members == null ? Collections.emptySet() : members;
    }

    /**
     * 对账：把集合里 srs:user:node:<username> 已经不存在（过期）或指向别的节点的成员剔除。
     * @return 被剔除的数量
     */
    public int reconcileNode(Long nodeId) {
        int removed = 0;
        for (String username : getNodeUsers(nodeId)) {
            Long held = getUserNodeId(username);
            String why = held == null ? "（用户记录已过期）"
                    : !held.equals(nodeId) ? "（实际在节点 " + held + "）" : idleReason(username);
            if (why != null) {
                redisTemplate.opsForSet().remove(NODE_USERS_KEY + nodeId, username);
                if (held != null && held.equals(nodeId)) {
                    redisTemplate.delete(USER_NODE_KEY + username);
                }
                removed++;
                System.out.println(LOG_TAG + " RECONCILE node=" + nodeId + " 剔除 " + username + why);
            }
        }
        return removed;
    }

    /** 登录分到节点后这么久设备都没有心跳（没连 WebSocket）就收回名额 */
    private static final long IDLE_RECLAIM_SECONDS = 600;

    /**
     * 名额该不该收回：账号没了 / 已封禁，或分到节点超过 10 分钟设备一直没心跳。
     * 名额原来只在 WebSocket 断开时释放——只登录拿地址、从不连 WebSocket 的（11-03 夜里攻击者批量登录）
     * 会占满 24 小时，封号也不释放。返回 null = 保留。
     */
    private String idleReason(String username) {
        Optional<User> u = userRepository.findByUsername(username);
        if (u.isEmpty()) {
            return "（账号不存在）";
        }
        if (u.get().isBanned()) {
            return "（已封禁）";
        }
        Long ttl = redisTemplate.getExpire(USER_NODE_KEY + username, java.util.concurrent.TimeUnit.SECONDS);
        if (ttl == null || ttl < 0) {
            return null;
        }
        long age = USER_NODE_TTL_HOURS * 3600 - ttl;
        String dev = u.get().getDeviceId();
        if (age < IDLE_RECLAIM_SECONDS
                || (dev != null && !dev.isBlank() && Boolean.TRUE.equals(redisTemplate.hasKey("device:online:" + dev.trim())))) {
            return null;
        }
        return "（分到节点 " + age / 60 + " 分钟设备没有心跳）";
    }

    /**
     * 节点上正在推流的账号数：集合成员 → users.device_id → device:online == 1 且上报账号一致
     */
    public int countStreamingUsers(Long nodeId) {
        int streaming = 0;
        for (String username : getNodeUsers(nodeId)) {
            Optional<User> u = userRepository.findByUsername(username);
            if (u.isEmpty()) continue;
            String deviceId = u.get().getDeviceId();
            if (deviceId == null || deviceId.isBlank()) continue;
            if (deviceStateService.isDeviceOnlineForUser(deviceId, username)) streaming++;
        }
        return streaming;
    }
    
    /**
     * 获取所有节点的连接状态（后台节点管理页）。
     * currentConnections = 已分配（登录中）账号数；streamingConnections = 其中正在推流的账号数。
     * 每次查看都先对账一次，页面上看到的即是自愈后的值。
     */
    public List<Map<String, Object>> getAllNodesStatus() {
        List<StreamIpConfig> allNodes = streamIpConfigRepository.findAllByOrderByCarrierTypeAscPriorityAsc();
        List<Map<String, Object>> out = new ArrayList<>();
        for (StreamIpConfig node : allNodes) {
            int removed = reconcileNode(node.getId());
            int current = getCurrentConnections(node.getId());
            int streaming = countStreamingUsers(node.getId());
            Map<String, Object> status = new HashMap<>();
            status.put("id", node.getId());
            status.put("ipAddress", node.getIpAddress());
            status.put("port", node.getPort());
            status.put("remark", node.getRemark());
            status.put("enabled", node.getEnabled());
            status.put("maxConnections", node.getMaxConnections());
            status.put("currentConnections", current);
            status.put("streamingConnections", streaming);
            status.put("carrierType", node.getCarrierType());
            status.put("priority", node.getPriority());
            status.put("nodeLevel", node.getNodeLevel());
            status.put("otgGroup", node.getOtgGroup());
            status.put("todesk", node.isTodesk());
            status.put("bandwidthMbps", node.getBandwidthMbps());
            status.put("bandwidthPct", node.getBandwidthPct());
            status.put("bw", bandwidthService.of(node).toMap());
            out.add(status);
            System.out.println(LOG_TAG + " STATUS node=" + node.getId() + " " + node.getIpAddress()
                    + " assigned=" + current + " streaming=" + streaming + " reconciled=" + removed);
        }
        return out;
    }

    /**
     * 启动时：从 srs:user:node:* 重建各节点集合，并删除旧计数器 key。
     * 部署后第一分钟页面上的数就是真实值，不用等用户重新登录。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void rebuildNodeUserSetsOnStartup() {
        try {
            Set<String> userKeys = redisTemplate.keys(USER_NODE_KEY + "*");
            Map<Long, Integer> perNode = new HashMap<>();
            if (userKeys != null) {
                for (String key : userKeys) {
                    String username = key.substring(USER_NODE_KEY.length());
                    Long nodeId = getUserNodeId(username);
                    if (nodeId == null) continue;
                    redisTemplate.opsForSet().add(NODE_USERS_KEY + nodeId, username);
                    perNode.merge(nodeId, 1, Integer::sum);
                }
            }
            for (StreamIpConfig node : streamIpConfigRepository.findAll()) {
                reconcileNode(node.getId());
            }
            Set<String> legacy = redisTemplate.keys(LEGACY_NODE_CONNECTIONS_KEY + "*");
            if (legacy != null && !legacy.isEmpty()) {
                for (String k : legacy) {
                    System.out.println(LOG_TAG + " 删除旧计数器 " + k + " = " + redisTemplate.opsForValue().get(k));
                }
                redisTemplate.delete(legacy);
            }
            System.out.println(LOG_TAG + " STARTUP 重建节点集合完成: userKeys="
                    + (userKeys == null ? 0 : userKeys.size()) + " perNode=" + perNode
                    + " legacyDeleted=" + (legacy == null ? 0 : legacy.size()));
        } catch (Exception e) {
            System.err.println(LOG_TAG + " STARTUP 重建节点集合失败: " + e.getMessage());
        }
    }

    /**
     * 每 10 分钟对账并打一行汇总日志，便于事后核对：
     *   [NODE_CONN] AUDIT node=4 39.97.46.221 assigned=3 streaming=2 reconciled=0
     */
    @Scheduled(fixedDelay = 10 * 60 * 1000, initialDelay = 60 * 1000)
    public void auditNodeConnections() {
        try {
            for (StreamIpConfig node : streamIpConfigRepository.findAll()) {
                int removed = reconcileNode(node.getId());
                int current = getCurrentConnections(node.getId());
                int streaming = countStreamingUsers(node.getId());
                System.out.println(LOG_TAG + " AUDIT node=" + node.getId() + " " + node.getIpAddress()
                        + " assigned=" + current + " streaming=" + streaming + " reconciled=" + removed
                        + " users=" + getNodeUsers(node.getId()));
            }
        } catch (Exception e) {
            System.err.println(LOG_TAG + " AUDIT 失败: " + e.getMessage());
        }
    }
    
    // ==================== 兼容旧接口（保留但标记为废弃） ====================
    
    /**
     * @deprecated 请使用 allocateNodeForUser 方法
     */
    @Deprecated
    public Map<String, Object> getStreamIpForUser(Long assignedStreamIpId, String clientIp) {
        return getStreamIpForUser(assignedStreamIpId, clientIp, null);
    }
    
    /**
     * @deprecated 请使用 allocateNodeForUser 方法
     */
    @Deprecated
    public Map<String, Object> getStreamIpForUser(Long assignedStreamIpId, String clientIp, String knownCarrier) {
        // 兼容旧逻辑：如果用户有指定的推流IP，优先使用
        if (assignedStreamIpId != null) {
            Optional<StreamIpConfig> configOpt = streamIpConfigRepository.findById(assignedStreamIpId);
            if (configOpt.isPresent() && configOpt.get().getEnabled()) {
                StreamIpConfig config = configOpt.get();
                Map<String, Object> result = new HashMap<>();
                result.put("streamIp", config.getIpAddress());
                result.put("streamPort", config.getPort());
                result.put("clientCarrier", "指定");
                result.put("matchType", "ASSIGNED");
                result.put("configId", config.getId());
                result.put("remark", config.getRemark());
                return result;
            }
        }
        
        // 按优先级返回第一个可用节点
        List<StreamIpConfig> configs = streamIpConfigRepository.findByEnabledTrueOrderByPriorityAsc();
        if (configs != null && !configs.isEmpty()) {
            StreamIpConfig matched = configs.get(0);
            Map<String, Object> result = new HashMap<>();
            result.put("streamIp", matched.getIpAddress());
            result.put("streamPort", matched.getPort());
            result.put("clientCarrier", knownCarrier);
            result.put("matchType", "AUTO");
            result.put("configId", matched.getId());
            result.put("remark", matched.getRemark());
            return result;
        }
        
        // 没有配置，使用默认IP
        Map<String, Object> result = new HashMap<>();
        result.put("streamIp", DEFAULT_STREAM_IP);
        result.put("streamPort", DEFAULT_STREAM_PORT);
        result.put("clientCarrier", knownCarrier);
        result.put("matchType", "DEFAULT");
        result.put("configId", null);
        result.put("remark", "默认配置");
        return result;
    }

    // ==================== 管理接口 ====================

    /**
     * 获取所有推流IP配置
     */
    public List<StreamIpConfig> getAllConfigs() {
        return streamIpConfigRepository.findAllByOrderByCarrierTypeAscPriorityAsc();
    }

    /**
     * 根据ID获取配置
     */
    public Optional<StreamIpConfig> getConfigById(Long id) {
        return streamIpConfigRepository.findById(id);
    }

    /**
     * 添加推流IP配置（支持设置最大连接数）
     */
    @Transactional
    public StreamIpConfig addConfig(String ipAddress, Integer port, String carrierType, 
                                     Integer priority, String remark, Integer maxConnections) {
        // 检查IP是否已存在
        Optional<StreamIpConfig> existing = streamIpConfigRepository.findByIpAddress(ipAddress);
        if (existing.isPresent()) {
            throw new RuntimeException("IP地址已存在: " + ipAddress);
        }

        StreamIpConfig config = new StreamIpConfig();
        config.setIpAddress(ipAddress);
        config.setPort(port != null ? port : 1935);
        config.setCarrierType(carrierType != null ? carrierType : StreamIpConfig.CARRIER_ALL);
        config.setPriority(priority != null ? priority : 100);
        config.setRemark(remark);
        config.setMaxConnections(maxConnections != null ? maxConnections : 50);
        config.setEnabled(true);

        return streamIpConfigRepository.save(config);
    }
    
    /**
     * 添加推流IP配置（旧接口兼容）
     */
    @Transactional
    public StreamIpConfig addConfig(String ipAddress, Integer port, String carrierType, 
                                     Integer priority, String remark) {
        return addConfig(ipAddress, port, carrierType, priority, remark, 50);
    }

    /**
     * 更新推流IP配置（支持设置最大连接数）
     */
    @Transactional
    public StreamIpConfig updateConfig(Long id, String ipAddress, Integer port, 
                                        String carrierType, Integer priority, 
                                        String remark, Boolean enabled, Integer maxConnections) {
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));

        if (ipAddress != null) {
            // 检查新IP是否与其他记录冲突
            Optional<StreamIpConfig> existing = streamIpConfigRepository.findByIpAddress(ipAddress);
            if (existing.isPresent() && !existing.get().getId().equals(id)) {
                throw new RuntimeException("IP地址已被其他配置使用: " + ipAddress);
            }
            config.setIpAddress(ipAddress);
        }
        if (port != null) config.setPort(port);
        if (carrierType != null) config.setCarrierType(carrierType);
        if (priority != null) config.setPriority(priority);
        if (remark != null) config.setRemark(remark);
        if (enabled != null) config.setEnabled(enabled);
        if (maxConnections != null) config.setMaxConnections(maxConnections);

        return streamIpConfigRepository.save(config);
    }
    
    /**
     * 更新推流IP配置（旧接口兼容）
     */
    @Transactional
    public StreamIpConfig updateConfig(Long id, String ipAddress, Integer port, 
                                        String carrierType, Integer priority, 
                                        String remark, Boolean enabled) {
        return updateConfig(id, ipAddress, port, carrierType, priority, remark, enabled, null);
    }

    /** 设置节点分组掩码（1 = 会员级别 1，2 = 会员级别 2，4 = 非会员，可相加） */
    @Transactional
    public StreamIpConfig setNodeLevel(Long id, int level) {
        if (level < NodeLevel.L1 || level > NodeLevel.ALL) throw new RuntimeException("分组至少选一个（1=会员级别1，2=会员级别2，4=非会员，可相加）");
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));
        config.setNodeLevel(level);
        return streamIpConfigRepository.save(config);
    }

    /** 设置 OTG 分组（1 = OTG 会员，2 = OTG 非会员，3 = 都在，0 = 不给 OTG） */
    @Transactional
    public StreamIpConfig setOtgGroup(Long id, int mask) {
        if (mask < 0 || mask > NodeLevel.OTG_BITS_ALL) throw new RuntimeException("OTG 分组只能是 0~3（1=OTG会员，2=OTG非会员）");
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));
        config.setOtgGroup(mask);
        return streamIpConfigRepository.save(config);
    }

    /** 设置最大带宽（Mbps，0 = 不填）和最高用到百分之几；null = 不改 */
    @Transactional
    public StreamIpConfig setBandwidth(Long id, Integer mbps, Integer pct) {
        if (mbps != null && (mbps < 0 || mbps > 100000)) throw new RuntimeException("最大带宽 0~100000 Mbps（0=不填）");
        if (pct != null && (pct < 1 || pct > 100)) throw new RuntimeException("带宽最高用到 1~100%");
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));
        if (mbps != null) config.setBandwidthMbps(mbps);
        if (pct != null) config.setBandwidthPct(pct);
        return streamIpConfigRepository.save(config);
    }

    /** 设置 ToDesk 分组（true = 给 PC 远程控制当打洞 / 中转节点） */
    @Transactional
    public StreamIpConfig setTodesk(Long id, boolean on) {
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));
        config.setTodesk(on);
        return streamIpConfigRepository.save(config);
    }

    /**
     * 删除推流IP配置
     */
    @Transactional
    public void deleteConfig(Long id) {
        if (!streamIpConfigRepository.existsById(id)) {
            throw new RuntimeException("配置不存在: " + id);
        }
        streamIpConfigRepository.deleteById(id);
    }

    /**
     * 启用/禁用配置
     */
    @Transactional
    public StreamIpConfig toggleEnabled(Long id, boolean enabled) {
        StreamIpConfig config = streamIpConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("配置不存在: " + id));
        config.setEnabled(enabled);
        return streamIpConfigRepository.save(config);
    }

    /**
     * 获取运营商类型列表（用于前端下拉选择）
     */
    public List<Map<String, String>> getCarrierTypes() {
        return List.of(
            Map.of("value", StreamIpConfig.CARRIER_ALL, "label", "全部/三网通用"),
            Map.of("value", StreamIpConfig.CARRIER_TELECOM, "label", "电信"),
            Map.of("value", StreamIpConfig.CARRIER_MOBILE, "label", "移动"),
            Map.of("value", StreamIpConfig.CARRIER_UNICOM, "label", "联通"),
            Map.of("value", StreamIpConfig.CARRIER_BROADCAST, "label", "广电"),
            Map.of("value", StreamIpConfig.CARRIER_OTHER, "label", "其他")
        );
    }
}

