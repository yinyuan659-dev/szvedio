package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Message;
import com.example.aidevicecontrol.entity.MessageReply;
import com.example.aidevicecontrol.entity.SystemConfig;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.entity.Admin;
import com.example.aidevicecontrol.repository.MessageRepository;
import com.example.aidevicecontrol.repository.MessageReplyRepository;
import com.example.aidevicecontrol.repository.SystemConfigRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.repository.AdminRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
public class MessageService {
    
    private static final Logger logger = LoggerFactory.getLogger(MessageService.class);
    
    // 默认留言字数限制
    private static final int DEFAULT_MESSAGE_MAX_LENGTH = 200;
    
    // 配置key
    public static final String CONFIG_MESSAGE_MAX_LENGTH = "message_max_length";
    
    @Autowired
    private MessageRepository messageRepository;
    
    @Autowired
    private MessageReplyRepository messageReplyRepository;
    
    @Autowired
    private SystemConfigRepository systemConfigRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private AdminRepository adminRepository;
    
    /**
     * 获取留言字数限制
     */
    public int getMessageMaxLength() {
        return systemConfigRepository.findByConfigKey(CONFIG_MESSAGE_MAX_LENGTH)
                .map(config -> {
                    try {
                        return Integer.parseInt(config.getConfigValue());
                    } catch (NumberFormatException e) {
                        return DEFAULT_MESSAGE_MAX_LENGTH;
                    }
                })
                .orElse(DEFAULT_MESSAGE_MAX_LENGTH);
    }
    
    /**
     * 设置留言字数限制
     */
    @Transactional
    public void setMessageMaxLength(int maxLength) {
        if (maxLength < 10 || maxLength > 1000) {
            throw new RuntimeException("字数限制必须在10-1000之间");
        }
        
        SystemConfig config = systemConfigRepository.findByConfigKey(CONFIG_MESSAGE_MAX_LENGTH)
                .orElse(new SystemConfig(CONFIG_MESSAGE_MAX_LENGTH, String.valueOf(DEFAULT_MESSAGE_MAX_LENGTH), "留言最大字数限制"));
        
        config.setConfigValue(String.valueOf(maxLength));
        systemConfigRepository.save(config);
        
        logger.info("留言字数限制已更新为: {}", maxLength);
    }
    
    /**
     * 用户提交留言
     */
    @Transactional
    public Message submitMessage(Long userId, String content, String ipAddress) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        // 检查字数限制
        int maxLength = getMessageMaxLength();
        if (content == null || content.trim().isEmpty()) {
            throw new RuntimeException("留言内容不能为空");
        }
        if (content.length() > maxLength) {
            throw new RuntimeException("留言内容不能超过" + maxLength + "字");
        }
        
        Message message = new Message();
        message.setUserId(userId);
        message.setUsername(user.getUsername());
        message.setNickname(user.getNickname());
        message.setContent(content.trim());
        message.setStatus(Message.STATUS_PENDING);
        message.setIpAddress(ipAddress);
        
        messageRepository.save(message);
        
        logger.info("用户 {} 提交留言, ID: {}", user.getUsername(), message.getId());
        
        return message;
    }
    
    /**
     * 获取用户的留言列表
     */
    public Page<Message> getUserMessages(Long userId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return messageRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
    }
    
    /**
     * 管理员获取所有留言列表
     */
    public Page<Message> getAllMessages(Integer status, String keyword, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        
        boolean hasStatus = status != null;
        String trimmedKeyword = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        boolean hasKeyword = trimmedKeyword != null;
        
        if (hasStatus && hasKeyword) {
            return messageRepository.searchByStatusAndKeyword(status, trimmedKeyword, pageable);
        } else if (hasStatus) {
            return messageRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        } else if (hasKeyword) {
            return messageRepository.searchByKeyword(trimmedKeyword, pageable);
        } else {
            return messageRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
    }
    
    /**
     * 管理员回复留言
     * §56.11 改为无限回复：每次回复追加一条 MessageReply（用户侧未读），
     * Message.replyContent 同步为最新一条（兼容老客户端展示），不再限制"已回复不能再回"。
     */
    @Transactional
    public Message replyMessage(Long messageId, Long adminId, String replyContent) {
        return replyMessage(messageId, adminId, replyContent, null);
    }

    /** replierName 非空 = 子代理回复（adminId 传 null），显示名用它 */
    @Transactional
    public Message replyMessage(Long messageId, Long adminId, String replyContent, String replierName) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("留言不存在"));
        
        if (replyContent == null || replyContent.trim().isEmpty()) {
            throw new RuntimeException("回复内容不能为空");
        }
        
        String adminName;
        if (replierName != null) {
            adminName = replierName;
        } else {
            Admin admin = adminRepository.findById(adminId)
                    .orElseThrow(() -> new RuntimeException("管理员不存在"));
            adminName = admin.getNickname() != null ? admin.getNickname() : admin.getUsername();
        }
        
        // 追加回复记录（用户未读 → 登录弹框）
        MessageReply reply = new MessageReply();
        reply.setMessageId(messageId);
        reply.setUserId(message.getUserId());
        reply.setContent(replyContent.trim());
        reply.setAdminId(adminId);
        reply.setAdminName(adminName);
        reply.setReadByUser(false);
        messageReplyRepository.save(reply);
        
        // 兼容字段：Message 上保留"最新一条回复"
        message.setReplyContent(replyContent.trim());
        message.setReplyAdminId(adminId);
        message.setReplyAdminName(adminName);
        message.setReplyAt(LocalDateTime.now());
        message.setStatus(Message.STATUS_REPLIED);
        
        messageRepository.save(message);
        
        logger.info("{} 回复留言 ID: {} (第{}条回复)", adminName, messageId,
                messageReplyRepository.findByMessageIdOrderByCreatedAtAsc(messageId).size());
        
        return message;
    }
    
    /**
     * §56.11 某条留言的全部回复（时间正序）
     */
    public java.util.List<MessageReply> getReplies(Long messageId) {
        return messageReplyRepository.findByMessageIdOrderByCreatedAtAsc(messageId);
    }
    
    /**
     * §56.11 批量拉多条留言的回复，按 messageId 分组（列表页避免 N+1）
     */
    public Map<Long, java.util.List<MessageReply>> getRepliesGrouped(java.util.Collection<Long> messageIds) {
        Map<Long, java.util.List<MessageReply>> grouped = new HashMap<>();
        if (messageIds == null || messageIds.isEmpty()) return grouped;
        for (MessageReply r : messageReplyRepository.findByMessageIdInOrderByCreatedAtAsc(messageIds)) {
            grouped.computeIfAbsent(r.getMessageId(), k -> new java.util.ArrayList<>()).add(r);
        }
        return grouped;
    }
    
    /**
     * §56.11 用户的未读回复（登录弹框用）。附带所属留言原文。
     */
    public java.util.List<Map<String, Object>> getUnreadReplies(Long userId) {
        java.util.List<MessageReply> unread = messageReplyRepository.findByUserIdAndReadByUserFalseOrderByCreatedAtAsc(userId);
        java.util.List<Map<String, Object>> result = new java.util.ArrayList<>();
        // 留言原文缓存（同一条留言多条未读回复只查一次）
        Map<Long, Message> msgCache = new HashMap<>();
        for (MessageReply r : unread) {
            Message msg = msgCache.computeIfAbsent(r.getMessageId(),
                    id -> messageRepository.findById(id).orElse(null));
            Map<String, Object> item = new HashMap<>();
            item.put("replyId", r.getId());
            item.put("messageId", r.getMessageId());
            item.put("messageContent", msg != null ? msg.getContent() : "");
            item.put("content", r.getContent());
            item.put("adminName", r.getAdminName());
            item.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
            result.add(item);
        }
        return result;
    }
    
    /**
     * §56.11 用户点"已读"：把该用户全部未读回复置已读（之后登录不再弹）
     */
    @Transactional
    public int markRepliesRead(Long userId) {
        java.util.List<MessageReply> unread = messageReplyRepository.findByUserIdAndReadByUserFalseOrderByCreatedAtAsc(userId);
        for (MessageReply r : unread) {
            r.setReadByUser(true);
        }
        messageReplyRepository.saveAll(unread);
        logger.info("用户 {} 已读 {} 条留言回复", userId, unread.size());
        return unread.size();
    }
    
    /**
     * 关闭留言
     */
    @Transactional
    public Message closeMessage(Long messageId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("留言不存在"));
        
        message.setStatus(Message.STATUS_CLOSED);
        messageRepository.save(message);
        
        logger.info("留言 {} 已关闭", messageId);
        
        return message;
    }
    
    /**
     * 删除留言
     */
    @Transactional
    public void deleteMessage(Long messageId) {
        if (!messageRepository.existsById(messageId)) {
            throw new RuntimeException("留言不存在");
        }
        messageRepository.deleteById(messageId);
        logger.info("留言 {} 已删除", messageId);
    }
    
    /**
     * 获取留言统计
     */
    public Map<String, Object> getMessageStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("total", messageRepository.count());
        stats.put("pending", messageRepository.countByStatus(Message.STATUS_PENDING));
        stats.put("replied", messageRepository.countByStatus(Message.STATUS_REPLIED));
        stats.put("closed", messageRepository.countByStatus(Message.STATUS_CLOSED));
        return stats;
    }
    
    /**
     * 获取留言详情
     */
    public Message getMessageById(Long messageId) {
        return messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("留言不存在"));
    }
}
