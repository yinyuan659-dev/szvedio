package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 用户留言实体
 */
@Entity
@Table(name = "messages")
public class Message {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    // 留言用户ID
    @Column(name = "user_id", nullable = false)
    private Long userId;
    
    // 留言用户名
    @Column(name = "username", nullable = false, length = 50)
    private String username;
    
    // 留言用户昵称
    @Column(name = "nickname", length = 50)
    private String nickname;
    
    // 留言内容
    @Column(name = "content", nullable = false, length = 500)
    private String content;
    
    // 留言状态: 0=待回复, 1=已回复, 2=已关闭
    @Column(name = "status", nullable = false)
    private Integer status = 0;
    
    // 回复内容
    @Column(name = "reply_content", length = 1000)
    private String replyContent;
    
    // 回复人ID（管理员）
    @Column(name = "reply_admin_id")
    private Long replyAdminId;
    
    // 回复人名称
    @Column(name = "reply_admin_name", length = 50)
    private String replyAdminName;
    
    // 回复时间
    @Column(name = "reply_at")
    private LocalDateTime replyAt;
    
    // IP地址
    @Column(name = "ip_address", length = 50)
    private String ipAddress;
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    // 状态常量
    public static final int STATUS_PENDING = 0;   // 待回复
    public static final int STATUS_REPLIED = 1;   // 已回复
    public static final int STATUS_CLOSED = 2;    // 已关闭
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public String getReplyContent() { return replyContent; }
    public void setReplyContent(String replyContent) { this.replyContent = replyContent; }
    
    public Long getReplyAdminId() { return replyAdminId; }
    public void setReplyAdminId(Long replyAdminId) { this.replyAdminId = replyAdminId; }
    
    public String getReplyAdminName() { return replyAdminName; }
    public void setReplyAdminName(String replyAdminName) { this.replyAdminName = replyAdminName; }
    
    public LocalDateTime getReplyAt() { return replyAt; }
    public void setReplyAt(LocalDateTime replyAt) { this.replyAt = replyAt; }
    
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    
    // 状态名称
    public String getStatusName() {
        return switch (status) {
            case STATUS_PENDING -> "待回复";
            case STATUS_REPLIED -> "已回复";
            case STATUS_CLOSED -> "已关闭";
            default -> "未知";
        };
    }
}
