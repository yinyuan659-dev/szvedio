package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.DeviceUploadConfig;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DeviceUploadConfigRepository extends JpaRepository<DeviceUploadConfig, Long> {

    Optional<DeviceUploadConfig> findByDeviceIdAndAppName(String deviceId, String appName);

    List<DeviceUploadConfig> findByDeviceId(String deviceId);

    Page<DeviceUploadConfig> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<DeviceUploadConfig> findByDeviceIdContainingOrderByCreatedAtDesc(String deviceId, Pageable pageable);
}
