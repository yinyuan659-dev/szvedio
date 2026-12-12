package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.RemoteControlBinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RemoteControlBindingRepository extends JpaRepository<RemoteControlBinding, Long> {

    Optional<RemoteControlBinding> findByCtrlUsernameAndHostPcDeviceId(String ctrlUsername, String hostPcDeviceId);

    List<RemoteControlBinding> findByCtrlUsernameOrderByIdDesc(String ctrlUsername);
}
