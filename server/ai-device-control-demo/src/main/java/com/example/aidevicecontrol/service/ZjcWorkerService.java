package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * zjc_worker 分离下发服务（第三十二章）
 *
 * zjc_worker（PC 流量整形子进程）已从 Phoenix 主工程分离，不再随主程序打包。
 * PC 端登录后调用 /api/zjc/latest 拿到最新版本+文件下载地址，与本机已装版本比对，
 * 缺失/过旧则下载安装，并回报安装结果到 /api/zjc/report（总后台可见各 PC 安装情况）。
 *
 * 约定：
 *   - 版本号存 system_config: zjc.worker.version（默认空 = 不下发）
 *   - 下载文件放 {uploadPath}/zjc/ 下（zjc_worker.exe / WinDivert.dll / WinDivert64.sys），
 *     通过静态资源 {urlPrefix}/zjc/{name} 提供下载（与截图同一套静态映射）
 *   - 安装状态存 {uploadPath}/zjcstatus/{pcDeviceId}.json（每台一份，覆盖写）
 */
@Service
public class ZjcWorkerService {

    /** zjc_worker 当前下发版本号（system_config key），空=不下发 */
    public static final String ZJC_WORKER_VERSION = "zjc.worker.version";

    /** 下载地址前缀（system_config key）。放热更 CDN 目录，用域名不暴露 IP。 */
    public static final String ZJC_WORKER_BASEURL = "zjc.worker.baseurl";

    /** ⭐ 2026-07-11：被标记「下次登录卸载」的 PC 设备号集合（CSV，system_config key） */
    public static final String ZJC_UNINSTALL_MARKS = "zjc.uninstall.marks";

    /** ⭐ §59 2026-08-12：被标记「下次登录重启服务」的 PC 设备号集合（CSV）。
     *  判定矩阵：worker 进程在跑但长期连不上后端（pc:online 一直不是 subprocess）→ 不卸载重装，
     *  下发 restart 让 PC 端 stop→start 服务清掉卡死的 WS 连接。成本远低于重装（不弹 UAC 下载）。 */
    public static final String ZJC_RESTART_MARKS = "zjc.restart.marks";

    /** ⭐ §56.7 2026-08-06 强制重装开关（"true"/"false"）。
     *  背景：2026-08-01 安装器改成「服务在跑且无本地版本号(老子进程)→ 永远跳过重装」，
     *  逃生口是服务器下发 forceReinstall=true——但后端一直没实现，导致老机器永远升不上新版。
     *  打开后：所有 PC 下次登录会无条件重装为当前下发版本（会弹一次 UAC）。
     *  ⚠️ 灰度推完记得关掉，否则每次登录都会重装一遍。 */
    public static final String ZJC_FORCE_REINSTALL = "zjc.worker.force.reinstall";

    /** ⭐ 2026-07-11：AI 白名单 PC 设备号集合（CSV）。命中=登录返回 aiWhitelisted=true → 走原来 fps 逻辑；
     *   不命中且本机装了 AI 编程工具 → fps 永远锁 30。 */
    public static final String AI_WHITELIST = "ai.whitelist";

    /** ⭐ §69 2026-08-17：自动加白名单的排除集合（CSV）。上报检测到 AI 工具会**自动**加入 AI 白名单；
     *   总后台手动「移出」过的设备进本集合，之后上报不再自动加回（手动「加入」时从本集合移除）。 */
    public static final String AI_WHITELIST_AUTOBLOCK = "ai.whitelist.autoblock";

    /** 下载地址前缀默认值：热更站独立子目录（把三个文件传到这里即可） */
    public static final String DEFAULT_BASEURL = "http://dl.jinfenghuang.vip/updatesoft/zjc";

    /** ⭐ §56.22 OTG 变体默认下载目录（zjc_worker_otg.exe 三件套传这里，用户自行上传） */
    public static final String DEFAULT_BASEURL_OTG = "http://dl.jinfenghuang.vip/updatesoft/zjcotg";

    /** 下载文件清单（顺序即下载顺序；exe 必须在内） */
    private static final String[] FILE_NAMES = {
            "zjc_worker.exe", "WinDivert.dll", "WinDivert64.sys"
    };

    /** ⭐ §56.22 OTG 变体文件清单：exe 名字独立（zjc_worker_otg.exe，服务名/安装目录同名区分） */
    private static final String[] FILE_NAMES_OTG = {
            "zjc_worker_otg.exe", "WinDivert.dll", "WinDivert64.sys"
    };

    // ==================== ⭐ §56.22 变体（""=主版 / "otg"=看家Otg版本）====================
    //   PC OTG 专版的整形子进程完全独立：版本号/下载目录/强制重装/卸载标记/安装状态目录
    //   全部带 .otg / _otg 后缀，与主版互不干扰。旧签名方法全部保留（=主版），存量调用零改动。

    /** 归一化变体："otg"（不区分大小写）→ "otg"，其余一律 ""（主版） */
    public static String normVariant(String variant) {
        return (variant != null && "otg".equalsIgnoreCase(variant.trim())) ? "otg" : "";
    }

    /** system_config key 加变体后缀（主版原样，otg 加 ".otg"） */
    private static String keyFor(String base, String variant) {
        return normVariant(variant).isEmpty() ? base : base + ".otg";
    }

    /** 安装状态目录（主版 zjcstatus，otg 变体 zjcstatus_otg） */
    private String statusDirName(String variant) {
        return normVariant(variant).isEmpty() ? "zjcstatus" : "zjcstatus_otg";
    }

    private String[] fileNamesFor(String variant) {
        return normVariant(variant).isEmpty() ? FILE_NAMES : FILE_NAMES_OTG;
    }

    private String defaultBaseUrlFor(String variant) {
        return normVariant(variant).isEmpty() ? DEFAULT_BASEURL : DEFAULT_BASEURL_OTG;
    }

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadPath;

    @Value("${file.upload.url-prefix:http://localhost/uploads}")
    private String urlPrefix;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.repository.UserRepository userRepository;

    @Autowired
    private com.example.aidevicecontrol.repository.DeviceBindingRepository deviceBindingRepository;

    /** 当前下发版本（总后台可配） */
    public String getVersion() { return getVersion(""); }

    public String getVersion(String variant) {
        return systemConfigService.get(keyFor(ZJC_WORKER_VERSION, variant), "");
    }

    public void setVersion(String version) { setVersion(version, ""); }

    public void setVersion(String version, String variant) {
        systemConfigService.set(keyFor(ZJC_WORKER_VERSION, variant), version == null ? "" : version.trim(),
                "zjc_worker" + (normVariant(variant).isEmpty() ? "" : "(OTG变体)")
                + " 下发版本号：PC端据此判断是否需要重新下载安装流量整形服务");
    }

    /** 下载地址前缀（默认热更 CDN 目录 dl.jinfenghuang.vip/updatesoft/zjc；OTG 变体 /zjcotg） */
    public String getBaseUrl() { return getBaseUrl(""); }

    public String getBaseUrl(String variant) {
        String def = defaultBaseUrlFor(variant);
        String v = systemConfigService.get(keyFor(ZJC_WORKER_BASEURL, variant), def);
        return (v == null || v.isEmpty()) ? def : v;
    }

    public void setBaseUrl(String baseUrl) { setBaseUrl(baseUrl, ""); }

    public void setBaseUrl(String baseUrl, String variant) {
        systemConfigService.set(keyFor(ZJC_WORKER_BASEURL, variant),
                baseUrl == null ? defaultBaseUrlFor(variant) : baseUrl.trim(),
                "zjc_worker" + (normVariant(variant).isEmpty() ? "" : "(OTG变体)")
                + " 下载地址前缀：三个文件(exe/WinDivert.dll/WinDivert64.sys)所在的URL目录");
    }

    /** §56.7 强制重装开关（默认关）。开着时每台 PC 每次登录都会重装，推完新版要关掉。 */
    public boolean isForceReinstall() { return isForceReinstall(""); }

    public boolean isForceReinstall(String variant) {
        return "true".equalsIgnoreCase(systemConfigService.get(keyFor(ZJC_FORCE_REINSTALL, variant), "false"));
    }

    public void setForceReinstall(boolean on) { setForceReinstall(on, ""); }

    public void setForceReinstall(boolean on, String variant) {
        systemConfigService.set(keyFor(ZJC_FORCE_REINSTALL, variant), on ? "true" : "false",
                "zjc_worker" + (normVariant(variant).isEmpty() ? "" : "(OTG变体)")
                + " 强制重装开关：true=所有PC下次登录无条件重装当前下发版本，推完记得关闭");
    }

    /**
     * 最新版本 + 下载清单。version 为空时返回空 files（PC 端据此跳过安装）。
     * 文件托管在外部 CDN（热更站），按 baseUrl + 文件名拼下载地址（不校验本地存在）。
     *
     * ⭐ 2026-07-11：带 pcDeviceId 时，若该设备被总后台标记卸载 → 返回 uninstall=true，
     *   PC 端下次登录据此执行 zjc_worker --uninstall（优先级高于安装）。
     */
    public Map<String, Object> latest(String pcDeviceId) { return latest(pcDeviceId, ""); }

    /** ⭐ §56.22 变体版：OTG 的版本/下载目录/卸载标记/强制重装全部独立 */
    public Map<String, Object> latest(String pcDeviceId, String variant) {
        Map<String, Object> result = new LinkedHashMap<>();
        String version = getVersion(variant);
        result.put("version", version);
        result.put("variant", normVariant(variant));

        boolean uninstall = pcDeviceId != null && !pcDeviceId.isEmpty() && isUninstallMarked(pcDeviceId, variant);
        result.put("uninstall", uninstall);

        // §59 重启标志（卸载优先级更高；重启只对"服务在跑但长期没连上"的设备下发）
        boolean restart = !uninstall && pcDeviceId != null && !pcDeviceId.isEmpty()
                && isRestartMarked(pcDeviceId, variant);
        result.put("restart", restart);

        // §56.7 强制重装：PC 安装器早已支持读取此字段（installed && !forceReinstall 才跳过），
        //   之前后端从未下发 → 无版本号的老子进程永远不升级。现在由总后台开关控制。
        result.put("forceReinstall", isForceReinstall(variant));

        List<Map<String, String>> files = new ArrayList<>();
        if (!uninstall && version != null && !version.isEmpty()) {
            String base = getBaseUrl(variant);
            if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            for (String name : fileNamesFor(variant)) {
                Map<String, String> item = new LinkedHashMap<>();
                item.put("name", name);
                item.put("url", base + "/" + name);
                files.add(item);
            }
        }
        result.put("files", files);
        return result;
    }

    /** 兼容旧签名（无设备号） */
    public Map<String, Object> latest() {
        return latest(null, "");
    }

    // ==================== ⭐ AI 白名单（按 PC 设备号）====================
    //  命中=该 PC 走原来 fps 逻辑；不命中且本机装了 AI 编程工具 → fps 永远锁 30。

    private java.util.Set<String> csvToSet(String key) {
        String raw = systemConfigService.get(key, "");
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (!t.isEmpty()) set.add(t);
            }
        }
        return set;
    }

    public List<String> getAiWhitelist() {
        return new ArrayList<>(csvToSet(AI_WHITELIST));
    }

    public boolean isAiWhitelisted(String pcDeviceId) {
        if (pcDeviceId == null || pcDeviceId.isEmpty()) return false;
        return csvToSet(AI_WHITELIST).contains(pcDeviceId.trim());
    }

    public void addAiWhitelist(String pcDeviceId) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        java.util.Set<String> set = csvToSet(AI_WHITELIST);
        set.add(pcDeviceId.trim());
        systemConfigService.set(AI_WHITELIST, String.join(",", set), "AI 白名单 PC 设备号（命中则走原来 fps 逻辑，不因装了 AI 编程工具而锁 7fps）");
        // §69 手动/自动加入 → 解除"不自动加回"标记
        java.util.Set<String> block = csvToSet(AI_WHITELIST_AUTOBLOCK);
        if (block.remove(pcDeviceId.trim())) {
            systemConfigService.set(AI_WHITELIST_AUTOBLOCK, String.join(",", block), "§69 手动移出过 AI 白名单的设备（上报不再自动加回）");
        }
    }

    public void removeAiWhitelist(String pcDeviceId) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        java.util.Set<String> set = csvToSet(AI_WHITELIST);
        set.remove(pcDeviceId.trim());
        systemConfigService.set(AI_WHITELIST, String.join(",", set), "AI 白名单 PC 设备号（命中则走原来 fps 逻辑，不因装了 AI 编程工具而锁 7fps）");
        // §69 手动移出 → 记入排除集合，之后上报检测到 AI 工具不再自动加回
        java.util.Set<String> block = csvToSet(AI_WHITELIST_AUTOBLOCK);
        if (block.add(pcDeviceId.trim())) {
            systemConfigService.set(AI_WHITELIST_AUTOBLOCK, String.join(",", block), "§69 手动移出过 AI 白名单的设备（上报不再自动加回）");
        }
    }

    /** §69 是否被"不自动加回"标记（总后台手动移出过） */
    public boolean isAiWhitelistAutoBlocked(String pcDeviceId) {
        if (pcDeviceId == null || pcDeviceId.isEmpty()) return false;
        return csvToSet(AI_WHITELIST_AUTOBLOCK).contains(pcDeviceId.trim());
    }

    // ==================== ⭐ zjc_worker 卸载标记（§56.22 按变体独立）====================

    public boolean isUninstallMarked(String pcDeviceId) { return isUninstallMarked(pcDeviceId, ""); }

    public boolean isUninstallMarked(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.isEmpty()) return false;
        return csvToSet(keyFor(ZJC_UNINSTALL_MARKS, variant)).contains(pcDeviceId.trim());
    }

    public void markUninstall(String pcDeviceId) { markUninstall(pcDeviceId, ""); }

    public void markUninstall(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        String key = keyFor(ZJC_UNINSTALL_MARKS, variant);
        java.util.Set<String> set = csvToSet(key);
        set.add(pcDeviceId.trim());
        systemConfigService.set(key, String.join(",", set), "被标记下次登录卸载 zjc_worker 的 PC 设备号");
    }

    public void clearUninstallMark(String pcDeviceId) { clearUninstallMark(pcDeviceId, ""); }

    public void clearUninstallMark(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        String key = keyFor(ZJC_UNINSTALL_MARKS, variant);
        java.util.Set<String> set = csvToSet(key);
        set.remove(pcDeviceId.trim());
        systemConfigService.set(key, String.join(",", set), "被标记下次登录卸载 zjc_worker 的 PC 设备号");
    }

    // ==================== ⭐ §59 zjc_worker 重启标记（stop→start，不重装）====================

    public boolean isRestartMarked(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.isEmpty()) return false;
        return csvToSet(keyFor(ZJC_RESTART_MARKS, variant)).contains(pcDeviceId.trim());
    }

    public void markRestart(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        String key = keyFor(ZJC_RESTART_MARKS, variant);
        java.util.Set<String> set = csvToSet(key);
        set.add(pcDeviceId.trim());
        systemConfigService.set(key, String.join(",", set), "§59 被标记下次登录重启 zjc_worker 服务的 PC 设备号（跑着但长期没连上→重启不重装）");
    }

    public void clearRestartMark(String pcDeviceId, String variant) {
        if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) return;
        String key = keyFor(ZJC_RESTART_MARKS, variant);
        java.util.Set<String> set = csvToSet(key);
        set.remove(pcDeviceId.trim());
        systemConfigService.set(key, String.join(",", set), "§59 被标记下次登录重启 zjc_worker 服务的 PC 设备号（跑着但长期没连上→重启不重装）");
    }

    /** 一键卸载：把所有已上报过状态的 PC 设备号全部标记卸载。返回标记的设备数。 */
    public int markUninstallAll() throws IOException { return markUninstallAll(""); }

    public int markUninstallAll(String variant) throws IOException {
        String key = keyFor(ZJC_UNINSTALL_MARKS, variant);
        java.util.Set<String> set = csvToSet(key);
        int before = set.size();
        Path dir = Paths.get(uploadPath, statusDirName(variant));
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                for (Path f : s.filter(p -> p.toString().endsWith(".json")).toList()) {
                    String name = f.getFileName().toString();
                    String id = name.substring(0, name.length() - ".json".length());
                    if (!id.isEmpty()) set.add(id);
                }
            }
        }
        systemConfigService.set(key, String.join(",", set), "被标记下次登录卸载 zjc_worker 的 PC 设备号");
        return set.size() - before;
    }

    /** 记录某台 PC 的安装状态（覆盖写 {uploadPath}/zjcstatus/{pcDeviceId}.json） */
    public void report(String pcDeviceId, String version, boolean installed, String error) throws IOException {
        report(pcDeviceId, version, installed, error, false, "", false, "");
    }

    /**
     * ⭐ 2026-07-11 扩展上报：含「本机是否检测到 AI 编程工具 + 命中的工具名 + 是否已卸载」。
     *   - aiToolsDetected=true 表示该 PC 装了 Cursor/VSCode/Codex 等 → 已跳过 zjc 安装、且该机 fps 锁 30。
     *   - uninstalled=true 表示 PC 执行了 --uninstall 成功 → 清除该设备的卸载标记（幂等，避免每次登录重复卸载）。
     */
    public void report(String pcDeviceId, String version, boolean installed, String error,
                       boolean aiToolsDetected, String aiTools, boolean uninstalled) throws IOException {
        report(pcDeviceId, version, installed, error, aiToolsDetected, aiTools, uninstalled, "");
    }

    /** ⭐ §56.22 变体版：OTG 安装状态写独立目录 zjcstatus_otg，总后台分开看 */
    public void report(String pcDeviceId, String version, boolean installed, String error,
                       boolean aiToolsDetected, String aiTools, boolean uninstalled, String variant) throws IOException {
        report(pcDeviceId, version, installed, error, aiToolsDetected, aiTools, uninstalled, false, variant);
    }

    /** ⭐ §59 再扩展：restarted=true 表示 PC 端执行了服务重启（stop→start）成功 → 清除重启标记（幂等） */
    public void report(String pcDeviceId, String version, boolean installed, String error,
                       boolean aiToolsDetected, String aiTools, boolean uninstalled,
                       boolean restarted, String variant) throws IOException {
        String safeId = sanitize(pcDeviceId);
        if (safeId.isEmpty()) {
            throw new IllegalArgumentException("pcDeviceId 为空");
        }
        // §69 上报检测到 AI 工具 → 自动加入 AI 白名单（zjc 本来就按 pcDeviceId 逐台下发，直接按设备号加）。
        //   总后台手动移出过的设备不自动加回（autoblock 集合）。要在拼 JSON 前做，让 aiWhitelisted 字段即时生效。
        if (aiToolsDetected && !isAiWhitelisted(pcDeviceId) && !isAiWhitelistAutoBlocked(pcDeviceId)) {
            addAiWhitelist(pcDeviceId);
            System.out.println("[zjc] §69 检测到AI工具，自动加入AI白名单: pcDeviceId=" + pcDeviceId + ", aiTools=" + aiTools);
        }
        Path dir = Paths.get(uploadPath, statusDirName(variant));
        Files.createDirectories(dir);
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        // 简单 JSON（避免额外依赖；字段值做转义）
        String json = "{"
                + "\"pcDeviceId\":\"" + esc(pcDeviceId) + "\","
                + "\"version\":\"" + esc(version) + "\","
                + "\"installed\":" + installed + ","
                + "\"aiToolsDetected\":" + aiToolsDetected + ","
                + "\"aiTools\":\"" + esc(aiTools) + "\","
                + "\"uninstalled\":" + uninstalled + ","
                + "\"restarted\":" + restarted + ","
                + "\"aiWhitelisted\":" + isAiWhitelisted(pcDeviceId) + ","
                + "\"error\":\"" + esc(error) + "\","
                + "\"reportedAt\":\"" + ts + "\"}";
        Files.write(dir.resolve(safeId + ".json"), json.getBytes(StandardCharsets.UTF_8));

        // 卸载成功 → 清除卸载标记（否则每次登录都会再卸一遍）
        if (uninstalled) {
            clearUninstallMark(pcDeviceId, variant);
        }
        // §59 重启成功 → 清除重启标记（否则每次登录都会再重启一遍）
        if (restarted) {
            clearRestartMark(pcDeviceId, variant);
        }
    }

    /**
     * 列出所有 PC 的安装状态（总后台展示）。
     * ⭐ 2026-07-20：每条附带 pcAccounts（该设备号关联的 PC 账号，users.lastPcDeviceId 反查）
     *   和 iosAccounts（这些 PC 账号绑定的 iOS 账号/昵称），供总后台按 PC 账号 / iOS 账号搜索。
     * ⭐ §80：再附带 remark（备注，与「网速测试」页同一份 User.remark），供本页显示+搜索。
     */
    public List<Map<String, Object>> listStatus() throws IOException { return listStatus(""); }

    public List<Map<String, Object>> listStatus(String variant) throws IOException {
        List<Map<String, Object>> result = new ArrayList<>();
        Path dir = Paths.get(uploadPath, statusDirName(variant));
        if (!Files.isDirectory(dir)) {
            return result;
        }
        List<String> deviceIds = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            for (Path f : s.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String content = Files.readString(f, StandardCharsets.UTF_8);
                String name = f.getFileName().toString();
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("file", name);
                item.put("raw", content);
                item.put("pcDeviceId", name.substring(0, name.length() - ".json".length()));
                result.add(item);
                deviceIds.add((String) item.get("pcDeviceId"));
            }
        }

        // 批量反查账号：pcDeviceId -> PC 账号列表 -> 各账号绑定的 iOS 账号(用户名+昵称)
        Map<String, String> pcAccountsMap = new LinkedHashMap<>();
        Map<String, String> iosAccountsMap = new LinkedHashMap<>();
        // ⭐ §80 备注：与「网速测试」页同一份数据（User.remark，多账号时最后一个非空为准），供本页显示+搜索
        Map<String, String> remarkMap = new LinkedHashMap<>();
        if (!deviceIds.isEmpty()) {
            try {
                List<com.example.aidevicecontrol.entity.User> users = userRepository.findByLastPcDeviceIdIn(deviceIds);
                for (com.example.aidevicecontrol.entity.User u : users) {
                    String devId = u.getLastPcDeviceId();
                    if (devId == null) continue;
                    pcAccountsMap.merge(devId, u.getUsername(), (a, b) -> a + ", " + b);
                    if (u.getRemark() != null && !u.getRemark().isEmpty()) {
                        remarkMap.put(devId, u.getRemark());
                    }
                    try {
                        StringBuilder ios = new StringBuilder();
                        for (com.example.aidevicecontrol.entity.DeviceBinding b
                                : deviceBindingRepository.findByControlUserIdAndStatus(u.getId(), "ACTIVE")) {
                            com.example.aidevicecontrol.entity.User iosUser =
                                    userRepository.findById(b.getDeviceUserId()).orElse(null);
                            if (iosUser == null) continue;
                            if (ios.length() > 0) ios.append(", ");
                            ios.append(iosUser.getUsername() == null ? "" : iosUser.getUsername());
                            if (iosUser.getNickname() != null && !iosUser.getNickname().isEmpty()) {
                                ios.append("(").append(iosUser.getNickname()).append(")");
                            }
                        }
                        if (ios.length() > 0) {
                            iosAccountsMap.merge(devId, ios.toString(), (a, b) -> a + ", " + b);
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {
                // 账号反查失败不影响安装状态列表本身
            }
        }
        for (Map<String, Object> item : result) {
            String devId = (String) item.get("pcDeviceId");
            item.put("pcAccounts", pcAccountsMap.getOrDefault(devId, ""));
            item.put("iosAccounts", iosAccountsMap.getOrDefault(devId, ""));
            item.put("remark", remarkMap.getOrDefault(devId, ""));
        }
        return result;
    }

    /**
     * §69 供「网速测试」设备列表用：pcDeviceId → { aiToolsDetected, aiTools }。
     * 数据源 = 安装上报落盘的 zjcstatus/{id}.json（主版 + OTG 两个目录合并；同设备两边都有时
     * aiToolsDetected 取"或"、aiTools 取非空者）。PC 每次登录都会重新检测上报，数据是新鲜的。
     */
    public Map<String, Map<String, Object>> aiInfoByDevice() {
        Map<String, Map<String, Object>> map = new LinkedHashMap<>();
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        for (String dirName : new String[]{"zjcstatus", "zjcstatus_otg"}) {
            Path dir = Paths.get(uploadPath, dirName);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.list(dir)) {
                for (Path f : s.filter(p -> p.toString().endsWith(".json")).toList()) {
                    String name = f.getFileName().toString();
                    String id = name.substring(0, name.length() - ".json".length());
                    if (id.isEmpty()) continue;
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> parsed = om.readValue(
                                Files.readString(f, StandardCharsets.UTF_8), Map.class);
                        boolean detected = Boolean.TRUE.equals(parsed.get("aiToolsDetected"));
                        String tools = parsed.get("aiTools") == null ? "" : String.valueOf(parsed.get("aiTools"));
                        Map<String, Object> info = map.get(id);
                        if (info == null) {
                            info = new LinkedHashMap<>();
                            info.put("aiToolsDetected", detected);
                            info.put("aiTools", tools);
                            map.put(id, info);
                        } else {
                            if (detected) info.put("aiToolsDetected", true);
                            if (!tools.isEmpty() && String.valueOf(info.getOrDefault("aiTools", "")).isEmpty()) {
                                info.put("aiTools", tools);
                            }
                        }
                    } catch (Exception ignored) {}
                }
            } catch (IOException ignored) {}
        }
        return map;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        return s.replaceAll("[^a-zA-Z0-9_\\-.]", "").replace("..", "");
    }
}
