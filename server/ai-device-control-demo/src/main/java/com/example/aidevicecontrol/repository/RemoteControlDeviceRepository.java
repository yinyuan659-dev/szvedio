package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.RemoteControlDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RemoteControlDeviceRepository extends JpaRepository<RemoteControlDevice, Long> {

    Optional<RemoteControlDevice> findByPcDeviceId(String pcDeviceId);

    Optional<RemoteControlDevice> findByCode(String code);

    boolean existsByCode(String code);
}
