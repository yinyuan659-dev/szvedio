package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PcAccountDeviceRepository extends JpaRepository<PcAccountDevice, Long> {

    List<PcAccountDevice> findByUserIdOrderByLastLoginAtDesc(Long userId);

    Optional<PcAccountDevice> findByUserIdAndPcDeviceId(Long userId, String pcDeviceId);

    long countByUserId(Long userId);
}
