package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {
    
    // 按用户ID查询留言
    List<Message> findByUserIdOrderByCreatedAtDesc(Long userId);
    
    Page<Message> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
    
    // 按状态查询
    Page<Message> findByStatusOrderByCreatedAtDesc(Integer status, Pageable pageable);
    
    // 按用户名或昵称模糊查询
    @Query("SELECT m FROM Message m WHERE m.username LIKE %:keyword% OR m.nickname LIKE %:keyword% ORDER BY m.createdAt DESC")
    Page<Message> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);
    
    // 按状态和关键字查询
    @Query("SELECT m FROM Message m WHERE m.status = :status AND (m.username LIKE %:keyword% OR m.nickname LIKE %:keyword%) ORDER BY m.createdAt DESC")
    Page<Message> searchByStatusAndKeyword(@Param("status") Integer status, @Param("keyword") String keyword, Pageable pageable);
    
    // 分页查询所有留言
    Page<Message> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 统计待回复数量
    long countByStatus(Integer status);
    
    // 统计用户留言数量
    long countByUserId(Long userId);
}
