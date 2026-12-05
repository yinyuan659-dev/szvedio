package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Message;
import com.example.aidevicecontrol.service.MessageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 用户留言接口（iOS端调用）
 */
@RestController
@RequestMapping("/api/message")
public class MessageController {
    
    @Autowired
    private MessageService messageService;

    @Autowired
    private com.example.aidevicecontrol.service.UserService userService;

    /** userId 一律取 JWT 本人，请求里传的 userId 不用（原来能冒充别人留言、看别人的留言和回复） */
    private Long currentUserId() {
        org.springframework.security.core.Authentication a =
                org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (a == null || a instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            throw new RuntimeException("请先登录");
        }
        return userService.findByUsername(a.getName())
                .map(com.example.aidevicecontrol.entity.User::getId)
                .orElseThrow(() -> new RuntimeException("请先登录"));
    }
    
    /**
     * 获取留言配置（字数限制等）
     * GET /api/message/config
     */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("maxLength", messageService.getMessageMaxLength());
        return ResponseEntity.ok(Map.of("success", true, "data", config));
    }
    
    /**
     * 提交留言
     * POST /api/message/submit
     * Body: { "userId": 1, "content": "留言内容" }
     */
    @PostMapping("/submit")
    public ResponseEntity<?> submitMessage(@RequestBody Map<String, Object> request, HttpServletRequest httpRequest) {
        try {
            Long userId = currentUserId();
            String content = (String) request.get("content");
            String ipAddress = getClientIp(httpRequest);
            
            Message message = messageService.submitMessage(userId, content, ipAddress);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "留言提交成功");
            result.put("data", Map.of(
                    "id", message.getId(),
                    "status", message.getStatus(),
                    "statusName", message.getStatusName(),
                    "createdAt", message.getCreatedAt().toString()
            ));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    
    /**
     * 获取用户的留言列表
     * GET /api/message/list?userId=1&page=0&size=10
     */
    @GetMapping("/list")
    public ResponseEntity<?> getUserMessages(
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        try {
            userId = currentUserId();
            Page<Message> messages = messageService.getUserMessages(userId, page, size);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("data", Map.of(
                    "content", messages.getContent().stream().map(this::convertMessage).toList(),
                    "totalElements", messages.getTotalElements(),
                    "totalPages", messages.getTotalPages(),
                    "currentPage", messages.getNumber()
            ));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    
    /**
     * 获取单条留言详情
     * GET /api/message/detail?id=1
     */
    @GetMapping("/detail")
    public ResponseEntity<?> getMessageDetail(@RequestParam Long id) {
        try {
            Message message = messageService.getMessageById(id);
            if (message == null || !currentUserId().equals(message.getUserId())) {
                throw new RuntimeException("留言不存在");
            }
            return ResponseEntity.ok(Map.of("success", true, "data", convertMessage(message)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    
    /**
     * §56.11 用户的未读回复（Android/iOS 登录后调用；有则弹框展示）
     * GET /api/message/unread-replies?userId=1
     */
    @GetMapping("/unread-replies")
    public ResponseEntity<?> getUnreadReplies(@RequestParam(required = false) Long userId) {
        try {
            userId = currentUserId();
            var replies = messageService.getUnreadReplies(userId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "total", replies.size(),
                    "data", replies
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    
    /**
     * §56.11 用户点"已读"：全部未读回复置已读，之后登录不再弹
     * POST /api/message/read  Body: { "userId": 1 }
     */
    @PostMapping("/read")
    public ResponseEntity<?> markRepliesRead(@RequestBody Map<String, Object> request) {
        try {
            Long userId = currentUserId();
            int count = messageService.markRepliesRead(userId);
            return ResponseEntity.ok(Map.of("success", true, "marked", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    
    private Map<String, Object> convertMessage(Message m) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", m.getId());
        map.put("content", m.getContent());
        map.put("status", m.getStatus());
        map.put("statusName", m.getStatusName());
        map.put("replyContent", m.getReplyContent());
        map.put("replyAdminName", m.getReplyAdminName());
        map.put("replyAt", m.getReplyAt() != null ? m.getReplyAt().toString() : null);
        map.put("createdAt", m.getCreatedAt().toString());
        // §56.11 全部回复（无限回复，时间正序）——老客户端忽略该字段，新客户端按对话流展示
        map.put("replies", messageService.getReplies(m.getId()).stream().map(r -> {
            Map<String, Object> rm = new HashMap<>();
            rm.put("id", r.getId());
            rm.put("content", r.getContent());
            rm.put("adminName", r.getAdminName());
            rm.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
            return rm;
        }).toList());
        return map;
    }
    
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
}
