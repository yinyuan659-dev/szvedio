package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.model.ThinRemoteConfig;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ThinRemoteConfigRepository extends MongoRepository<ThinRemoteConfig, String> {
    Optional<ThinRemoteConfig> findByDeviceId(String deviceId);
    void deleteByDeviceId(String deviceId);
}