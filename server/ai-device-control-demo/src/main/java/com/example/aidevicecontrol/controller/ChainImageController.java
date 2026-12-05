package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LocalFileStorageService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

/**
 * Chain 图片上传接口
 * 按日期/设备号分文件夹存储
 */
@RestController
@RequestMapping("/api/chain")
@CrossOrigin(origins = "*")
public class ChainImageController {

    @Autowired
    private LocalFileStorageService fileStorageService;

    /**
     * 上传图片
     * POST /api/chain/upload
     * 
     * @param file 图片文件
     * @param deviceId 设备ID
     * @return 图片访问URL
     */
    @PostMapping("/upload")
    public ResponseEntity<?> uploadImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam("deviceId") String deviceId) {
        
        Map<String, Object> response = new HashMap<>();
        
        try {
            // 参数校验
            if (file == null || file.isEmpty()) {
                response.put("success", false);
                response.put("message", "文件不能为空");
                return ResponseEntity.badRequest().body(response);
            }
            
            if (deviceId == null || deviceId.trim().isEmpty()) {
                response.put("success", false);
                response.put("message", "设备ID不能为空");
                return ResponseEntity.badRequest().body(response);
            }

            // 上传文件
            String imageUrl = fileStorageService.uploadChainImage(file, deviceId.trim());

            response.put("success", true);
            response.put("message", "上传成功");
            response.put("data", Map.of(
                "url", imageUrl,
                "deviceId", deviceId.trim()
            ));
            
            return ResponseEntity.ok(response);

        } catch (IllegalArgumentException e) {
            response.put("success", false);
            response.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("message", "上传失败: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 批量上传图片
     * POST /api/chain/upload/batch
     * 
     * @param files 图片文件数组
     * @param deviceId 设备ID
     * @return 图片访问URL列表
     */
    @PostMapping("/upload/batch")
    public ResponseEntity<?> uploadImages(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam("deviceId") String deviceId) {
        
        Map<String, Object> response = new HashMap<>();
        
        try {
            // 参数校验
            if (files == null || files.length == 0) {
                response.put("success", false);
                response.put("message", "文件不能为空");
                return ResponseEntity.badRequest().body(response);
            }
            
            if (deviceId == null || deviceId.trim().isEmpty()) {
                response.put("success", false);
                response.put("message", "设备ID不能为空");
                return ResponseEntity.badRequest().body(response);
            }

            // 限制批量上传数量
            if (files.length > 10) {
                response.put("success", false);
                response.put("message", "单次最多上传10张图片");
                return ResponseEntity.badRequest().body(response);
            }

            // 上传文件
            java.util.List<String> urls = new java.util.ArrayList<>();
            java.util.List<String> errors = new java.util.ArrayList<>();
            
            for (int i = 0; i < files.length; i++) {
                try {
                    if (files[i] != null && !files[i].isEmpty()) {
                        String url = fileStorageService.uploadChainImage(files[i], deviceId.trim());
                        urls.add(url);
                    }
                } catch (Exception e) {
                    errors.add("文件" + (i + 1) + ": " + e.getMessage());
                }
            }

            response.put("success", true);
            response.put("message", "上传完成");
            response.put("data", Map.of(
                "urls", urls,
                "successCount", urls.size(),
                "failCount", errors.size(),
                "errors", errors,
                "deviceId", deviceId.trim()
            ));
            
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            response.put("success", false);
            response.put("message", "上传失败: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }
}
