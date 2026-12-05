package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.SrtTrafficDaily;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface SrtTrafficDailyRepository extends JpaRepository<SrtTrafficDaily, Long> {

    Optional<SrtTrafficDaily> findByDayAndNodeHost(LocalDate day, String nodeHost);

    List<SrtTrafficDaily> findByDayGreaterThanEqualOrderByDayDescNodeHostAsc(LocalDate from);
}
