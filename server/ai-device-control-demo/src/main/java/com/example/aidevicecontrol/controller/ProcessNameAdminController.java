package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.ProcessName;
import com.example.aidevicecontrol.repository.ProcessNameRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 进程名称管理后台接口
 * 提供进程名称的增删查功能，PC端登录时会返回此列表
 */
@RestController
@RequestMapping("/api/admin/process-names")
@CrossOrigin(origins = "*")
public class ProcessNameAdminController {

    private static final Logger logger = LoggerFactory.getLogger(ProcessNameAdminController.class);

    @Autowired
    private ProcessNameRepository processNameRepository;

    /**
     * 获取所有进程名称列表
     * GET /api/admin/process-names
     */
    @GetMapping
    public ResponseEntity<?> getAll() {
        try {
            List<ProcessName> list = processNameRepository.findAllByOrderByCreatedAtDesc();
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            logger.error("获取进程名称列表失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 新增进程名称
     * POST /api/admin/process-names
     * Body: { "name": "chrome.exe", "remark": "谷歌浏览器" }
     */
    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, String> request) {
        try {
            String name = request.get("name");
            String remark = request.get("remark");

            if (name == null || name.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "进程名称不能为空"));
            }

            name = name.trim();

            // 去重检查
            if (processNameRepository.existsByName(name)) {
                return ResponseEntity.badRequest().body(Map.of("error", "进程名称已存在: " + name));
            }

            ProcessName processName = new ProcessName(name, remark != null ? remark.trim() : null);
            ProcessName saved = processNameRepository.save(processName);

            logger.info("新增进程名称: {}", name);
            return ResponseEntity.ok(saved);
        } catch (Exception e) {
            logger.error("新增进程名称失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 批量新增进程名称
     * POST /api/admin/process-names/batch
     * Body: { "names": ["chrome.exe", "notepad.exe"] }
     */
    @PostMapping("/batch")
    public ResponseEntity<?> batchCreate(@RequestBody Map<String, Object> request) {
        try {
            @SuppressWarnings("unchecked")
            List<String> names = (List<String>) request.get("names");
            if (names == null || names.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "进程名称列表不能为空"));
            }

            int addedCount = 0;
            int skippedCount = 0;
            for (String name : names) {
                if (name == null || name.trim().isEmpty()) continue;
                name = name.trim();
                if (!processNameRepository.existsByName(name)) {
                    processNameRepository.save(new ProcessName(name));
                    addedCount++;
                } else {
                    skippedCount++;
                }
            }

            logger.info("批量新增进程名称: 新增={}, 跳过(已存在)={}", addedCount, skippedCount);
            return ResponseEntity.ok(Map.of(
                    "message", "批量新增完成",
                    "addedCount", addedCount,
                    "skippedCount", skippedCount
            ));
        } catch (Exception e) {
            logger.error("批量新增进程名称失败", e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 修改进程名称（修改备注等）
     * PUT /api/admin/process-names/{id}
     * Body: { "name": "chrome.exe", "remark": "谷歌浏览器" }
     */
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody Map<String, String> request) {
        try {
            ProcessName processName = processNameRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("进程名称不存在: id=" + id));

            String name = request.get("name");
            if (name != null && !name.trim().isEmpty()) {
                final String trimmedName = name.trim();
                // 检查名称是否与其他记录重复
                processNameRepository.findByName(trimmedName).ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new RuntimeException("进程名称已存在: " + trimmedName);
                    }
                });
                processName.setName(trimmedName);
            }

            if (request.containsKey("remark")) {
                processName.setRemark(request.get("remark"));
            }

            ProcessName saved = processNameRepository.save(processName);
            logger.info("修改进程名称: id={}, name={}", id, saved.getName());
            return ResponseEntity.ok(saved);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            logger.error("修改进程名称失败: id={}", id, e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除进程名称
     * DELETE /api/admin/process-names/{id}
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        try {
            if (!processNameRepository.existsById(id)) {
                return ResponseEntity.badRequest().body(Map.of("error", "进程名称不存在: id=" + id));
            }
            processNameRepository.deleteById(id);
            logger.info("删除进程名称: id={}", id);
            return ResponseEntity.ok(Map.of("message", "删除成功", "id", id));
        } catch (Exception e) {
            logger.error("删除进程名称失败: id={}", id, e);
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
