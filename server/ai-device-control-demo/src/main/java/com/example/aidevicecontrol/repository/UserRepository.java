package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {
    
    Optional<User> findByUsername(String username);

    /** 账号指定了 SRS 节点的设备用户（SRS节点管理「账号指定节点」列表） */
    List<User> findByAssignedStreamIpIdIsNotNullOrderByUsernameAsc();

    /** 清掉已到期的 SRS 节点指定（只改这两列，不整行回写） */
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE User u SET u.assignedStreamIpId = NULL, u.assignedStreamIpExpireAt = NULL WHERE u.assignedStreamIpExpireAt < :t")
    int clearExpiredStreamIpAssignments(@Param("t") java.time.LocalDateTime t);

    /** 会员正在用的开通码（普通 / 日试用 / OTG）：[码 id, 会员现在的等级, 码自己的等级]；agentId 为空 = 全部代理（CodeLevelService） */
    @Query("SELECT c.id, u.activationLevel, c.level FROM User u JOIN ActivationCode c ON c.id = u.activationCodeId " +
           "WHERE u.activated = 1 AND c.codeType IN (1, 3, 4) AND (:agentId IS NULL OR c.agentId = :agentId)")
    List<Object[]> findCurrentCodeLevels(@Param("agentId") Long agentId);

    /** 会员叠加的日试用已到期、还没清掉的（MembershipPushService 定时清） */
    @Query("SELECT u FROM User u WHERE u.trialCardExpireAt <= :now")
    List<User> findExpiredTrialCards(@Param("now") java.time.LocalDateTime now);

    /** 两种日试用混着叠的：不扣流量那段用完了、还没处理的 */
    @Query("SELECT u FROM User u WHERE u.trialCardFreeUntil <= :now")
    List<User> findTrialFreeEnded(@Param("now") java.time.LocalDateTime now);

    /** 不扣流量那段用完：账号本身是日试用的，等级从原画质回到普通日试用的（会员叠加的本来就没动等级，不会碰到） */
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE User u SET u.activationLevel = u.trialCardLevel WHERE u.id = :id AND u.trialCardFreeUntil <= :now "
            + "AND u.activationLevel >= 5 AND u.trialCardLevel IS NOT NULL AND u.activationExpireAt = u.trialCardExpireAt")
    int dropTrialFreeLevel(@Param("id") Long id, @Param("now") java.time.LocalDateTime now);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE User u SET u.trialCardFreeUntil = NULL WHERE u.id = :id AND u.trialCardFreeUntil <= :now")
    int clearTrialFree(@Param("id") Long id, @Param("now") java.time.LocalDateTime now);

    /** 过户给同一个二级代理的某个子帐户：只改这一列，不整行存，免得盖掉同时在变的登录信息。必须在 @Transactional 内调用 */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.ownerSubAccountId = :subId WHERE u.id IN :ids")
    int moveToStaff(@Param("ids") java.util.Collection<Long> ids, @Param("subId") Long subId);

    /** 过户到二级代理 agentId 名下，归它的子帐户 subId（0 = 本人）。必须在 @Transactional 内调用 */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.ownerAgentId = :agentId, u.ownerSubAccountId = :subId WHERE u.id IN :ids")
    int moveToAgent(@Param("ids") java.util.Collection<Long> ids, @Param("agentId") Long agentId, @Param("subId") Long subId);

    /** 过户给某个子帐户的 PC 账号；没过户过、按操作记录算的见 PcActivationLogRepository.findLastOperatedUserIds */
    @Query("SELECT u.id FROM User u WHERE u.ownerSubAccountId = :subId AND u.userType = com.example.aidevicecontrol.enums.UserType.VIP_CONTROL")
    java.util.List<Long> findPcMovedToStaff(@Param("subId") Long subId);

    /** 这些账号里没过户过的 */
    @Query("SELECT u.id FROM User u WHERE u.id IN :ids AND u.ownerSubAccountId IS NULL")
    java.util.List<Long> filterNeverMoved(@Param("ids") java.util.Collection<Long> ids);

    /** 只清日试用这两列，不整行回写；到期后又新开了一张的不会被清 */
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE User u SET u.trialCardLevel = NULL, u.trialCardExpireAt = NULL, u.trialCardFreeUntil = NULL WHERE u.id = :id AND u.trialCardExpireAt <= :now")
    int clearExpiredTrialCard(@Param("id") Long id, @Param("now") java.time.LocalDateTime now);

    /** 积分扣费/发放用：行级写锁，防并发超扣。必须在 @Transactional 内调用。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);
    
    List<User> findByDeviceId(String deviceId);
    
    // 根据PC端最后登录设备号查找用户
    List<User> findByLastPcDeviceId(String lastPcDeviceId);

    // 批量根据PC设备号查找关联用户（用于设备列表关联用户名显示）
    List<User> findByLastPcDeviceIdIn(List<String> lastPcDeviceIds);

    // 根据用户名模糊搜索PC端用户（需要有lastPcDeviceId）
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_CONTROL " +
           "AND u.lastPcDeviceId IS NOT NULL " +
           "AND u.username LIKE %:username%")
    List<User> findPcUsersByUsernameContaining(@Param("username") String username);
    
    List<User> findByAccountSuffix(String accountSuffix);
    
    boolean existsByDeviceId(String deviceId);
    
    boolean existsByUsername(String username);
    
    boolean existsByNickname(String nickname);
    
    /**
     * 根据用户名前缀查找用户（用于前8位登录）
     */
    List<User> findByUsernameStartingWith(String prefix);
    
    /**
     * 检查是否存在以指定前缀开头的用户名（用于注册时前8位唯一性校验）
     */
    boolean existsByUsernameStartingWith(String prefix);
    
    Optional<User> findByNickname(String nickname);

    // §60 邀请活动：按昵称查全部（昵称 DB 层无唯一约束，可能重名 → 重名时要求输完整账号）
    java.util.List<User> findAllByNickname(String nickname);

    // §62 邀请活动：按账号前缀查（「输入账号前8位即可完成邀请」，多命中要求输完整账号）
    java.util.List<User> findAllByUsernameStartingWith(String prefix);
    
    /**
     * 查找通过指定代理激活码激活的用户
     */
    @Query("SELECT u FROM User u JOIN ActivationCode ac ON u.activationCodeId = ac.id WHERE ac.agentId = :agentId")
    Page<User> findByActivationCodeAgentId(@Param("agentId") Long agentId, Pageable pageable);
    
    /**
     * 查找通过指定代理激活码激活的用户（支持关键词搜索）
     */
    @Query("SELECT u FROM User u JOIN ActivationCode ac ON u.activationCodeId = ac.id WHERE ac.agentId = :agentId AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%)")
    Page<User> findByActivationCodeAgentIdAndKeyword(@Param("agentId") Long agentId, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 查找已激活的用户
     */
    Page<User> findByActivated(Integer activated, Pageable pageable);
    
    /**
     * 按创建时间倒序获取所有用户
     */
    Page<User> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    /**
     * 按用户类型查找（按创建时间倒序）
     */
    Page<User> findByUserTypeOrderByCreatedAtDesc(com.example.aidevicecontrol.enums.UserType userType, Pageable pageable);
    
    /**
     * 按用户类型查找
     */
    Page<User> findByUserType(com.example.aidevicecontrol.enums.UserType userType, Pageable pageable);
    
    /**
     * 按封禁状态查找（按创建时间倒序）
     */
    Page<User> findByBannedOrderByCreatedAtDesc(Integer banned, Pageable pageable);
    
    /**
     * 按封禁状态查找
     */
    Page<User> findByBanned(Integer banned, Pageable pageable);
    
    /**
     * 按用户类型和封禁状态查找（按创建时间倒序）
     */
    Page<User> findByUserTypeAndBannedOrderByCreatedAtDesc(com.example.aidevicecontrol.enums.UserType userType, Integer banned, Pageable pageable);
    
    /**
     * 按用户类型和封禁状态查找
     */
    Page<User> findByUserTypeAndBanned(com.example.aidevicecontrol.enums.UserType userType, Integer banned, Pageable pageable);
    
    /**
     * 按关键词搜索（用户名或昵称）- 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.username LIKE %:keyword% OR u.nickname LIKE %:keyword% ORDER BY u.createdAt DESC")
    Page<User> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 按用户类型和关键词搜索 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = :userType AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> searchByUserTypeAndKeyword(@Param("userType") com.example.aidevicecontrol.enums.UserType userType, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 分页搜索PC控制端账号（账号级PC等级管理用）
     * - keyword 为空时返回全部 VIP_CONTROL 账号
     * - level=2 仅至尊版；level=1 豪华版（含未设置等级，按豪华处理）
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_CONTROL " +
           "AND (:keyword IS NULL OR u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) " +
           "AND (:level IS NULL " +
           "     OR (:level = 2 AND u.pcActivationLevel = 2) " +
           "     OR (:level = 1 AND (u.pcActivationLevel IS NULL OR u.pcActivationLevel = 1))) " +
           "ORDER BY u.createdAt DESC")
    Page<User> searchPcUsers(@Param("keyword") String keyword, @Param("level") Integer level, Pageable pageable);
    
    /**
     * 统计各类型用户数量
     */
    long countByUserType(com.example.aidevicecontrol.enums.UserType userType);
    
    /**
     * 统计封禁用户数量
     */
    long countByBanned(Integer banned);
    
    /**
     * 查找未激活且注册时间早于指定日期的iOS用户（用于定时清理）
     * 条件：
     * 1. 用户类型为设备端（iOS VIP_VIEW 或 Android ANDROID_VIEW）
     * 2. 未激活 (activated = 0 或 null)
     * 3. 注册时间早于指定日期
     */
    @Query("SELECT u FROM User u WHERE " +
           "(u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           " OR u.userType = com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.activated IS NULL OR u.activated = 0) " +
           "AND u.createdAt < :cutoffDate " +
           "ORDER BY u.createdAt ASC")
    List<User> findInactiveUsersBeforeDate(@Param("cutoffDate") java.time.LocalDateTime cutoffDate);
    
    /**
     * 统计未激活且注册时间早于指定日期的设备端用户数量（iOS + Android）
     */
    @Query("SELECT COUNT(u) FROM User u WHERE " +
           "(u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           " OR u.userType = com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.activated IS NULL OR u.activated = 0) " +
           "AND u.createdAt < :cutoffDate")
    long countInactiveUsersBeforeDate(@Param("cutoffDate") java.time.LocalDateTime cutoffDate);
    
    // ==================== iOS用户统计 ====================
    
    /**
     * 统计iOS用户总数
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW")
    long countIosUsers();
    
    /**
     * 统计iOS已激活用户总数
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1")
    long countIosActivatedUsers();
    
    /**
     * 统计iOS未激活用户总数
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND (u.activated IS NULL OR u.activated = 0)")
    long countIosInactiveUsers();
    
    /**
     * 统计iOS指定等级的激活用户数量
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 AND u.activationLevel = :level")
    long countIosActivatedUsersByLevel(@Param("level") Integer level);
    
    // ==================== iOS用户列表查询 ====================
    
    /**
     * 查找iOS已激活用户（所有等级）- 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 ORDER BY u.createdAt DESC")
    Page<User> findIosActivatedUsers(Pageable pageable);
    
    /**
     * 查找iOS未激活用户 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND (u.activated IS NULL OR u.activated = 0) ORDER BY u.createdAt DESC")
    Page<User> findIosInactiveUsers(Pageable pageable);
    
    /**
     * 查找iOS指定等级的激活用户 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 AND u.activationLevel = :level ORDER BY u.createdAt DESC")
    Page<User> findIosActivatedUsersByLevel(@Param("level") Integer level, Pageable pageable);
    
    /**
     * 按关键词搜索iOS已激活用户 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> searchIosActivatedUsers(@Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 按关键词搜索iOS未激活用户 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND (u.activated IS NULL OR u.activated = 0) " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> searchIosInactiveUsers(@Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 按关键词搜索iOS指定等级的激活用户 - 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 AND u.activationLevel = :level " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> searchIosActivatedUsersByLevel(@Param("level") Integer level, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 查找通过指定代理激活码激活的用户 - 按创建时间倒序
     * 用过该代理 SRT码（code_type=5）的用户也算该代理会员（srtapp 账号可能只有 SRT码）
     */
    @Query(value = "SELECT u FROM User u WHERE u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)"
            + " OR u.id IN (SELECT sc.usedByUserId FROM ActivationCode sc WHERE sc.agentId = :agentId AND sc.codeType = 5)"
            + " ORDER BY u.createdAt DESC",
           countQuery = "SELECT COUNT(u) FROM User u WHERE u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)"
            + " OR u.id IN (SELECT sc.usedByUserId FROM ActivationCode sc WHERE sc.agentId = :agentId AND sc.codeType = 5)")
    Page<User> findByActivationCodeAgentIdOrderByCreatedAtDesc(@Param("agentId") Long agentId, Pageable pageable);
    
    /**
     * 查找通过指定代理激活码激活的用户（支持关键词搜索）- 按创建时间倒序
     */
    @Query(value = "SELECT u FROM User u WHERE (u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)"
            + " OR u.id IN (SELECT sc.usedByUserId FROM ActivationCode sc WHERE sc.agentId = :agentId AND sc.codeType = 5))"
            + " AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC",
           countQuery = "SELECT COUNT(u) FROM User u WHERE (u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)"
            + " OR u.id IN (SELECT sc.usedByUserId FROM ActivationCode sc WHERE sc.agentId = :agentId AND sc.codeType = 5))"
            + " AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%)")
    Page<User> findByActivationCodeAgentIdAndKeywordOrderByCreatedAtDesc(@Param("agentId") Long agentId, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * §58 代理后台全网搜索：按昵称/账号模糊搜全部设备端用户（不限归属代理）- 按创建时间倒序
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> findDeviceUsersByKeywordOrderByCreatedAtDesc(@Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 查找所有属于指定代理的用户（iOS/Android通过ActivationCode，PC通过PcActivationCode）- 按创建时间倒序
     */
    @Query("SELECT DISTINCT u FROM User u WHERE " +
           "(u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)) " +
           "OR (u.pcActivationCodeId IN (SELECT pac.id FROM PcActivationCode pac WHERE pac.agentId = :agentId)) " +
           "ORDER BY u.createdAt DESC")
    Page<User> findAllByAgentIdOrderByCreatedAtDesc(@Param("agentId") Long agentId, Pageable pageable);
    
    /**
     * 查找属于指定代理的用户 + 关键词搜索 - 按创建时间倒序
     */
    @Query("SELECT DISTINCT u FROM User u WHERE " +
           "((u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)) " +
           "OR (u.pcActivationCodeId IN (SELECT pac.id FROM PcActivationCode pac WHERE pac.agentId = :agentId))) " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) " +
           "ORDER BY u.createdAt DESC")
    Page<User> findAllByAgentIdAndKeywordOrderByCreatedAtDesc(@Param("agentId") Long agentId, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 查找属于指定代理的用户 + 用户类型筛选 - 按创建时间倒序
     */
    @Query("SELECT DISTINCT u FROM User u WHERE " +
           "((u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)) " +
           "OR (u.pcActivationCodeId IN (SELECT pac.id FROM PcActivationCode pac WHERE pac.agentId = :agentId))) " +
           "AND u.userType = :userType " +
           "ORDER BY u.createdAt DESC")
    Page<User> findAllByAgentIdAndUserTypeOrderByCreatedAtDesc(@Param("agentId") Long agentId, @Param("userType") com.example.aidevicecontrol.enums.UserType userType, Pageable pageable);
    
    /**
     * 查找属于指定代理的用户 + 用户类型 + 关键词搜索 - 按创建时间倒序
     */
    @Query("SELECT DISTINCT u FROM User u WHERE " +
           "((u.activationCodeId IN (SELECT ac.id FROM ActivationCode ac WHERE ac.agentId = :agentId)) " +
           "OR (u.pcActivationCodeId IN (SELECT pac.id FROM PcActivationCode pac WHERE pac.agentId = :agentId))) " +
           "AND u.userType = :userType " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) " +
           "ORDER BY u.createdAt DESC")
    Page<User> findAllByAgentIdAndUserTypeAndKeywordOrderByCreatedAtDesc(@Param("agentId") Long agentId, @Param("userType") com.example.aidevicecontrol.enums.UserType userType, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 查找已过期的会员（已激活但到期时间已过）
     * 用于定时任务自动清理过期会员
     */
    @Query("SELECT u FROM User u WHERE u.activated = 1 AND u.activationExpireAt IS NOT NULL AND u.activationExpireAt < :now")
    List<User> findExpiredMembers(@Param("now") java.time.LocalDateTime now);
    
    /**
     * 统计已过期的会员数量
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.activated = 1 AND u.activationExpireAt IS NOT NULL AND u.activationExpireAt < :now")
    long countExpiredMembers(@Param("now") java.time.LocalDateTime now);
    
    // ==================== 设备端在线状态筛选（数据库分页） ====================
    
    /**
     * 查找deviceId在指定列表中的设备端用户（在线筛选）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND u.deviceId IN :deviceIds ORDER BY u.createdAt DESC")
    Page<User> findDeviceUsersByDeviceIdIn(@Param("deviceIds") List<String> deviceIds, Pageable pageable);
    
    /**
     * 查找deviceId不在指定列表中的设备端用户（离线筛选）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.deviceId IS NULL OR u.deviceId NOT IN :deviceIds) ORDER BY u.createdAt DESC")
    Page<User> findDeviceUsersByDeviceIdNotIn(@Param("deviceIds") List<String> deviceIds, Pageable pageable);
    
    /**
     * 查找所有设备端用户（无在线设备时查离线用）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "ORDER BY u.createdAt DESC")
    Page<User> findAllDeviceUsersPaged(Pageable pageable);
    
    /**
     * 按用户类型 + deviceId在列表中（在线）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType = :userType " +
           "AND u.deviceId IN :deviceIds ORDER BY u.createdAt DESC")
    Page<User> findByUserTypeAndDeviceIdIn(@Param("userType") com.example.aidevicecontrol.enums.UserType userType, @Param("deviceIds") List<String> deviceIds, Pageable pageable);
    
    /**
     * 按用户类型 + deviceId不在列表中（离线）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType = :userType " +
           "AND (u.deviceId IS NULL OR u.deviceId NOT IN :deviceIds) ORDER BY u.createdAt DESC")
    Page<User> findByUserTypeAndDeviceIdNotIn(@Param("userType") com.example.aidevicecontrol.enums.UserType userType, @Param("deviceIds") List<String> deviceIds, Pageable pageable);
    
    /**
     * 按用户类型查所有（无在线设备时查离线用）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType = :userType ORDER BY u.createdAt DESC")
    Page<User> findAllByUserTypePaged(@Param("userType") com.example.aidevicecontrol.enums.UserType userType, Pageable pageable);
    
    /**
     * 按关键词 + deviceId在列表中（在线）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND u.deviceId IN :deviceIds AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> findDeviceUsersByDeviceIdInAndKeyword(@Param("deviceIds") List<String> deviceIds, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 按关键词 + deviceId不在列表中（离线）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.deviceId IS NULL OR u.deviceId NOT IN :deviceIds) AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> findDeviceUsersByDeviceIdNotInAndKeyword(@Param("deviceIds") List<String> deviceIds, @Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 按关键词查所有设备端（无在线设备时查离线用）- 分页
     */
    @Query("SELECT u FROM User u WHERE u.userType IN (com.example.aidevicecontrol.enums.UserType.VIP_VIEW, com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) " +
           "AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> findAllDeviceUsersByKeywordPaged(@Param("keyword") String keyword, Pageable pageable);
    
    // ==================== iOS用户按月统计 ====================
    
    /**
     * 统计指定年月创建的iOS用户总数
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND YEAR(u.createdAt) = :year AND MONTH(u.createdAt) = :month")
    long countIosUsersByMonth(@Param("year") int year, @Param("month") int month);

    /**
     * 统计指定年月创建的iOS已激活用户（指定等级）
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 AND u.activationLevel = :level " +
           "AND YEAR(u.createdAt) = :year AND MONTH(u.createdAt) = :month")
    long countIosActivatedUsersByLevelAndMonth(@Param("level") Integer level,
                                               @Param("year") int year,
                                               @Param("month") int month);

    /**
     * 统计指定年月内激活的iOS用户总数（不限等级）
     * 2026-08-10：排除日试用激活（activationCodeId 指向 codeType=3 的码）。
     * 日试用单独统计走激活码表（ActivationCodeRepository.countDailyTrialUsedByMonth），
     * 因为日试用到期后 MemberExpireScheduler 会清空用户激活字段，用户表查不到历史。
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 " +
           "AND YEAR(u.activationTime) = :year AND MONTH(u.activationTime) = :month " +
           "AND (u.activationCodeId IS NULL OR u.activationCodeId NOT IN " +
           "(SELECT c.id FROM ActivationCode c WHERE c.codeType = 3))")
    long countIosActivatedByMonth(@Param("year") int year, @Param("month") int month);

    /**
     * 统计指定年月内各等级激活的iOS用户数量（按激活时间）
     * 2026-08-10：同 countIosActivatedByMonth，排除日试用激活。
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_VIEW " +
           "AND u.activated = 1 AND u.activationLevel = :level " +
           "AND YEAR(u.activationTime) = :year AND MONTH(u.activationTime) = :month " +
           "AND (u.activationCodeId IS NULL OR u.activationCodeId NOT IN " +
           "(SELECT c.id FROM ActivationCode c WHERE c.codeType = 3))")
    long countIosActivatedByLevelAndActivationMonth(@Param("level") Integer level,
                                                     @Param("year") int year,
                                                     @Param("month") int month);

    // ==================== PC端用户相关查询 ====================
    
    /**
     * 查找PC端至尊版已过期的用户（用于自动降级为豪华版）
     * 条件：
     * 1. 用户类型为 VIP_CONTROL (PC控制端)
     * 2. PC端等级为至尊版 (pcActivationLevel = 2)
     * 3. PC端已过期 (pcActivationExpireAt < now)
     */
    @Query("SELECT u FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_CONTROL " +
           "AND u.pcActivationLevel = 2 " +
           "AND u.pcActivationExpireAt IS NOT NULL " +
           "AND u.pcActivationExpireAt < :now")
    List<User> findPcSupremeExpiredUsers(@Param("now") java.time.LocalDateTime now);
    
    /**
     * 统计PC端至尊版已过期的用户数量
     */
    @Query("SELECT COUNT(u) FROM User u WHERE u.userType = com.example.aidevicecontrol.enums.UserType.VIP_CONTROL " +
           "AND u.pcActivationLevel = 2 " +
           "AND u.pcActivationExpireAt IS NOT NULL " +
           "AND u.pcActivationExpireAt < :now")
    long countPcSupremeExpiredUsers(@Param("now") java.time.LocalDateTime now);
    
    // ==================== 代理下级用户查询 ====================
    
    /**
     * 查找所有有激活码关联的用户（即代理的下级用户）
     */
    @Query("SELECT u FROM User u WHERE u.activationCodeId IS NOT NULL ORDER BY u.createdAt DESC")
    Page<User> findAllSubUsers(Pageable pageable);
    
    /**
     * 查找所有有激活码关联的用户（带关键词搜索）
     */
    @Query("SELECT u FROM User u WHERE u.activationCodeId IS NOT NULL AND (u.username LIKE %:keyword% OR u.nickname LIKE %:keyword%) ORDER BY u.createdAt DESC")
    Page<User> findAllSubUsersWithKeyword(@Param("keyword") String keyword, Pageable pageable);
}