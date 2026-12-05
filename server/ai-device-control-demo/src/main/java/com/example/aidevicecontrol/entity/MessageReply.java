package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 留言回复实体（§56.11 2026-08-06）
 *
 * 原 Message 只有单条 reply_content 字段，一条留言只能回一次。
 * 现在回复独立成表，一条留言可以无限回复；Message.replyContent 仍同步写"最新一条回复"
 * 以兼容老客户端的展示逻辑。
 *
 * readByUser：用户是否已读。管理员每次回复默认未读；
 * 用户登录后客户端拉未读回复弹框，点"已读"后置 true，不再弹。
 */
@Entity
@Table(name = "message_replies")
public class MessageReply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 所属留言ID
    @Column(name = "message_id", nullable = false)
    private Long messageId;

    // 留言所属用户ID（冗余存一份，查"某用户的未读回复"不用 join）
    @Column(name = "user_id", nullable = false)
    private Long userId;

    // 回复内容
    @Column(name = "content", nullable = false, length = 1000)
    private String content;

    // 回复人ID（管理员）
    @Column(name = "admin_id")
    private Long adminId;

    // 回复人名称
    @Column(name = "admin_name", length = 50)
    private String adminName;

    // 用户是否已读（登录弹框点"已读"后置 true）
    @Column(name = "read_by_user", nullable = false)
    private Boolean readByUser = false;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMessageId() { return messageId; }
    public void setMessageId(Long messageId) { this.messageId = messageId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }

    public String getAdminName() { return adminName; }
    public void setAdminName(String adminName) { this.adminName = adminName; }

    public Boolean getReadByUser() { return readByUser != null ? readByUser : false; }
    public void setReadByUser(Boolean readByUser) { this.readByUser = readByUser; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
