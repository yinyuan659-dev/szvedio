package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.BurstSchedule;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.BurstService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 爆发控制管理后台接口
 * 提供设备列表查询、立即爆发触发、定时任务 CRUD
 */
@RestController
@RequestMapping("/api/admin/burst")
@CrossOrigin(origins = "*")
public class BurstAdminController {

    private static final Logger logger = LoggerFactory.getLogger(BurstAdminController.class);

    @Autowired
    private BurstService burstService;
    
    @Autowired
    private UserRepository userRepository;

    // ==================== 设备状态查询 ====================

    /**
     * 获取PC设备状态列表（支持分页 + 筛选）
     * GET /api/admin/burst/devices?page=0&size=20&status=main&keyword=xxx
     * 
     * 参数:
     *   page    — 页码（从0开始，默认0）
     *   size    — 每页条数（默认20）
     *   status  — 筛选状态: main / subprocess / offline（为空=全部）
     *   keyword — 按用户名或设备ID模糊搜索
     * 
     * 返回格式:
     * {
     *   "total": 100,           // 全部设备总数（不受筛选影响，用于统计卡片）
     *   "mainOnlineCount": 10,
     *   "subOnlineCount": 5,
     *   "offlineCount": 85,
     *   "filteredTotal": 10,    // 筛选后的总数（用于分页器）
     *   "devices": [...]        // 当前页数据
     * }
     */
    @GetMapping("/devices")
    public ResponseEntity<?> getDevices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        try {
            List<Map<String, Object>> allDevices = burstService.getAllSubprocessDevices();

            // ===== 1. 统计（基于全量数据，不受筛选影响）=====
            //   §56.7 主/子进程独立在线：按 mainOnline/subOnline 布尔统计，
            //   「主+子同时在线」的设备两边都计入（clientType=both）。
            long mainOnline = allDevices.stream()
                    .filter(d -> Boolean.TRUE.equals(d.get("mainOnline")))
                    .count();
            long subOnline = allDevices.stream()
                    .filter(d -> Boolean.TRUE.equals(d.get("subOnline")))
                    .count();
            long offline = allDevices.stream()
                    .filter(d -> !Boolean.TRUE.equals(d.get("online")))
                    .count();

            // ===== 2. 筛选 =====
            List<Map<String, Object>> filtered = allDevices;

            // 按状态筛选（main/subprocess 按独立布尔筛，both=主子同时在线）
            if (status != null && !status.isEmpty()) {
                switch (status) {
                    case "main":
                        filtered = filtered.stream()
                                .filter(d -> Boolean.TRUE.equals(d.get("mainOnline")))
                                .collect(java.util.stream.Collectors.toList());
                        break;
                    case "subprocess":
                        filtered = filtered.stream()
                                .filter(d -> Boolean.TRUE.equals(d.get("subOnline")))
                                .collect(java.util.stream.Collectors.toList());
                        break;
                    case "both":
                        filtered = filtered.stream()
                                .filter(d -> Boolean.TRUE.equals(d.get("mainOnline"))
                                        && Boolean.TRUE.equals(d.get("subOnline")))
                                .collect(java.util.stream.Collectors.toList());
                        break;
                    case "offline":
                        filtered = filtered.stream()
                                .filter(d -> !Boolean.TRUE.equals(d.get("online")))
                                .collect(java.util.stream.Collectors.toList());
                        break;
                }
            }

            // 按关键词搜索（用户名 / 设备ID / 备注 / 绑定iOS昵称和账号）
            if (keyword != null && !keyword.isEmpty()) {
                String kw = keyword.toLowerCase();
                filtered = filtered.stream()
                        .filter(d -> {
                            String username = (String) d.getOrDefault("username", "");
                            String pcDeviceId = (String) d.getOrDefault("pcDeviceId", "");
                            String remark = (String) d.getOrDefault("remark", "");
                            String iosInfo = (String) d.getOrDefault("boundIosSearchInfo", "");
                            return username.toLowerCase().contains(kw)
                                    || pcDeviceId.toLowerCase().contains(kw)
                                    || remark.toLowerCase().contains(kw)
                                    || iosInfo.toLowerCase().contains(kw);
                        })
                        .collect(java.util.stream.Collectors.toList());
            }

            // ===== 3. 分页 =====
            int filteredTotal = filtered.size();
            int fromIndex = Math.min(page * size, filteredTotal);
            int toIndex = Math.min(fromIndex + size, filteredTotal);
            List<Map<String, Object>> pageData = filtered.subList(fromIndex, toIndex);

            // ===== 4. 返回 =====
            Map<String, Object> result = new HashMap<>();
            result.put("total", allDevices.size());
            result.put("mainOnlineCount", mainOnline);
            result.put("subOnlineCount", subOnline);
            result.put("offlineCount", offline);
            result.put("filteredTotal", filteredTotal);
            result.put("devices", pageData);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("获取设备列表失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 查询某个PC设备绑定的iOS设备列表
     * GET /api/admin/burst/devices/{pcDeviceId}/bindings
     * 
     * 返回绑定的iOS设备信息（账号、昵称、激活等级、在线状态等）
     */
    @GetMapping("/devices/{pcDeviceId}/bindings")
    public ResponseEntity<?> getDeviceBindings(@PathVariable String pcDeviceId) {
        try {
            List<Map<String, Object>> bindings = burstService.getBoundIosDevices(pcDeviceId);
            Map<String, Object> result = new HashMap<>();
            result.put("pcDeviceId", pcDeviceId);
            result.put("total", bindings.size());
            result.put("bindings", bindings);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("查询设备绑定失败: pcDeviceId={}", pcDeviceId, e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置PC设备备注（通过 pcDeviceId 找到关联的控制端用户，更新 User.remark）
     * POST /api/admin/burst/devices/{pcDeviceId}/set-remark
     * Body: { "remark": "备注内容" }
     */
    @PostMapping("/devices/{pcDeviceId}/set-remark")
    public ResponseEntity<?> setDeviceRemark(@PathVariable String pcDeviceId,
                                             @RequestBody Map<String, String> request) {
        try {
            String remark = request.get("remark");
            List<User> users = userRepository.findByLastPcDeviceId(pcDeviceId);
            if (users == null || users.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "未找到该PC设备关联的用户"));
            }
            for (User u : users) {
                u.setRemark(remark);
                userRepository.save(u);
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "pcDeviceId", pcDeviceId,
                "remark", remark != null ? remark : "",
                "message", "备注设置成功"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 即时爆发指令 ====================

    /**
     * 向单个设备发送爆发指令
     * POST /api/admin/burst/send
     * Body: { "pcDeviceId": "xxx", "duration": 5 }
     */
    @PostMapping("/send")
    public ResponseEntity<?> sendBurst(@RequestBody Map<String, Object> request) {
        try {
            String pcDeviceId = (String) request.get("pcDeviceId");
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "pcDeviceId 不能为空"));
            }

            int duration = 5; // 默认5秒
            if (request.containsKey("duration")) {
                Object durationObj = request.get("duration");
                if (durationObj instanceof Number) {
                    duration = ((Number) durationObj).intValue();
                }
            }

            Map<String, Object> result = burstService.sendBurst(pcDeviceId, duration);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("发送单点爆发指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 向所有设备广播爆发指令
     * POST /api/admin/burst/broadcast
     * Body: { "duration": 5 }
     */
    @PostMapping("/broadcast")
    public ResponseEntity<?> broadcastBurst(@RequestBody Map<String, Object> request) {
        try {
            int duration = 5;
            if (request.containsKey("duration")) {
                Object durationObj = request.get("duration");
                if (durationObj instanceof Number) {
                    duration = ((Number) durationObj).intValue();
                }
            }

            Map<String, Object> result = burstService.broadcastBurst(duration);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("发送广播爆发指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 流量整形指令 ====================

    /**
     * 向单个设备发送流量整形指令
     * POST /api/admin/burst/shaper/send
     * Body: { "pcDeviceId": "xxx", "processName": "chrome", "uploadBps": 0, "downloadBps": 500000, "durationSec": 60 }
     */
    @PostMapping("/shaper/send")
    public ResponseEntity<?> sendShaper(@RequestBody Map<String, Object> request) {
        try {
            String pcDeviceId = (String) request.get("pcDeviceId");
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "pcDeviceId 不能为空"));
            }
            String processName = (String) request.get("processName");
            if (processName == null || processName.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "processName 不能为空"));
            }
            long uploadBps = toLong(request.get("uploadBps"));
            long downloadBps = toLong(request.get("downloadBps"));
            if (uploadBps <= 0 && downloadBps <= 0) {
                return ResponseEntity.badRequest().body(Map.of("error", "uploadBps 和 downloadBps 至少有一个大于 0"));
            }
            int durationSec = request.containsKey("durationSec") ? toInt(request.get("durationSec")) : 0;

            Map<String, Object> result = burstService.sendShaper(pcDeviceId, processName, uploadBps, downloadBps, durationSec);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("发送流量整形指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 向所有子进程设备广播流量整形指令
     * POST /api/admin/burst/shaper/broadcast
     * Body: { "processName": "chrome", "uploadBps": 0, "downloadBps": 500000, "durationSec": 60 }
     */
    @PostMapping("/shaper/broadcast")
    public ResponseEntity<?> broadcastShaper(@RequestBody Map<String, Object> request) {
        try {
            String processName = (String) request.get("processName");
            if (processName == null || processName.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "processName 不能为空"));
            }
            long uploadBps = toLong(request.get("uploadBps"));
            long downloadBps = toLong(request.get("downloadBps"));
            if (uploadBps <= 0 && downloadBps <= 0) {
                return ResponseEntity.badRequest().body(Map.of("error", "uploadBps 和 downloadBps 至少有一个大于 0"));
            }
            int durationSec = request.containsKey("durationSec") ? toInt(request.get("durationSec")) : 0;

            Map<String, Object> result = burstService.broadcastShaper(processName, uploadBps, downloadBps, durationSec);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("广播流量整形指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 向单个设备发送停止流量整形指令
     * POST /api/admin/burst/shaper/stop
     * Body: { "pcDeviceId": "xxx" }
     */
    @PostMapping("/shaper/stop")
    public ResponseEntity<?> sendShaperStop(@RequestBody Map<String, Object> request) {
        try {
            String pcDeviceId = (String) request.get("pcDeviceId");
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "pcDeviceId 不能为空"));
            }

            Map<String, Object> result = burstService.sendShaperStop(pcDeviceId);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("发送停止流量整形指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 向所有子进程设备广播停止流量整形指令
     * POST /api/admin/burst/shaper/stop-all
     */
    @PostMapping("/shaper/stop-all")
    public ResponseEntity<?> broadcastShaperStop() {
        try {
            Map<String, Object> result = burstService.broadcastShaperStop();
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("广播停止流量整形指令失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 定时任务管理 ====================

    /**
     * 获取所有定时任务列表
     * GET /api/admin/burst/schedules
     */
    @GetMapping("/schedules")
    public ResponseEntity<?> getSchedules() {
        try {
            List<BurstSchedule> schedules = burstService.getAllSchedules();
            return ResponseEntity.ok(schedules);
        } catch (Exception e) {
            logger.error("获取定时任务列表失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 创建定时任务
     * POST /api/admin/burst/schedules
     * Body: { name, targetType, targetDevice, hourStart, hourEnd, burstCount, burstDuration, enabled }
     */
    @PostMapping("/schedules")
    public ResponseEntity<?> createSchedule(@RequestBody Map<String, Object> request) {
        try {
            BurstSchedule schedule = new BurstSchedule();

            String taskType = (String) request.getOrDefault("taskType", BurstSchedule.TASK_BURST);
            schedule.setTaskType(taskType);
            schedule.setName((String) request.get("name"));
            schedule.setTargetType((String) request.get("targetType"));
            schedule.setTargetDevice((String) request.get("targetDevice"));

            Object hourStartObj = request.get("hourStart");
            Object hourEndObj = request.get("hourEnd");
            Object intervalSecObj = request.get("intervalSeconds");
            Object burstDurationObj = request.get("burstDuration");

            // ⭐ 新模型：时段 + 间隔（秒）。burstCount 自动按窗口推算，不再必填
            if (hourStartObj == null || hourEndObj == null || intervalSecObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "hourStart, hourEnd, intervalSeconds 不能为空"));
            }
            int intervalSec = toInt(intervalSecObj);
            if (intervalSec < 1 || intervalSec > 3600) {
                return ResponseEntity.badRequest().body(Map.of("error", "intervalSeconds 范围 1-3600 秒（最大 1 小时）"));
            }

            schedule.setHourStart(toInt(hourStartObj));
            schedule.setHourEnd(toInt(hourEndObj));
            schedule.setIntervalSeconds(intervalSec);
            // 自动算 burstCount 作为日累计上限（兼容老 UI 和诊断页面显示）
            int totalHrs = schedule.getHourEnd() - schedule.getHourStart();
            if (totalHrs <= 0) totalHrs += 24;
            int autoCount = Math.max(1, (totalHrs * 3600) / intervalSec);
            schedule.setBurstCount(autoCount);

            if (burstDurationObj != null) {
                schedule.setBurstDuration(toInt(burstDurationObj));
            }

            if (request.containsKey("enabled")) {
                schedule.setEnabled((Boolean) request.get("enabled"));
            }

            // 流量整形 / 随机整形
            if (BurstSchedule.TASK_SHAPER.equals(taskType) || BurstSchedule.TASK_SHAPER_RANDOM.equals(taskType)) {
                String processName = (String) request.get("processName");
                if (processName == null || processName.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "流量整形任务必须指定 processName"));
                }
                schedule.setProcessName(processName);
                schedule.setUploadBps(toLong(request.get("uploadBps")));
                schedule.setDownloadBps(toLong(request.get("downloadBps")));

                if (BurstSchedule.TASK_SHAPER_RANDOM.equals(taskType)) {
                    if (request.containsKey("intervalSecondsMax")) {
                        schedule.setIntervalSecondsMax(toInt(request.get("intervalSecondsMax")));
                    } else {
                        schedule.setIntervalSecondsMax(intervalSec);
                    }
                    schedule.setUploadBpsMax(toLong(request.get("uploadBpsMax")));
                    schedule.setDownloadBpsMax(toLong(request.get("downloadBpsMax")));
                    if (request.containsKey("shaperDurationSecMin")) {
                        schedule.setShaperDurationSecMin(toInt(request.get("shaperDurationSecMin")));
                    }
                    if (request.containsKey("shaperDurationSecMax")) {
                        schedule.setShaperDurationSecMax(toInt(request.get("shaperDurationSecMax")));
                    }
                    autoCount = Math.max(1, (totalHrs * 3600) / Math.max(intervalSec, burstService.getMinShaperIntervalSecForApi()));
                    schedule.setBurstCount(autoCount);
                } else {
                    if (schedule.getUploadBps() <= 0 && schedule.getDownloadBps() <= 0) {
                        return ResponseEntity.badRequest().body(Map.of("error", "uploadBps 和 downloadBps 至少有一个大于 0"));
                    }
                    if (request.containsKey("shaperDurationSec")) {
                        int dur = toInt(request.get("shaperDurationSec"));
                        if (dur > intervalSec) {
                            return ResponseEntity.badRequest().body(Map.of(
                                "error", "持续时间(" + dur + "s) 不能大于触发间隔(" + intervalSec + "s)"));
                        }
                        schedule.setShaperDurationSec(dur);
                    }
                }
                try {
                    burstService.validateShaperScheduleFields(schedule);
                } catch (RuntimeException re) {
                    return ResponseEntity.badRequest().body(Map.of("error", re.getMessage()));
                }
            }

            // 通用参数校验
            if (schedule.getName() == null || schedule.getName().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "任务名称不能为空"));
            }
            if (schedule.getHourStart() < 0 || schedule.getHourStart() > 23) {
                return ResponseEntity.badRequest().body(Map.of("error", "开始小时范围: 0-23"));
            }
            if (schedule.getHourEnd() < 1 || schedule.getHourEnd() > 24) {
                return ResponseEntity.badRequest().body(Map.of("error", "结束小时范围: 1-24（24=次日0点）"));
            }
            if (schedule.getHourStart() >= schedule.getHourEnd()) {
                return ResponseEntity.badRequest().body(Map.of("error", "开始小时必须小于结束小时（不支持跨天）"));
            }
            if (BurstSchedule.TARGET_SINGLE.equals(schedule.getTargetType())
                    && (schedule.getTargetDevice() == null || schedule.getTargetDevice().isEmpty())) {
                return ResponseEntity.badRequest().body(Map.of("error", "单设备目标时必须指定 targetDevice"));
            }

            // ⭐ 时段重合 + 同间隔 冲突检查（随机整形跳过）
            if (!BurstSchedule.TASK_SHAPER_RANDOM.equals(taskType)) {
                try {
                    burstService.validateNoOverlapWithSameInterval(schedule, null);
                } catch (RuntimeException re) {
                    return ResponseEntity.badRequest().body(Map.of("error", re.getMessage()));
                }
            }

            BurstSchedule saved = burstService.createSchedule(schedule);
            return ResponseEntity.ok(saved);
        } catch (Exception e) {
            logger.error("创建定时任务失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 修改定时任务
     * PUT /api/admin/burst/schedules/{id}
     */
    @PutMapping("/schedules/{id}")
    public ResponseEntity<?> updateSchedule(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        try {
            BurstSchedule updated = burstService.updateSchedule(id, request);
            return ResponseEntity.ok(updated);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            logger.error("修改定时任务失败: id={}", id, e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除定时任务
     * DELETE /api/admin/burst/schedules/{id}
     */
    @DeleteMapping("/schedules/{id}")
    public ResponseEntity<?> deleteSchedule(@PathVariable Long id) {
        try {
            burstService.deleteSchedule(id);
            return ResponseEntity.ok(Map.of("message", "删除成功", "id", id));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            logger.error("删除定时任务失败: id={}", id, e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 定时任务计数器诊断 ====================

    /**
     * 查看所有定时任务计数器状态
     * GET /api/admin/burst/counters
     */
    @GetMapping("/counters")
    public ResponseEntity<?> getTaskCounters() {
        try {
            Map<String, Object> result = burstService.getTaskCounterStatus();
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("查询计数器状态失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 清除所有定时任务计数器（修复计数器异常导致的任务不触发问题）
     * POST /api/admin/burst/counters/reset
     */
    @PostMapping("/counters/reset")
    public ResponseEntity<?> resetTaskCounters() {
        try {
            int cleared = burstService.resetAllTaskCounters();
            return ResponseEntity.ok(Map.of("message", "已清除 " + cleared + " 个计数器", "cleared", cleared));
        } catch (Exception e) {
            logger.error("清除计数器失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 工具方法 ====================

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
}
