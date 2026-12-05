package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.SystemConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SystemConfigRepository extends JpaRepository<SystemConfig, Long> {

    /**
     * 根据Key查找配置
     */
    Optional<SystemConfig> findByConfigKey(String configKey);

    /**
     * 根据Key前缀查找配置
     */
    List<SystemConfig> findByConfigKeyStartingWith(String prefix);

    /**
     * 删除指定Key的配置
     */
    void deleteByConfigKey(String configKey);

    /**
     * 检查Key是否存在
     */
    boolean existsByConfigKey(String configKey);
}
