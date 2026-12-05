package com.example.aidevicecontrol.test;

import org.lionsoul.ip2region.xdb.Searcher;

import java.io.File;

/**
 * ip2region 离线库测试
 */
public class Ip2RegionTest {
    
    public static void main(String[] args) {
        String xdbPath = "D:\\soft\\end\\wode\\ai-device-control-demo\\src\\main\\resources\\ip2region.xdb";
        String testIp = "171.221.166.172";
        
        System.out.println("========== ip2region 测试 ==========");
        System.out.println("数据库路径: " + xdbPath);
        System.out.println("测试IP: " + testIp);
        System.out.println();
        
        try {
            // 检查文件是否存在
            File xdbFile = new File(xdbPath);
            if (!xdbFile.exists()) {
                System.out.println("❌ 数据库文件不存在!");
                return;
            }
            System.out.println("✅ 数据库文件存在，大小: " + (xdbFile.length() / 1024 / 1024) + " MB");
            
            // 加载数据库（全缓存模式）
            long startLoad = System.currentTimeMillis();
            byte[] cBuff = Searcher.loadContentFromFile(xdbPath);
            Searcher searcher = Searcher.newWithBuffer(cBuff);
            long loadTime = System.currentTimeMillis() - startLoad;
            System.out.println("✅ 数据库加载成功，耗时: " + loadTime + " ms");
            System.out.println();
            
            // 查询IP
            System.out.println("========== 查询结果 ==========");
            long startSearch = System.nanoTime();
            String region = searcher.search(testIp);
            long searchTime = System.nanoTime() - startSearch;
            
            System.out.println("IP: " + testIp);
            System.out.println("原始结果: " + region);
            System.out.println("查询耗时: " + (searchTime / 1000.0) + " 微秒");
            System.out.println();
            
            // 解析结果（新版格式：国家|省份|城市|运营商，只有4段）
            if (region != null && !region.isEmpty()) {
                String[] parts = region.split("\\|");
                System.out.println("========== 解析结果 ==========");
                System.out.println("国家: " + (parts.length > 0 ? parts[0] : ""));
                System.out.println("省份: " + (parts.length > 1 ? parts[1] : ""));
                System.out.println("城市: " + (parts.length > 2 ? parts[2] : ""));
                System.out.println("运营商: " + (parts.length > 3 ? parts[3] : ""));
                
                // 判断三大运营商
                String isp = parts.length > 3 ? parts[3] : "";
                String carrier = parseCarrier(isp);
                System.out.println();
                System.out.println(">>> 识别运营商: " + carrier + " <<<");
            }
            
            searcher.close();
            
        } catch (Exception e) {
            System.out.println("❌ 查询失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    private static String parseCarrier(String isp) {
        if (isp == null || isp.isEmpty() || "0".equals(isp)) {
            return "其他";
        }
        
        String lower = isp.toLowerCase();
        
        if (lower.contains("移动") || lower.contains("mobile") || lower.contains("cmcc")) {
            return "移动";
        } else if (lower.contains("联通") || lower.contains("unicom")) {
            return "联通";
        } else if (lower.contains("电信") || lower.contains("telecom") || lower.contains("chinanet")) {
            return "电信";
        } else if (lower.contains("广电") || lower.contains("broadcast")) {
            return "广电";
        } else {
            return "其他";
        }
    }
}

