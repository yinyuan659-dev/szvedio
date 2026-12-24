package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 总后台 / 有权限的子代理修改 PC 账号的登录名、昵称（可顺带改登录密码），应对泄露的 PC 账号。
 *
 * 绑定、PC 等级、电脑列表、二级密码都按账号 ID 关联，改名后照旧；device_binding.control_username、
 * pc_account_device.username 这两处冗余的账号名同步改。改了登录名：旧账号签发的 token 全部作废、
 * 正在用旧账号的 PC 收到 ACCOUNT_UPDATEPASSWORD 退回登录页、WebSocket 断开，Redis 里旧账号的在线 / 锁定记录清掉。
 * 登录支持「前 8 位匹配」，新登录名前 8 位不能和旧的一样，否则泄露的旧账号照样能登。
 */
@Service
public class PcAccountRenameService {

    private static final Logger logger = LoggerFactory.getLogger(PcAccountRenameService.class);
    private static final int PREFIX = 8;

    @Autowired private UserRepository userRepository;
    @Autowired private UserService userService;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private PasswordAuditService passwordAuditService;
    @Autowired private TokenRevocationService tokenRevocationService;
    @Autowired private LoginGuardService loginGuardService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private StringRedisTemplate redis;
    @Autowired private SimpMessagingTemplate messagingTemplate;

    /**
     * @param newUsername / newNickname / newPassword 留空 = 不改（至少改一项）
     * @param agentId     子代理操作时填，总后台为 null
     * @return {userId, oldUsername, username, nickname, usernameChanged, passwordChanged, kickedPhones}
     */
    @Transactional
    public Map<String, Object> rename(Long userId, String newUsername, String newNickname, String newPassword,
                                      Long adminId, Long agentId, String operatorName, String ip) {
        User u = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("账号不存在"));
        if (u.getUserType() != UserType.VIP_CONTROL) throw new IllegalArgumentException("只能修改 PC 账号");
        if (userService.isAutoSubprocessUsername(u.getUsername())) throw new IllegalArgumentException("PC_ / zjc_ 子进程专属号不能改");

        String oldName = u.getUsername();
        String oldNick = u.getNickname();
        String name = trim(newUsername);
        String nick = trim(newNickname);
        String pw = trim(newPassword);
        boolean nameChanged = name != null && !name.equals(oldName);
        boolean nickChanged = nick != null && !nick.equals(oldNick);
        if (!nameChanged && !nickChanged && pw == null) throw new IllegalArgumentException("没有要修改的内容");

        if (nameChanged) {
            checkUsername(name, oldName, u.getId());
        }
        if (nickChanged) {
            if (nick.length() > 30) throw new IllegalArgumentException("昵称最多 30 个字");
            for (User other : userRepository.findAllByNickname(nick)) {
                if (!other.getId().equals(u.getId())) throw new IllegalArgumentException("昵称已被别的账号使用，请换一个");
            }
        }
        String finalName = nameChanged ? name : oldName;
        if (pw != null) {
            String weak = com.example.aidevicecontrol.util.PasswordPolicy.check(pw, finalName);
            if (weak != null) throw new IllegalArgumentException("新密码：" + weak);
        }

        StringBuilder changes = new StringBuilder("修改PC账号: ");
        if (nameChanged) {
            u.setUsername(name);
            u.setAccountSuffix(name.length() > 50 ? name.substring(0, 50) : name);
            changes.append("账号[").append(oldName).append("->").append(name).append("] ");
        }
        if (nickChanged) {
            u.setNickname(nick);
            changes.append("昵称[").append(oldNick).append("->").append(nick).append("] ");
        }
        String oldPlain = u.getPasswordPlain();
        if (pw != null) {
            u.setPassword(passwordEncoder.encode(pw));
            u.setPasswordPlain(pw);
            changes.append("改登录密码 ");
        }
        userRepository.save(u);

        if (nameChanged) {
            jdbcTemplate.update("UPDATE device_binding SET control_username = ? WHERE control_user_id = ?", name, u.getId());
            jdbcTemplate.update("UPDATE pc_account_device SET username = ? WHERE user_id = ?", name, u.getId());
        }
        boolean kickOld = nameChanged || pw != null;
        List<String> phones = kickOld
                ? jdbcTemplate.queryForList(
                        "SELECT DISTINCT device_id FROM device_binding WHERE control_user_id = ? AND status = 'ACTIVE'",
                        String.class, u.getId())
                : List.of();

        MemberChangeLog log = agentId != null
                ? MemberChangeLog.infoChangeByAgent(u.getId(), finalName, changes.toString().trim(), agentId, operatorName, ip)
                : MemberChangeLog.infoChangeByAdmin(u.getId(), finalName, changes.toString().trim(), adminId, operatorName, ip);
        memberChangeLogRepository.save(log);
        if (pw != null) {
            passwordAuditService.append(finalName, "登录密码", "改 PC 账号 PcAccountRenameService.rename",
                    com.example.aidevicecontrol.security.SubAccountContext.operatorOr((agentId != null ? "代理" : "总后台") + operatorName), oldPlain, pw);
        }

        final List<String> kickPhones = phones;
        final boolean renamed = nameChanged;
        Runnable after = () -> {
            if (kickOld) {
                kickPc(oldName, kickPhones);
                tokenRevocationService.revokeAll(oldName);
            }
            if (renamed) clearRedis(oldName);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { after.run(); }
            });
        } else {
            after.run();
        }
        logger.info("[改PC账号] {} {}（IP {}）：{}", agentId != null ? "代理" : "管理员", operatorName, ip, changes);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("userId", u.getId());
        r.put("oldUsername", oldName);
        r.put("username", finalName);
        r.put("nickname", u.getNickname());
        r.put("usernameChanged", nameChanged);
        r.put("passwordChanged", pw != null);
        r.put("kickedPhones", phones.size());
        return r;
    }

    /** 同 PC 注册：11~24 位字母 / 数字 / 下划线 / 横线；不能重名、不能是子进程前缀；前 8 位不能和旧账号相同、不能和别的账号冲突 */
    void checkUsername(String name, String oldName, Long selfId) {
        if (name.length() < 11 || name.length() > 24 || !name.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("新账号必须是 11~24 位字母、数字、下划线或横线");
        }
        if (userService.isAutoSubprocessUsername(name)) throw new IllegalArgumentException("新账号不能以 PC_ / zjc_ 开头");
        if (oldName != null && oldName.length() >= PREFIX
                && name.substring(0, PREFIX).equalsIgnoreCase(oldName.substring(0, PREFIX))) {
            throw new IllegalArgumentException("新账号前 " + PREFIX + " 位不能和旧账号一样（登录支持前 " + PREFIX + " 位匹配，旧账号还能登）");
        }
        userRepository.findByUsername(name).ifPresent(other -> {
            if (!other.getId().equals(selfId)) throw new IllegalArgumentException("账号已存在，请换一个");
        });
        for (User other : userRepository.findAllByUsernameStartingWith(name.substring(0, PREFIX))) {
            if (!other.getId().equals(selfId)) {
                throw new IllegalArgumentException("新账号前 " + PREFIX + " 位和已有账号冲突，请换一个");
            }
        }
    }

    /** 让正用旧账号看手机的 PC 停流退回登录页（PC 收到 controlUsername = 自己的 ACCOUNT_UPDATEPASSWORD 就退出） */
    private void kickPc(String oldName, List<String> phones) {
        for (String deviceId : phones) {
            try {
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("type", "ACCOUNT_UPDATEPASSWORD");
                n.put("deviceId", deviceId);
                n.put("controlUsername", oldName);
                n.put("message", "电脑账号已被管理员修改，请用新账号重新登录");
                n.put("timestamp", LocalDateTime.now().toString());
                messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", n);
            } catch (Exception e) {
                logger.warn("[改PC账号] 通知 PC 退出失败 device={}: {}", deviceId, e.getMessage());
            }
        }
    }

    private void clearRedis(String oldName) {
        try {
            loginGuardService.clearUserLock(oldName);
            redis.delete("pc:login:" + oldName);
            Set<String> watch = redis.keys(PcSecurityService.WATCH_PREFIX + oldName + ":*");
            if (watch != null && !watch.isEmpty()) redis.delete(watch);
        } catch (Exception e) {
            logger.warn("[改PC账号] 清 Redis 旧账号记录失败: {}", e.getMessage());
        }
    }

    private static String trim(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
