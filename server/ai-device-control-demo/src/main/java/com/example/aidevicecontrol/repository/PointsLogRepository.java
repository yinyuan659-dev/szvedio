package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.PointsLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PointsLogRepository extends JpaRepository<PointsLog, Long> {

    Page<PointsLog> findByOwnerTypeAndOwnerIdOrderByCreatedAtDesc(String ownerType, Long ownerId, Pageable pageable);

    Page<PointsLog> findByOwnerTypeOrderByCreatedAtDesc(String ownerType, Pageable pageable);

    Page<PointsLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
