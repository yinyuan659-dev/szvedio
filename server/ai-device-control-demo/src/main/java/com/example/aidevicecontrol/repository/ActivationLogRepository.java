package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ActivationLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ActivationLogRepository extends JpaRepository<ActivationLog, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<ActivationLog> {
    
    List<ActivationLog> findByUserId(Long userId);
    
    List<ActivationLog> findByAgentId(Long agentId);
    
    Page<ActivationLog> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    Page<ActivationLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 统计成功激活数量
    @Query("SELECT COUNT(al) FROM ActivationLog al WHERE al.success = 1")
    long countSuccess();
    
    // 统计某代理的成功激活数量
    @Query("SELECT COUNT(al) FROM ActivationLog al WHERE al.agentId = :agentId AND al.success = 1")
    long countSuccessByAgentId(@Param("agentId") Long agentId);
    
    // 按时间范围统计
    @Query("SELECT COUNT(al) FROM ActivationLog al WHERE al.success = 1 AND al.createdAt BETWEEN :start AND :end")
    long countSuccessBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
    
    // 按代理和时间范围统计成功激活数量
    @Query("SELECT COUNT(al) FROM ActivationLog al WHERE al.agentId = :agentId AND al.success = 1 AND al.createdAt BETWEEN :start AND :end")
    long countSuccessByAgentIdBetween(@Param("agentId") Long agentId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    // ⭐ 2026-07-14：按代理+等级+时间范围统计成功激活数量（「操作运营-代理数据统计」按挡位明细用）
    @Query("SELECT COUNT(al) FROM ActivationLog al WHERE al.agentId = :agentId AND al.level = :level " +
           "AND al.success = 1 AND al.createdAt BETWEEN :start AND :end")
    long countSuccessByAgentIdAndLevelBetween(@Param("agentId") Long agentId, @Param("level") Integer level,
                                               @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
    
    /** 时间段内某代理的成功激活：[等级, 码 id, 码类型]（码已不在的类型为空） */
    @Query("SELECT al.level, al.activationCodeId, c.codeType FROM ActivationLog al LEFT JOIN ActivationCode c ON c.id = al.activationCodeId " +
           "WHERE al.agentId = :agentId AND al.success = 1 AND al.createdAt BETWEEN :start AND :end")
    List<Object[]> findSuccessLevels(@Param("agentId") Long agentId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    // 删除用户的激活日志
    void deleteByUserId(Long userId);

    /**
     * §104.9 仪表盘「当月开通详情」弹框：某月全部成功激活逐条明细（正式/升级/日试用都取，前端按 tab 分开）。
     * 列：0 createdAt, 1 codeType, 2 level, 3 deviceInfo, 4 username, 5 nickname, 6 deviceId,
     *     7 agentUsername, 8 agentNickname, 9 userActivated, 10 userLevel, 11 userExpireAt, 12 userId(可空=账号已删), 13 activationCode,
     *     14 al.user_id（激活时的用户 id，账号删了也在，用于移机链前溯），
     *     15 u.srt_full_activated, 16 u.srt_full_expire_at（SRT码 行的现状）, 17 u.otg_activated, 18 u.otg_activation_expire_at（老 OTG码 行）
     * 与 文档\会员开通明细核查.sh 第 4/H 表同口径。
     */
    @Query(value = "SELECT al.created_at, ac.code_type, al.level, al.device_info, al.username, u.nickname, u.device_id, " +
                   "a.username, a.nickname, u.activated, u.activation_level, u.activation_expire_at, u.id, al.activation_code, al.user_id, " +
                   "u.srt_full_activated, u.srt_full_expire_at, u.otg_activated, u.otg_activation_expire_at " +
                   "FROM activation_logs al " +
                   "LEFT JOIN activation_codes ac ON ac.id = al.activation_code_id " +
                   "LEFT JOIN agents a ON a.id = COALESCE(ac.agent_id, al.agent_id) " +
                   "LEFT JOIN users u ON u.id = al.user_id " +
                   "WHERE al.success = 1 AND al.created_at >= :start AND al.created_at < :end " +
                   "ORDER BY al.created_at", nativeQuery = true)
    List<Object[]> findMonthlyActivationDetails(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
}

