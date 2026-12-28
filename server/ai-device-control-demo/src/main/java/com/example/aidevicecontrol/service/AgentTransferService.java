package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentTransferLog;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentTransferLogRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 用户归属转让（12-06）：总后台把某个用户从当前代理转让给另一个代理；
 * 12-27 起二级代理 / 子帐户有「过户」权限（permOwnerTransfer）的，也能把自己名下的会员过给别的二级代理。
 * 做法：改 User.ownerAgentId（归属覆盖列），之后名下判定以它为准（见 MemberOwnership / UserSpecifications）。
 * 不动设备、等级、流量、激活码。每次转让记一条 AgentTransferLog。
 */
@Service
public class AgentTransferService {

    @Autowired private UserRepository userRepository;
    @Autowired private AgentRepository agentRepository;
    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private PcActivationCodeRepository pcActivationCodeRepository;
    @Autowired private AgentTransferLogRepository agentTransferLogRepository;
    @Autowired private MemberOwnership memberOwnership;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;

    private String agentDisplayName(Agent a) {
        if (a == null) return null;
        return a.getNickname() != null ? a.getNickname() : a.getUsername();
    }

    /** 当前归属代理：ownerAgentId 优先，否则按激活码（iOS/Android 优先，再 PC）推导。null = 不在任何代理名下 */
    public Agent currentOwnerAgent(User user) {
        if (user == null) return null;
        if (user.getOwnerAgentId() != null) {
            return agentRepository.findById(user.getOwnerAgentId()).orElse(null);
        }
        Long agentId = null;
        if (user.getActivationCodeId() != null) {
            agentId = activationCodeRepository.findById(user.getActivationCodeId())
                    .map(c -> c.getAgentId()).orElse(null);
        }
        if (agentId == null && user.getPcActivationCodeId() != null) {
            agentId = pcActivationCodeRepository.findById(user.getPcActivationCodeId())
                    .map(c -> c.getAgentId()).orElse(null);
        }
        return agentId == null ? null : agentRepository.findById(agentId).orElse(null);
    }

    /**
     * 总后台把用户转让给目标代理。
     * @return 新建的转让日志
     */
    @Transactional
    public AgentTransferLog transfer(Long userId, Long targetAgentId, Long adminId, String adminName,
                                     String ipAddress, String remark) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        Agent target = agentRepository.findById(targetAgentId)
                .orElseThrow(() -> new RuntimeException("目标代理不存在"));

        Agent from = currentOwnerAgent(user);
        Long fromId = from != null ? from.getId() : null;
        if (fromId != null && fromId.equals(targetAgentId)) {
            throw new RuntimeException("该用户已经在「" + agentDisplayName(target) + "」名下，不用转让");
        }

        user.setOwnerAgentId(targetAgentId);
        userRepository.save(user);

        AgentTransferLog log = new AgentTransferLog(
                user.getId(), user.getUsername(),
                fromId, agentDisplayName(from),
                target.getId(), agentDisplayName(target),
                adminId, adminName, ipAddress, remark);
        return agentTransferLogRepository.save(log);
    }

    /** 过户前核对：能不能过、过给谁。不能过就抛异常；目标只能靠输入完整帐户找，不提供代理列表 */
    @Transactional(readOnly = true)
    public Agent checkByAgent(Long agentId, Long userId, String targetAccount) {
        Agent self = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        if (self.getStatus() == null || self.getStatus() != 1) throw new RuntimeException("代理已被禁用");
        if (!self.getPermOwnerTransfer()) throw new RuntimeException("没有过户权限，请联系总后台开通");
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        if (!memberOwnership.isOwn(agentId, user)) throw new RuntimeException(MemberOwnership.notMine(agentId, "该会员不在你的名下") + "，不能过户");
        String account = targetAccount == null ? "" : targetAccount.trim();
        if (account.isEmpty()) throw new RuntimeException("请输入对方的二级代理帐户");
        Agent target = agentRepository.findByUsername(account)
                .orElseThrow(() -> new RuntimeException("没有这个二级代理帐户：" + account + "（要填对方登录用的帐户，不是昵称，也不是子帐户）"));
        if (target.getId().equals(agentId)) throw new RuntimeException("这是你自己的帐户，会员已经在你名下");
        if (target.getStatus() == null || target.getStatus() != 1) throw new RuntimeException("该二级代理已被禁用，不能过户给它");
        return target;
    }

    /** 二级代理 / 子帐户把自己名下的会员过户给另一个二级代理。只改归属，等级、到期、流量、备注都不动 */
    @Transactional
    public AgentTransferLog transferByAgent(Long agentId, Long userId, String targetAccount, String ipAddress, String remark) {
        Agent target = checkByAgent(agentId, userId, targetAccount);
        Agent self = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        String note = remark == null || remark.isBlank() ? null : remark.trim();
        if (note != null && note.length() > 200) throw new RuntimeException("过户备注最多 200 字");

        user.setOwnerAgentId(target.getId());
        userRepository.save(user);

        String selfName = agentDisplayName(self);
        String targetName = agentDisplayName(target);
        String member = user.getNickname() != null ? user.getNickname() : user.getUsername();
        String text = "过户：" + selfName + " → " + targetName + (note == null ? "" : "，备注：" + note);
        memberChangeLogRepository.save(MemberChangeLog.ownerTransfer(userId, member, true, agentId, selfName, text, ipAddress));
        memberChangeLogRepository.save(MemberChangeLog.ownerTransfer(userId, member, false, target.getId(), selfName, text, ipAddress));

        AgentTransferLog log = new AgentTransferLog(userId, user.getUsername(), agentId, selfName,
                target.getId(), targetName, null, selfName, ipAddress, note);
        log.setOperatorAgentId(agentId);
        return agentTransferLogRepository.save(log);
    }

    /** 转让历史里显示的操作人 */
    public static String operatorText(AgentTransferLog log) {
        if (log.getSubOperator() != null) return log.getSubOperator();
        return log.getOperatorAgentId() != null ? "二级代理(" + log.getAdminName() + ")" : log.getAdminName();
    }

    public List<AgentTransferLog> history(Long userId) {
        return agentTransferLogRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
