package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 进程名称配置表
 * PC端登录时返回此列表，用于进程管理
 */
@Entity
@Table(name = "process_name")
public class ProcessName {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 进程名称（如 chrome.exe, notepad.exe 等）
     */
    @Column(name = "name", nullable = false, length = 200, unique = true)
    private String name;

    /**
     * 备注说明
     */
    @Column(name = "remark", length = 500)
    private String remark;

    /**
     * 创建时间
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    // ========== 构造函数 ==========

    public ProcessName() {}

    public ProcessName(String name) {
        this.name = name;
    }

    public ProcessName(String name, String remark) {
        this.name = name;
        this.remark = remark;
    }

    // ========== Getters & Setters ==========

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
