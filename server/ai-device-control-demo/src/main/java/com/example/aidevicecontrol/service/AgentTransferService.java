package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentTransferLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentTransferLogRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 用户归属转让（12-06）：只有总后台能把某个用户从当前代理转让给另一个代理。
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

    public List<AgentTransferLog> history(Long userId) {
        return agentTransferLogRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
