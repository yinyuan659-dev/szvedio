package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ProcessName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProcessNameRepository extends JpaRepository<ProcessName, Long> {

    /**
     * 按名称查找（用于去重）
     */
    Optional<ProcessName> findByName(String name);

    /**
     * 按名称是否已存在
     */
    boolean existsByName(String name);

    /**
     * 按创建时间倒序获取所有
     */
    List<ProcessName> findAllByOrderByCreatedAtDesc();
}
