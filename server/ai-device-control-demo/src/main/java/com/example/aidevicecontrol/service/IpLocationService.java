package com.example.aidevicecontrol.service;

import org.lionsoul.ip2region.xdb.Searcher;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IP 归属地查询服务（离线版）
 * 使用 ip2region 本地数据库，查询速度微秒级
 * 
 * 数据库格式：国家|区域|省份|城市|运营商
 * 示例：中国|0|四川省|成都市|电信
 */
@Service
public class IpLocationService {

    private Searcher searcher;
    
    // IP运营商缓存（IP -> 运营商名称）
    private final ConcurrentHashMap<String, String> carrierCache = new ConcurrentHashMap<>();
    // §104 整条归属地缓存（IP -> 国家/省/市/运营商），供总后台「查询归属地」用
    private final ConcurrentHashMap<String, Map<String, String>> infoCache = new ConcurrentHashMap<>();
    
    // 是否初始化成功
    private boolean initialized = false;

    @PostConstruct
    public void init() {
        try {
            String xdbPath = null;
            InputStream inputStream = null;
            
            // 优先从文件系统加载（Docker 部署时从 /app/ip2region.xdb 加载）
            Path fileSystemPath = Path.of("/app/ip2region.xdb");
            if (Files.exists(fileSystemPath)) {
                xdbPath = fileSystemPath.toString();
                System.out.println("📁 从文件系统加载 ip2region.xdb: " + xdbPath);
            } else {
                // 如果文件系统不存在，尝试从 classpath 加载（JAR 内部）
                inputStream = getClass().getClassLoader().getResourceAsStream("ip2region.xdb");
                if (inputStream != null) {
                    // 复制到临时文件（Searcher 需要文件路径）
                    Path tempFile = Files.createTempFile("ip2region", ".xdb");
                    Files.copy(inputStream, tempFile, StandardCopyOption.REPLACE_EXISTING);
                    inputStream.close();
                    xdbPath = tempFile.toString();
                    System.out.println("📦 从 classpath 加载 ip2region.xdb（临时文件）");
                }
            }
            
            if (xdbPath == null) {
                System.out.println("⚠️ ip2region.xdb 未找到，将使用默认运营商");
                System.out.println("   提示: 可以将 ip2region.xdb 放在 /app/ 目录或打包进 JAR");
                return;
            }
            
            // 使用全缓存模式（最快，内存占用约200MB）
            byte[] cBuff = Searcher.loadContentFromFile(xdbPath);
            searcher = Searcher.newWithBuffer(cBuff);
            
            initialized = true;
            System.out.println("✅ ip2region 离线IP库加载成功");
        } catch (Exception e) {
            System.out.println("❌ ip2region 初始化失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 查询 IP 归属地和运营商信息
     * 
     * @param ip IP 地址
     * @return 包含运营商信息的 Map
     */
    public Map<String, String> queryIpInfo(String ip) {
        Map<String, String> result = new HashMap<>();
        result.put("ip", ip);
        
        // IPv6 地址不支持 ip2region 查询，直接返回
        if (isIpv6(ip)) {
            result.put("isp", "IPv6");
            result.put("country", "");
            result.put("region", "");
            result.put("city", "");
            result.put("carrier", "未知");
            return result;
        }
        
        // 内网 IP 直接返回
        if (isPrivateIp(ip)) {
            result.put("isp", "内网IP");
            result.put("country", "局域网");
            result.put("region", "");
            result.put("city", "");
            result.put("carrier", "内网");
            return result;
        }
        
        // 先查缓存（§104 缓存整条归属地，不再只缓存运营商——否则第二次查同一 IP 拿不到省市）
        Map<String, String> cachedInfo = infoCache.get(ip);
        if (cachedInfo != null) {
            result.putAll(cachedInfo);
            return result;
        }
        
        // 离线查询
        if (!initialized || searcher == null) {
            result.put("isp", "未初始化");
            result.put("carrier", "未知");
            return result;
        }
        
        try {
            // 查询结果格式：国家|省份|城市|运营商（新版v4格式，只有4段）
            // 示例：中国|四川省|成都市|电信
            String region = searcher.search(ip);
            
            if (region != null && !region.isEmpty()) {
                String[] parts = region.split("\\|");
                
                // 新版格式：国家|省份|城市|运营商（4段）
                String country = parts.length > 0 ? parts[0] : "";
                String province = parts.length > 1 ? parts[1] : "";
                String city = parts.length > 2 ? parts[2] : "";
                String isp = parts.length > 3 ? parts[3] : "";
                
                result.put("country", "0".equals(country) ? "" : country);
                result.put("region", "0".equals(province) ? "" : province);
                result.put("city", "0".equals(city) ? "" : city);
                result.put("isp", "0".equals(isp) ? "未知" : isp);
                
                // 解析运营商
                String carrier = parseCarrier(isp);
                result.put("carrier", carrier);
                
                // 存入缓存（运营商 + 整条归属地）
                carrierCache.put(ip, carrier);
                if (infoCache.size() < 50000) infoCache.put(ip, new HashMap<>(result));
            } else {
                result.put("isp", "未知");
                result.put("carrier", "未知");
            }
        } catch (Exception e) {
            System.out.println("❌ IP查询异常: " + ip + " - " + e.getMessage());
            result.put("isp", "查询异常");
            result.put("carrier", "未知");
        }
        
        return result;
    }
    
    /**
     * 判断运营商（移动/联通/电信/其他）
     */
    private String parseCarrier(String isp) {
        if (isp == null || isp.isEmpty() || "0".equals(isp)) {
            return "其他";
        }
        
        String lower = isp.toLowerCase();
        
        if (lower.contains("移动") || lower.contains("mobile") || lower.contains("cmcc")) {
            return "移动";
        } else if (lower.contains("联通") || lower.contains("unicom") || lower.contains("chinaunicom")) {
            return "联通";
        } else if (lower.contains("电信") || lower.contains("telecom") || lower.contains("chinanet") || lower.contains("ctc")) {
            return "电信";
        } else if (lower.contains("广电") || lower.contains("broadcast")) {
            return "广电";
        } else if (lower.contains("铁通") || lower.contains("tietong")) {
            return "铁通";
        } else if (lower.contains("教育网") || lower.contains("cernet") || lower.contains("education")) {
            return "教育网";
        } else {
            return "其他";
        }
    }
    
    /**
     * 判断是否为 IPv6 地址（ip2region 不支持 IPv6）
     */
    private boolean isIpv6(String ip) {
        if (ip == null || ip.isEmpty()) return false;
        return ip.contains(":");
    }
    
    /**
     * 判断是否为内网 IP
     */
    private boolean isPrivateIp(String ip) {
        if (ip == null || ip.isEmpty()) return true;
        if ("127.0.0.1".equals(ip) || "localhost".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return true;
        }
        
        try {
            String[] parts = ip.split("\\.");
            if (parts.length != 4) return false;
            
            int first = Integer.parseInt(parts[0]);
            int second = Integer.parseInt(parts[1]);
            
            // 10.x.x.x
            if (first == 10) return true;
            // 172.16.x.x - 172.31.x.x
            if (first == 172 && second >= 16 && second <= 31) return true;
            // 192.168.x.x
            if (first == 192 && second == 168) return true;
            
        } catch (Exception e) {
            return false;
        }
        
        return false;
    }
    
    /**
     * 快速获取运营商名称（带缓存）
     */
    public String getCarrier(String ip) {
        if (ip == null || ip.isEmpty()) {
            return "未知";
        }
        
        // IPv6不支持查询
        if (isIpv6(ip)) {
            return "未知";
        }
        
        // 内网IP直接返回
        if (isPrivateIp(ip)) {
            return "内网";
        }
        
        // 先查缓存
        String cachedCarrier = carrierCache.get(ip);
        if (cachedCarrier != null) {
            return cachedCarrier;
        }
        
        // 缓存未命中，离线查询
        Map<String, String> info = queryIpInfo(ip);
        return info.getOrDefault("carrier", "未知");
    }
    
    /**
     * 获取缓存大小（调试用）
     */
    public int getCacheSize() {
        return carrierCache.size();
    }
    
    /**
     * 清空缓存
     */
    public void clearCache() {
        carrierCache.clear();
        infoCache.clear();
    }
    
    /**
     * 是否初始化成功
     */
    public boolean isInitialized() {
        return initialized;
    }
}
