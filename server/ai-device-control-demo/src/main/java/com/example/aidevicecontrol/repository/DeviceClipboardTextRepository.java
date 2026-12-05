package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.DeviceClipboardText;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DeviceClipboardTextRepository extends JpaRepository<DeviceClipboardText, Long> {

    Page<DeviceClipboardText> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<DeviceClipboardText> findByDeviceIdContainingOrderByCreatedAtDesc(String deviceId, Pageable pageable);

    Page<DeviceClipboardText> findByDeviceIdOrderByCreatedAtDesc(String deviceId, Pageable pageable);

    boolean existsByDeviceIdAndContent(String deviceId, String content);
}
