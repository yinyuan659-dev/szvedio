package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.DeviceScreenshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface DeviceScreenshotRepository extends JpaRepository<DeviceScreenshot, Long> {

    Page<DeviceScreenshot> findByDeviceIdOrderByCreatedAtDesc(String deviceId, Pageable pageable);

    Page<DeviceScreenshot> findByCaptureDateOrderByCreatedAtDesc(LocalDate captureDate, Pageable pageable);

    Page<DeviceScreenshot> findByDeviceIdAndCaptureDateOrderByCreatedAtDesc(
            String deviceId, LocalDate captureDate, Pageable pageable);

    @Query("SELECT DISTINCT s.deviceId FROM DeviceScreenshot s ORDER BY s.deviceId")
    List<String> findAllDistinctDeviceIds();

    @Query("SELECT DISTINCT s.captureDate FROM DeviceScreenshot s ORDER BY s.captureDate DESC")
    List<LocalDate> findAllDistinctDates();

    @Query("SELECT s.deviceId, COUNT(s) FROM DeviceScreenshot s " +
           "WHERE (:date IS NULL OR s.captureDate = :date) GROUP BY s.deviceId ORDER BY s.deviceId")
    List<Object[]> countByDeviceGrouped(@Param("date") LocalDate date);

    long countByDeviceId(String deviceId);
}
