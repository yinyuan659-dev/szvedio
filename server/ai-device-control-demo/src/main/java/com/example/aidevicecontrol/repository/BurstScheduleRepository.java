package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.BurstSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BurstScheduleRepository extends JpaRepository<BurstSchedule, Long> {

    /**
     * 查询所有启用的定时任务
     */
    List<BurstSchedule> findByEnabledTrue();

    /**
     * 查询当前小时处于活跃时间段内且已启用的定时任务
     * 支持跨天: hourStart > hourEnd 表示跨午夜（如 22:00~05:00）
     * 同天: hourStart <= currentHour < hourEnd
     * 跨天: currentHour >= hourStart OR currentHour < hourEnd
     */
    @Query("SELECT b FROM BurstSchedule b WHERE b.enabled = true AND (" +
           "(b.hourStart < b.hourEnd AND b.hourStart <= :currentHour AND b.hourEnd > :currentHour) OR " +
           "(b.hourStart >= b.hourEnd AND (b.hourStart <= :currentHour OR b.hourEnd > :currentHour)))")
    List<BurstSchedule> findActiveSchedules(@Param("currentHour") int currentHour);

    /**
     * 按创建时间倒序获取所有任务
     */
    List<BurstSchedule> findAllByOrderByCreatedAtDesc();
}
