package com.example.aidevicecontrol.repository;




import com.example.aidevicecontrol.model.DeviceConfig;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DeviceConfigRepository extends MongoRepository<DeviceConfig, String> {
    Optional<DeviceConfig> findByDeviceId(String deviceId);
    void deleteByDeviceId(String deviceId);
    boolean existsByDeviceId(String deviceId);
}
