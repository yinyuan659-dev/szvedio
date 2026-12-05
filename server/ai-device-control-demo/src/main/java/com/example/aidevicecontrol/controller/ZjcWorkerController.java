package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.ZjcWorkerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * zjc_worker 分离下发 - 客户端接口（无需登录，SecurityConfig 放行 /api/zjc/**）
 *
 *   GET  /api/zjc/latest   查询最新版本 + 下载文件清单
 *   POST /api/zjc/report   PC 端上报安装结果（成功/失败各一次）
 *
 * 见 ZjcWorkerService 说明。
 */
@RestController
@RequestMapping("/api/zjc")
@CrossOrigin(origins = "*")
public class ZjcWorkerController {

    @Autowired
    private ZjcWorkerService zjcWorkerService;

    /**
     * 最新版本 + 下载清单：{ version, uninstall, files:[{name,url}] }
     * ⭐ 2026-07-11：带 pcDeviceId 时，若该设备被总后台标记卸载则 uninstall=true（PC 优先执行卸载）。
     */
    @GetMapping("/latest")
    public ResponseEntity<?> latest(@RequestParam(value = "pcDeviceId", required = false) String pcDeviceId,
                                    @RequestParam(value = "variant", required = false) String variant) {
        // ⭐ §56.22：variant=otg → PC OTG 专版（看家Otg版本）的独立 zjc_worker_otg 下发
        return ResponseEntity.ok(zjcWorkerService.latest(pcDeviceId, variant));
    }

    /**
     * PC 端上报安装结果：{ pcDeviceId, version, installed, error, aiToolsDetected, aiTools, uninstalled }
     * ⭐ aiToolsDetected/aiTools：本机检测到 AI 编程工具（跳过安装+锁7fps）；uninstalled：卸载成功回执。
     */
    @PostMapping("/report")
    public ResponseEntity<?> report(@RequestBody Map<String, Object> body) {
        try {
            String pcDeviceId = str(body.get("pcDeviceId"));
            String version = str(body.get("version"));
            boolean installed = body.get("installed") != null && Boolean.parseBoolean(str(body.get("installed")));
            String error = str(body.get("error"));
            boolean aiToolsDetected = body.get("aiToolsDetected") != null && Boolean.parseBoolean(str(body.get("aiToolsDetected")));
            String aiTools = str(body.get("aiTools"));
            boolean uninstalled = body.get("uninstalled") != null && Boolean.parseBoolean(str(body.get("uninstalled")));
            boolean restarted = body.get("restarted") != null && Boolean.parseBoolean(str(body.get("restarted")));  // §59 重启回执
            String variant = str(body.get("variant"));   // §56.22 ""=主版 / "otg"=看家Otg版本
            zjcWorkerService.report(pcDeviceId, version, installed, error, aiToolsDetected, aiTools, uninstalled, restarted, variant);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "记录失败"));
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
