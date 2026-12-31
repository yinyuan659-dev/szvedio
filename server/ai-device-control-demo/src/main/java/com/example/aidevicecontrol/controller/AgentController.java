package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.service.AgentLogService;
import com.example.aidevicecontrol.service.AgentService;
import com.example.aidevicecontrol.service.ActivationService;
import com.example.aidevicecontrol.service.TransferService;
import com.example.aidevicecontrol.service.MemberService;
import com.example.aidevicecontrol.service.PcActivationService;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentRelationRepository;
import com.example.aidevicecontrol.repository.AgentSearchSpecifications;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 代理后台控制器
 */
@RestController
@RequestMapping("/api/agent")
@CrossOrigin(origins = "*")
public class AgentController {
    
    @Autowired
    private AgentService agentService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;
    
    @Autowired
    private ActivationService activationService;
    
    @Autowired
    private TransferService transferService;
    
    @Autowired
    private MemberService memberService;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private AgentRelationRepository agentRelationRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    @Autowired
    private PcActivationService pcActivationService;
    
    @Autowired
    private com.example.aidevicecontrol.repository.PcDeviceActivationRepository pcDeviceActivationRepository;
    
    @Autowired
    private com.example.aidevicecontrol.repository.ActivationCodeRepository activationCodeRepository;

    @Autowired
    private com.example.aidevicecontrol.service.MemberOwnership memberOwnership;

    @Autowired
    private com.example.aidevicecontrol.service.AgentTransferService agentTransferService;

    @Autowired
    private com.example.aidevicecontrol.service.AgentSubAccountService subAccountService;

    @Autowired
    private com.example.aidevicecontrol.service.AgentLogService agentLogService;

    @Autowired
    private com.example.aidevicecontrol.service.LevelPathService levelPathService;

    @Autowired
    private com.example.aidevicecontrol.repository.PcActivationLogRepository pcActivationLogRepository;

    @Autowired
    private com.example.aidevicecontrol.repository.PcActivationCodeRepository pcActivationCodeRepository;
    
    /**
     * 代理登录
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> request) {
        try {
            String username = request.get("username");
            String password = request.get("password");
            
            if (username == null || password == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名和密码不能为空"));
            }
            
            String blocked = loginGuardService.checkBlocked("agent:" + username);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            Optional<Agent> agentOpt = agentService.authenticate(username, password);
            if (agentOpt.isEmpty()) {
                loginGuardService.recordFailure("agent:" + username);
                return ResponseEntity.badRequest().body(Map.of("error", "用户名或密码错误"));
            }
            loginGuardService.recordSuccess("agent:" + username);
            
            Agent agent = agentOpt.get();
            
            // 生成JWT
            String token = jwtUtil.generateToken(agent.getUsername(), "AGENT", null);
            
            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("id", agent.getId());
            response.put("username", agent.getUsername());
            response.put("nickname", agent.getNickname());
            
            // 新配额字段
            response.put("quotaSd", agent.getQuotaSd());       // 高清配额
            response.put("quotaHd", agent.getQuotaHd());       // 超清配额
            response.put("quotaFhd", agent.getQuotaFhd());     // 超高清配额
            response.put("quota4k", agent.getQuota4k());       // 超高帧配额
            // 分等级升级码配额
            response.put("quotaUpgradeHd", agent.getQuotaUpgradeHd());     // 超清升级码配额
            response.put("quotaUpgradeFhd", agent.getQuotaUpgradeFhd());   // 超高清升级码配额
            response.put("quotaUpgrade4k", agent.getQuotaUpgrade4k());     // 超高帧升级码配额
            // 旧升级码配额（兼容）
            response.put("quotaUpgrade", agent.getQuotaUpgrade());       // 升级码配额（旧）
            response.put("quotaDailyTrial", agent.getQuotaDailyTrial()); // 日试用码配额
            response.put("quotaTransfer", agent.getQuotaTransfer());     // 移机码配额
            
            // PC端至尊版配额
            response.put("quotaPcSupreme", agent.getQuotaPcSupreme());
            // ⭐ §57.4 OTG码配额
            response.put("quotaOtg", agent.getQuotaOtg());
            // 第 5 级（超超高帧）激活码 / 升级码配额 + 名字
            com.example.aidevicecontrol.service.AgentService.putLevel5Quota(response, agent);
            
            // 兼容旧字段
            response.put("quotaSilver", agent.getQuotaSilver());
            response.put("quotaGold", agent.getQuotaGold());
            
            // 代理管理权限
            response.put("canManageAgents", agent.getCanManageAgents());
            // §56.10 移机权限（总后台按代理开关，前端据此显示/隐藏移机菜单）
            response.put("canTransfer", agent.getCanTransfer());
            // §56.29 会员管理 / 操作日志 菜单权限（子代理按此显示/隐藏）
            response.put("canManageMembers", agent.getCanManageMembers());
            response.put("canViewOperationLogs", agent.getCanViewOperationLogs());
            // §56.32 查看会员密码 / 搜索会员 / 重置会员 权限
            response.put("canViewMemberPassword", agent.getCanViewMemberPassword());
            response.put("canSearchMembers", agent.getCanSearchMembers());
            response.put("canResetMembers", agent.getCanResetMembers());
            // §58 会员管理细分权限：会员列表 / 升级 / 改等级 / 备注 / 封禁
            response.put("canViewMemberList", agent.getCanViewMemberList());
            response.put("canUpgradeMembers", agent.getCanUpgradeMembers());
            response.put("canChangeMemberLevel", agent.getCanChangeMemberLevel());
            response.put("canRemarkMembers", agent.getCanRemarkMembers());
            response.put("canBanMembers", agent.getCanBanMembers());
            // §59 移机记录查看权限
            response.put("canViewTransferLog", agent.getCanViewTransferLog());
            // §59d PC端等级修改 / 延长等级时间 权限（默认关闭，总后台显式开通）
            response.put("canChangePcLevel", agent.getCanChangePcLevel());
            response.put("canChangePcExpire", agent.getCanChangePcExpire());
            // §94 全网移机 / 三端移机（默认关闭，总后台客户管理→权限 按代理开通）
            response.put("canTransferGlobal", agent.getCanTransferGlobal());
            response.put("canTransferCrossPlatform", agent.getCanTransferCrossPlatform());
            response.putAll(agent.extraPermissions());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * iOS 管理端统一登录：一个登录框，二级代理和子帐户都走这里。
     * 先按二级代理认（代理和子帐户用户名各自独立，代理优先），不是再按子帐户认。
     * 返回 token + accountKind（agent / sub）；其余信息 iOS 用 /api/agent/profile 取。
     */
    @PostMapping("/app-login")
    public ResponseEntity<?> appLogin(@RequestBody Map<String, String> body,
                                      jakarta.servlet.http.HttpServletRequest req) {
        String username = body.get("username");
        String password = body.get("password");
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "账号和密码不能为空"));
        }
        username = username.trim();
        String guardKey = "applogin:" + username;
        String blocked = loginGuardService.checkBlocked(guardKey);
        if (blocked != null) return ResponseEntity.status(429).body(Map.of("error", blocked));
        try {
            // 1) 二级代理
            Optional<Agent> agentOpt = agentService.authenticate(username, password);
            if (agentOpt.isPresent()) {
                loginGuardService.recordSuccess(guardKey);
                Agent agent = agentOpt.get();
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("token", jwtUtil.generateToken(agent.getUsername(), "AGENT", null));
                r.put("accountKind", "agent");
                r.put("username", agent.getUsername());
                r.put("nickname", agent.getNickname());
                r.put("canManageSubAccounts", Boolean.TRUE.equals(agent.getCanManageSubAccounts()));
                return ResponseEntity.ok(r);
            }
            // 2) 子帐户
            com.example.aidevicecontrol.entity.AgentSubAccount s =
                    subAccountService.login(username, password, loginGuardService.clientIp(req));
            if (s != null) {
                loginGuardService.recordSuccess(guardKey);
                Agent agent = agentRepository.findById(s.getAgentId())
                        .orElseThrow(() -> new RuntimeException("所属二级代理不存在"));
                com.example.aidevicecontrol.security.SubAccountContext.Current cur = subAccountService.contextOf(s, agent);
                com.example.aidevicecontrol.security.SubAccountContext.set(cur);
                try {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("token", subAccountService.issueToken(s));
                    r.put("accountKind", "sub");
                    r.putAll(subAccountService.describeSelf(cur, agent));
                    return ResponseEntity.ok(r);
                } finally {
                    com.example.aidevicecontrol.security.SubAccountContext.clear();
                }
            }
            loginGuardService.recordFailure(guardKey);
            return ResponseEntity.badRequest().body(Map.of("error", "账号或密码错误"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "登录失败" : e.getMessage()));
        }
    }

    /**
     * 获取当前代理信息
     */
    @GetMapping("/profile")
    public ResponseEntity<?> getProfile(@RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Map<String, Object> detail = agentService.getAgentDetail(agentId);
            // 子帐户登录的：配额是所属二级代理的，另带子帐户自己的信息和实际权限
            com.example.aidevicecontrol.security.SubAccountContext.Current sub = com.example.aidevicecontrol.security.SubAccountContext.get();
            if (sub != null) {
                detail.putAll(subAccountService.describeSelf(sub, agentRepository.findById(agentId)
                        .orElseThrow(() -> new RuntimeException("代理不存在"))));
                detail.put("accountKind", "sub");
            } else {
                // 二级代理本人：权限表用和子帐户同一套键（没有子帐户上下文时 effective 返回的就是代理自己的全部权限），
                // iOS 据此点亮会员 / 移机 / PC 等页面；canManageSubAccounts 决定显不显示「子帐户管理」入口
                com.example.aidevicecontrol.entity.Agent self = agentRepository.findById(agentId)
                        .orElseThrow(() -> new RuntimeException("代理不存在"));
                detail.put("permissions", com.example.aidevicecontrol.security.SubAccountPerms.effective(self));
                detail.put("accountKind", "agent");
                detail.put("identityName", "二级代理");
                detail.put("canManageSubAccounts", Boolean.TRUE.equals(self.getCanManageSubAccounts()));
            }
            return ResponseEntity.ok(detail);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改密码
     */
    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody Map<String, String> request,
                                            @RequestHeader("Authorization") String authHeader) {
        try {
            String oldPassword = request.get("oldPassword");
            String newPassword = request.get("newPassword");
            
            if (oldPassword == null || newPassword == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "参数不完整"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            agentService.changePassword(agentId, oldPassword, newPassword);
            
            return ResponseEntity.ok(Map.of("message", "密码修改成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 激活码管理 ====================
    
    /**
     * 生成激活码（支持多种码类型）
     * level: 1=高清, 2=超清, 3=超高清, 4=超高帧
     * codeType: 1=普通激活码(默认), 2=升级码, 3=日试用码, 4=OTG码(OTG-1~4), 5=SRT码, 6=OTG升级码(OTG-2~4)
     * 注意：升级码只能生成level 2-4，因为不需要升级到level 1
     */
    @PostMapping("/codes/generate")
    public ResponseEntity<?> generateCodes(@RequestBody Map<String, Object> request,
                                           @RequestHeader("Authorization") String authHeader) {
        try {
            Integer count = Integer.parseInt(request.get("count").toString());
            Integer codeType = request.get("codeType") != null 
                    ? Integer.parseInt(request.get("codeType").toString()) : 1;
            // SRT码(5) 与等级正交，level 可不传（服务端固定钉成 1）；OTG码(4) = OTG-1~OTG-4，必须带等级
            boolean levelless = codeType == ActivationCode.CODE_TYPE_SRT_FULL;
            Integer level = request.get("level") != null
                    ? Integer.parseInt(request.get("level").toString())
                    : (levelless ? 1 : null);
            if (level == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "缺少等级参数"));
            }
            
            if (codeType < 1 || codeType > 6) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的码类型，有效值: 1=普通激活码, 2=升级码, 3=日试用码, 4=OTG码(OTG-1~4), 5=SRT码, 6=OTG升级码(OTG-2~4)"));
            }
            
            // 升级码只能是level 2-5（因为level 1是最低等级，不需要升级到它）；OTG码只有 OTG-1~4，OTG升级码只有 OTG-2~4
            int maxLevel = ActivationCode.isOtgType(codeType) ? 4 : com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL;
            if (codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE) {
                if (level < 2 || level > maxLevel) {
                    return ResponseEntity.badRequest().body(Map.of("error", "OTG升级码等级无效，有效值: 2=OTG-2升级码, 3=OTG-3升级码, 4=OTG-4升级码"));
                }
            } else if (codeType == 2) {
                if (level < 2 || level > maxLevel) {
                    return ResponseEntity.badRequest().body(Map.of("error", "升级码等级无效，有效值: 2=超清升级码, 3=超高清升级码, 4=超高帧升级码, 5="
                            + Agent.getUpgradeLevelName(5)));
                }
            } else if (!levelless) {
                if (level < 1 || level > maxLevel) {
                    return ResponseEntity.badRequest().body(Map.of("error", "无效的等级，有效值: 1~" + maxLevel));
                }
            }
            
            if (count < 1 || count > 100) {
                return ResponseEntity.badRequest().body(Map.of("error", "生成数量必须在1-100之间"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            List<String> codes = activationService.generateCodes(agentId, level, codeType, count);
            
            Map<String, Object> response = new HashMap<>();
            response.put("codes", codes);
            response.put("count", codes.size());
            response.put("level", level);
            response.put("levelName", Agent.getLevelName(level));
            response.put("codeType", codeType);
            response.put("codeTypeName", getCodeTypeName(codeType, level));
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取码类型名称
     * @param codeType 码类型
     * @param level 等级（仅升级码需要）
     */
    private String getCodeTypeName(Integer codeType, Integer level) {
        switch (codeType) {
            case 1: return "普通激活码";
            case 2: return Agent.getUpgradeLevelName(level); // 超清/超高清/超高帧升级码
            case 3: return "日试用码";
            case 4: return "OTG-" + level + "码";
            case 5: return "SRT码";
            case 6: return Agent.getOtgUpgradeName(level);
            default: return "未知";
        }
    }
    
    /**
     * 获取我的激活码列表。条件见 AgentSearchQuery：status 状态 / level 等级 / type 码类型（可多个）/ keyword / sub / 时间
     *   （timeField：created 生成 / activated 使用 / expire 过期）…
     * level = 首次开通的等级，主人升级、移机后也不变；没选码类型时不含升级码。每张码带 levelPath（升级路径，见 LevelPathService）。
     */
    @GetMapping("/codes")
    public ResponseEntity<?> getMyCodes(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            AgentSearchQuery q = AgentSearchQuery.of(params);
            Page<ActivationCode> codes = activationCodeRepository.findAll(
                    AgentSearchSpecifications.codes(agentId, q), AgentLogService.newest(page, size));
            levelPathService.fill(codes.getContent());
            Map<Long, User> users = new HashMap<>();
            List<Long> userIds = codes.getContent().stream().map(ActivationCode::getUsedByUserId).filter(java.util.Objects::nonNull).distinct().toList();
            if (!userIds.isEmpty()) for (User u : userRepository.findAllById(userIds)) users.put(u.getId(), u);
            for (ActivationCode c : codes.getContent()) {
                User u = c.getUsedByUserId() == null ? null : users.get(c.getUsedByUserId());
                if (u != null) {
                    c.setUsedByNickname(u.getNickname());
                    c.setUsedByRemark(u.getRemark());
                    c.setUsedByOwnerRemark(u.getMemberOwnerRemark());
                }
            }
            return ResponseEntity.ok(codes);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /** 日志统计（仪表盘）：某段时间、某个工号各项操作有多少条。from / to 可以精确到分，sub = 工号，见 AgentSearchQuery */
    @GetMapping("/log-stats")
    public ResponseEntity<?> getLogStats(@RequestParam Map<String, String> params, @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.stats(getAgentIdFromToken(authHeader), params));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取我的激活记录（显示昵称而非用户名）。搜索条件见 AgentSearchQuery，type = 码类型
     */
    @GetMapping("/activation-logs")
    public ResponseEntity<?> getMyActivationLogs(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.activationLogs(getAgentIdFromToken(authHeader), AgentSearchQuery.of(params), page, size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取我的配额变动记录。type = 配额类型（可多个），status = in 增加 / out 扣减
     */
    @GetMapping("/quota-logs")
    public ResponseEntity<?> getMyQuotaLogs(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.quotaLogs(getAgentIdFromToken(authHeader), AgentSearchQuery.of(params), page, size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 移机码管理 ====================
    
    /**
     * 生成移机码
     */
    @PostMapping("/transfer-codes/generate")
    public ResponseEntity<?> generateTransferCodes(@RequestBody Map<String, Object> request,
                                                   @RequestHeader("Authorization") String authHeader) {
        try {
            Integer count = Integer.parseInt(request.get("count").toString());
            
            if (count < 1 || count > 100) {
                return ResponseEntity.badRequest().body(Map.of("error", "生成数量必须在1-100之间"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            List<String> codes = transferService.generateTransferCodes(agentId, count);
            
            Map<String, Object> response = new HashMap<>();
            response.put("codes", codes);
            response.put("count", codes.size());
            response.put("type", "移机码");
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取我的移机码列表
     */
    @GetMapping("/transfer-codes")
    public ResponseEntity<?> getMyTransferCodes(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Pageable pageable = PageRequest.of(page, size);
            Page<TransferCode> codes = transferService.getAgentTransferCodes(agentId, status, pageable);
            return ResponseEntity.ok(codes);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 执行移机操作（使用移机码）
     */
    @PostMapping("/transfer")
    public ResponseEntity<?> doTransfer(@RequestBody Map<String, Object> request,
                                        @RequestHeader("Authorization") String authHeader,
                                        HttpServletRequest httpRequest) {
        try {
            String code = str(request.get("code"));
            String usernameA = str(request.get("usernameA"));
            String usernameB = str(request.get("usernameB"));
            boolean carryTraffic = carryTraffic(request);
            
            if (code == null || usernameA == null || usernameB == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "参数不完整"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = transferService.transferByAgent(
                    agentId, code, usernameA, usernameB, ipAddress, carryTraffic);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /** 移机前预览两个账号（平台 / 机型 / 会员等级 / 到期时间 / 备注），a、b = 昵称或账号；没开全网移机时别的代理的用户不给详情 */
    @GetMapping("/transfer/preview")
    public ResponseEntity<?> previewTransfer(@RequestParam(required = false) String a,
                                             @RequestParam(required = false) String b,
                                             @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(transferService.previewTransfer(getAgentIdFromToken(authHeader), a, b));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 直接移机（自动消耗移机配额，不需要预生成移机码）
     * 代理只能移自己的用户和无代理的用户
     */
    @PostMapping("/transfer/direct")
    public ResponseEntity<?> doTransferDirect(@RequestBody Map<String, Object> request,
                                              @RequestHeader("Authorization") String authHeader,
                                              HttpServletRequest httpRequest) {
        try {
            String usernameA = str(request.get("usernameA"));
            String usernameB = str(request.get("usernameB"));
            String remark = str(request.get("remark"));
            String remarkA = str(request.get("remarkA"));
            String remarkB = str(request.get("remarkB"));
            String ownerRemark = str(request.get("ownerRemark"));   // 变更账号所属人；不传 / 空 = 跟着会员原样移过去
            boolean carryTraffic = carryTraffic(request);
            
            if (usernameA == null || usernameB == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "参数不完整，需要usernameA和usernameB"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = transferService.transferDirectByAgent(
                    agentId, usernameA, usernameB, remark, ipAddress, carryTraffic, remarkA, remarkB, ownerRemark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取移机日志（显示昵称而非用户名）。条件对移出、移入两个账号都算
     */
    @GetMapping("/transfer-logs")
    public ResponseEntity<?> getMyTransferLogs(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.transferLogs(getAgentIdFromToken(authHeader), AgentSearchQuery.of(params), page, size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * §59 移机记录（账本）：查询某用户所在的完整移机链条（全网），受「移机记录查看权限」控制。
     * GET /api/agent/members/{userId}/transfer-chain
     */
    @GetMapping("/members/{userId}/transfer-chain")
    public ResponseEntity<?> getMemberTransferChain(@PathVariable Long userId,
                                                    @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!agent.getCanViewTransferLog()) {
                return ResponseEntity.status(403).body(Map.of("error", "无移机记录查看权限"));
            }
            // 没开「移机记录」全网权限的只能看自己名下会员的
            if (!agent.getCanViewAllTransferLog()) {
                User user = userRepository.findById(userId)
                        .orElseThrow(() -> new RuntimeException("用户不存在"));
                memberOwnership.checkMemberOp(agentId, user, false, "查看移机记录");
            }
            return ResponseEntity.ok(transferService.getTransferChain(userId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 会员管理 ====================
    
    /**
     * 获取我管理的会员列表（通过我的激活码激活的用户）
     * 返回数据不包含 username 字段
     * §56.32：无「搜索会员」权限时拒绝 keyword；无「查看会员密码」权限时抹掉明文密码字段；
     *         每行回填 dailyTrialCount（该会员累计使用的日试用码次数，「日使用次数」列用）
     * 搜索条件见 AgentSearchQuery：没写关键词 = 自己名下；写了 = 昵称 / 账号 / 6 位以上的设备号，有全网权限搜全网，没有只搜名下和没开通 / 已到期的；备注只在名下搜
     */
    @GetMapping("/members")
    public ResponseEntity<?> getMyMembers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam Map<String, String> params,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            AgentSearchQuery q = AgentSearchQuery.of(params);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            
            // §58 搜索是基本功能不再要权限（§56.32 canSearchMembers 弃用）；
            //     反过来「会员列表」（无 keyword 浏览自己的全部会员）需要「会员列表」权限
            boolean hasKeyword = q.keyword() != null || q.userId() != null;
            if (!hasKeyword && !agent.getCanViewMemberList()) {
                return ResponseEntity.badRequest().body(Map.of("error", "您没有查看会员列表的权限，请使用搜索"));
            }
            
            Page<User> members = userRepository.findAll(AgentSearchSpecifications.members(agentId, q, com.example.aidevicecontrol.security.SubAccountPerms.canSearchAll(agent)), AgentLogService.newest(page, size));
            
            // 转换为 DTO，不包含 username
            Page<com.example.aidevicecontrol.dto.AgentMemberDTO> dtoPage = members.map(
                    com.example.aidevicecontrol.dto.AgentMemberDTO::fromUser
            );
            
            // §56.32 无查看密码权限 → 明文密码字段一律抹掉（服务端强制，非只靠前端隐藏）
            boolean canViewPwd = agent.getCanViewMemberPassword();
            // §127 默认只给「本代理激活码开通的会员」返回密码（§58 搜索是全网的，搜出来的别人的会员不给）；
            //   总后台开了「查看全部会员密码」才不限归属
            boolean canViewAllPwd = agent.getCanViewAllMemberPassword();
            // 「重置设备覆盖 / 重置芯片 / 退出程序」按 permResetOverride 范围（1 名下 / 2 全网）回填每行能不能操作
            boolean deviceOpsOwnOnly = agent.getPermResetOverride() == 1;
            java.util.Set<Long> ownMemberIds = new java.util.HashSet<>();
            Map<Long, ActivationCode> codesById = new HashMap<>();   // 每行会员当前的开通码：归属、开通方式、谁开通的
            List<Long> codeIds = members.getContent().stream()
                    .map(User::getActivationCodeId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
            if (!codeIds.isEmpty()) {
                for (ActivationCode c : activationCodeRepository.findAllById(codeIds)) codesById.put(c.getId(), c);
            }
            if ((canViewPwd && !canViewAllPwd) || deviceOpsOwnOnly) {
                for (User u : members.getContent()) {
                    ActivationCode c = u.getActivationCodeId() == null ? null : codesById.get(u.getActivationCodeId());
                    // 过户出去的不算自己的（原来开通它的代理不能再看密码），过户进来的算
                    if (com.example.aidevicecontrol.service.MemberOwnership.ownedBy(agentId, u, c)) ownMemberIds.add(u.getId());
                }
            }
            
            // §56.32 批量统计每个会员已使用的日试用码次数（一条 GROUP BY，不逐行查）
            List<Long> userIds = dtoPage.getContent().stream()
                    .map(com.example.aidevicecontrol.dto.AgentMemberDTO::getId)
                    .toList();
            Map<Long, Long> trialCounts = new HashMap<>();
            if (!userIds.isEmpty()) {
                for (Object[] row : activationCodeRepository.countDailyTrialByUserIds(userIds)) {
                    trialCounts.put((Long) row[0], (Long) row[1]);
                }
            }
            
            // 重置密码 / 备注 / 封禁 / 移机记录：基础开关 +（这一项的全网开关 或 会员在自己名下）逐行回填，
            //   代理面板据此显示按钮；接口里还会再校验一次。名下口径 = MemberOwnership（比上面查密码的多算「用过本代理 SRT码」）
            boolean allGlobal = agent.getCanResetAllMembers() && agent.getCanRemarkAllMembers()
                    && agent.getCanBanAllMembers() && agent.getCanViewAllTransferLog() && agent.getCanUpgradeAllMembers();
            Map<Long, String> staffNames = subAccountService.staffNames(members.getContent());   // 过户过的现在归谁
            Map<Long, User> usersById = new HashMap<>();
            for (User u : members.getContent()) usersById.put(u.getId(), u);
            
            for (com.example.aidevicecontrol.dto.AgentMemberDTO dto : dtoPage.getContent()) {
                boolean showPwd = canViewPwd && (canViewAllPwd || ownMemberIds.contains(dto.getId()));
                if (!showPwd) {
                    dto.setPasswordPlain(null);
                    dto.setSecondaryPasswordPlain(null);
                }
                dto.setCanViewPassword(showPwd);
                dto.setCanDeviceOps(AgentDeviceUserController.canDeviceOps(agent, ownMemberIds.contains(dto.getId())));
                boolean own = allGlobal || ownMemberIds.contains(dto.getId())
                        || memberOwnership.isOwn(agentId, usersById.get(dto.getId()));
                dto.setCanResetPassword(agent.getCanResetMembers() && (agent.getCanResetAllMembers() || own));
                dto.setCanRemark(agent.getCanRemarkMembers() && (agent.getCanRemarkAllMembers() || own));
                dto.setCanBan(agent.getCanBanMembers() && (agent.getCanBanAllMembers() || own));
                dto.setCanViewTransferLog(agent.getCanViewTransferLog() && (agent.getCanViewAllTransferLog() || own));
                boolean upGlobal = agent.getCanUpgradeAllMembers() || own;
                dto.setCanUpgrade(agent.getCanUpgradeMembers() && upGlobal);
                dto.setCanChangeLevel(agent.getCanChangeMemberLevel() && upGlobal);
                if (com.example.aidevicecontrol.service.AgentTransferService.canTransfer(agent)) {
                    User m = usersById.get(dto.getId());
                    boolean mine = memberOwnership.isOwn(agentId, m);
                    dto.setCanTransferOwner(mine || (agent.getPermOwnerTransferAll() && com.example.aidevicecontrol.service.AgentTransferService.openedOnce(m)));
                    dto.setTransferForeign(!mine);
                }
                dto.setDailyTrialCount(trialCounts.getOrDefault(dto.getId(), 0L));
                // 怎么开通的 / 谁开通的：只有用本代理的码开通的才给看
                User u = usersById.get(dto.getId());
                // 昵称搜的是全网：别的代理名下的会员，账号所属人不给看（开了备注 / 升级全网权限的可以）
                if (!own && (u.getActivationCodeId() != null || u.getOwnerAgentId() != null) && !agent.getCanRemarkAllMembers() && !agent.getCanUpgradeAllMembers()) {
                    dto.hideOwnerRemark();
                }
                if (u.getOwnerSubAccountId() != null && memberOwnership.isOwn(agentId, u)) dto.setHeldBy(staffNames.get(u.getOwnerSubAccountId()));
                // 日试用：没开通的、会员都能开；正在日试用 / 已是原画质 / 别的代理名下的会员不能（MemberService 里还会再校验）
                dto.setCanDailyTrial(memberService.dailyTrialBlockReason(agent, u) == null);
                ActivationCode c = u.getActivationCodeId() == null ? null : codesById.get(u.getActivationCodeId());
                if (c != null && agentId.equals(c.getAgentId())) {
                    dto.setOpenCodeType(c.getCodeType());
                    dto.setOpenLevel(c.getLevel());
                    dto.setOpenedBy(AgentLogService.openerOf(c));
                }
            }
            
            return ResponseEntity.ok(dtoPage);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改会员等级（需要激活码，改为试用不需要）
     * level: 0=试用, 1=标清, 2=高清, 3=超清, 4=4K
     */
    @PostMapping("/members/{userId}/change-level")
    public ResponseEntity<?> changeMemberLevel(@PathVariable Long userId,
                                               @RequestBody Map<String, Object> request,
                                               @RequestHeader("Authorization") String authHeader,
                                               HttpServletRequest httpRequest) {
        try {
            Integer newLevel = Integer.parseInt(request.get("level").toString());
            String activationCode = (String) request.get("activationCode");
            
            if (newLevel < 0 || newLevel > com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的等级，有效值: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧, 5="
                        + com.example.aidevicecontrol.util.LevelNames.level5()));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.changeLevelByAgent(
                    agentId, userId, newLevel, activationCode, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取会员变更日志（显示昵称而非用户名）。type = 变更类型，level = 变更后的等级
     */
    @GetMapping("/member-change-logs")
    public ResponseEntity<?> getMyMemberChangeLogs(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.memberChangeLogs(getAgentIdFromToken(authHeader), AgentSearchQuery.of(params), page, size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 搜索用户（用于后台激活/后台升级）
     * 通过昵称搜索
     * §58：全网搜索（不限归属代理）；响应补 activationExpireAt + dailyTrialCount（日使用次数）
     */
    @GetMapping("/members/search")
    public ResponseEntity<?> searchUser(@RequestParam String nickname,
                                        @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            User user = memberService.searchUserByNicknameForAgent(agentId, nickname);
            
            if (user == null) {
                return ResponseEntity.ok(Map.of(
                        "found", false,
                        "message", "未找到该用户"
                ));
            }
            
            Map<String, Object> result = new HashMap<>();
            result.put("found", true);
            result.put("id", user.getId());
            result.put("nickname", user.getNickname());
            result.put("deviceId", user.getDeviceId());
            result.put("activated", user.getActivated());
            result.put("activationLevel", user.getActivationLevel());
            result.put("activationLevelName", user.getActivationLevelName());
            result.put("activationExpireAt", user.getActivationExpireAt());
            result.put("trialCardExpireAt", user.trialCardShownUntil());
            result.put("trialFreeUntil", user.trialFreeShownUntil());
            // 能不能开日试用：空 = 能，否则是原因（正在日试用、已是原画质、在别的代理名下）
            String trialBlock = memberService.dailyTrialBlockReason(
                    agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在")), user);
            result.put("dailyTrialBlock", trialBlock);
            result.put("canDailyTrial", trialBlock == null);
            // 这里搜的是全网：账号所属人只给看能续费的（自己名下 / 没归属 / 开了升级全网，开通页预填用），别的代理的客户不给看
            if (memberOwnership.isOwn(agentId, user) || memberOwnership.isUnowned(user)
                    || agentRepository.findById(agentId).map(Agent::getCanUpgradeAllMembers).orElse(false)) {
                result.put("ownerRemark", user.getMemberOwnerRemark());
            }
            result.put("banned", user.isBanned());
            result.put("createdAt", user.getCreatedAt());
            
            // §58 日使用次数（该用户累计使用的日试用码张数，与会员列表同口径）
            long dailyTrialCount = 0L;
            for (Object[] row : activationCodeRepository.countDailyTrialByUserIds(java.util.List.of(user.getId()))) {
                dailyTrialCount = (Long) row[1];
            }
            result.put("dailyTrialCount", dailyTrialCount);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 后台激活用户（直接选择等级，自动消耗配额）
     * 
     * 请求参数:
     * - userId: 用户ID（必填）
     * - level: 激活等级 1=高清, 2=超清, 3=超高清, 4=超高帧（必填）
     * - codeType: 码类型 1=普通激活码(1年), 3=日试用码(1天)（可选，默认1）
     * - remark: 备注（可选）
     * - ownerRemark: 账号所属人备注（必填，跟着会员走）
     */
    @PostMapping("/members/activate")
    public ResponseEntity<?> activateUser(@RequestBody Map<String, Object> request,
                                          @RequestHeader("Authorization") String authHeader,
                                          HttpServletRequest httpRequest) {
        try {
            Long userId = null;
            if (request.get("userId") != null) {
                userId = Long.parseLong(request.get("userId").toString());
            }
            Integer level = null;
            if (request.get("level") != null) {
                level = Integer.parseInt(request.get("level").toString());
            }
            Integer codeType = 1;  // 默认普通激活码
            if (request.get("codeType") != null) {
                codeType = Integer.parseInt(request.get("codeType").toString());
            }
            String remark = request.get("remark") != null ? request.get("remark").toString() : null;
            String ownerRemark = request.get("ownerRemark") != null ? request.get("ownerRemark").toString() : null;
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (level == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "激活等级不能为空"));
            }
            if (!com.example.aidevicecontrol.util.LevelNames.isValidLevel(level)) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的等级，有效值: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5="
                        + com.example.aidevicecontrol.util.LevelNames.level5()));
            }
            if (codeType != 1 && codeType != 3) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的码类型，有效值: 1=普通激活码(1年), 3=日试用码(1天)"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.activateByAgentWithLevel(agentId, userId, level, codeType, remark, ownerRemark, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 封禁/解封用户
     * 只能操作自己码激活的用户
     */
    @PostMapping("/members/{userId}/toggle-ban")
    public ResponseEntity<?> toggleBan(@PathVariable Long userId,
                                       @RequestBody Map<String, Object> request,
                                       @RequestHeader("Authorization") String authHeader,
                                       HttpServletRequest httpRequest) {
        try {
            Boolean ban = (Boolean) request.get("ban");
            String reason = (String) request.get("reason");
            
            if (ban == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "ban参数不能为空"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.toggleBanByAgent(agentId, userId, ban, reason, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 重置用户密码：代理必须输入新密码 {newPassword}（一级密码和二级密码都重置为它）
     */
    @PostMapping("/members/{userId}/reset-password")
    public ResponseEntity<?> resetMemberPassword(@PathVariable Long userId,
                                                  @RequestBody(required = false) Map<String, String> request,
                                                  @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            // §56.32 无「重置会员」权限 → 拒绝（前端按钮也已隐藏，这里是兜底）
            Agent opAgent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!opAgent.getCanResetMembers()) {
                return ResponseEntity.badRequest().body(Map.of("error", "您没有重置会员的权限"));
            }
            String newPassword = request != null ? request.get("newPassword") : null;
            memberService.resetMemberPasswordByAgent(agentId, userId, newPassword);
            return ResponseEntity.ok(Map.of("message", "密码重置成功，新密码为 " + newPassword.trim()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置用户备注（代理后台）
     * POST /api/agent/members/{userId}/set-remark
     * Body: { "remark": "备注内容" }
     */
    @PostMapping("/members/{userId}/set-remark")
    public ResponseEntity<?> setMemberRemark(@PathVariable Long userId,
                                             @RequestBody Map<String, String> request,
                                             @RequestHeader("Authorization") String authHeader) {
        try {
            String remark = request.get("remark");
            Long agentId = getAgentIdFromToken(authHeader);
            
            // 备注按「备注」权限开关放行；12-02 起没开「备注」全网权限的只能备注自己名下的会员
            Agent opAgent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!opAgent.getCanRemarkMembers()) {
                return ResponseEntity.badRequest().body(Map.of("error", "您没有设置会员备注的权限"));
            }
            
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            memberOwnership.checkMemberOp(agentId, user, opAgent.getCanRemarkAllMembers(), "备注");
            
            user.setRemark(remark);
            userRepository.save(user);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("userId", userId);
            result.put("remark", remark);
            result.put("message", "备注设置成功");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改账号所属人备注（跟着会员走的那个），权限和范围跟「备注」一样
     * POST /api/agent/members/{userId}/set-owner-remark
     * Body: { "ownerRemark": "..." }
     */
    @PostMapping("/members/{userId}/set-owner-remark")
    public ResponseEntity<?> setMemberOwnerRemark(@PathVariable Long userId,
                                                  @RequestBody Map<String, String> request,
                                                  @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent opAgent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!opAgent.getCanRemarkMembers()) {
                return ResponseEntity.badRequest().body(Map.of("error", "您没有设置会员备注的权限"));
            }
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            memberOwnership.checkMemberOp(agentId, user, opAgent.getCanRemarkAllMembers(), "备注");
            return ResponseEntity.ok(memberService.setOwnerRemark(user, request.get("ownerRemark")));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 过户前核对：把输入的帐户（二级代理或子帐户）查出来给操作人确认，不会改任何东西
     * GET /api/agent/members/{userId}/owner-transfer?account=对方帐户
     */
    @GetMapping("/members/{userId}/owner-transfer")
    public ResponseEntity<?> previewOwnerTransfer(@PathVariable Long userId, @RequestParam String account,
                                                  @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            var target = agentTransferService.checkByAgent(agentId, userId, account);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("username", target.username());
            result.put("nickname", target.nickname());
            result.put("subAccount", target.sub() != null);
            result.put("agentName", target.agentName());                          // 对方是子帐户时，它属于哪个二级代理
            result.put("sameAgent", agentId.equals(target.agent().getId()));      // 在自己名下的子帐户之间换，会员没有出去
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 过户：把自己名下的会员转给另一个二级代理，或者某个子帐户
     * POST /api/agent/members/{userId}/owner-transfer
     * Body: { "account": "对方帐户，二级代理或子帐户", "remark": "可不填" }
     */
    @PostMapping("/members/{userId}/owner-transfer")
    public ResponseEntity<?> ownerTransfer(@PathVariable Long userId, @RequestBody Map<String, String> request,
                                           @RequestHeader("Authorization") String authHeader,
                                           HttpServletRequest httpRequest) {
        try {
            com.example.aidevicecontrol.entity.AgentTransferLog log = agentTransferService.transferByAgent(
                    getAgentIdFromToken(authHeader), userId, request.get("account"), getClientIp(httpRequest), request.get("remark"));
            return ResponseEntity.ok(Map.of("success", true, "message", "已过户给「" + log.getToAgentName() + "」"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 使用升级码升级用户
     * 
     * 请求参数:
     * - userId: 用户ID（必填）
     * - upgradeCode: 升级码（必填）
     */
    @PostMapping("/members/upgrade-with-code")
    public ResponseEntity<?> upgradeWithCode(@RequestBody Map<String, Object> request,
                                             @RequestHeader("Authorization") String authHeader,
                                             HttpServletRequest httpRequest) {
        try {
            Long userId = null;
            if (request.get("userId") != null) {
                userId = Long.parseLong(request.get("userId").toString());
            }
            String upgradeCode = (String) request.get("upgradeCode");
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (upgradeCode == null || upgradeCode.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "升级码不能为空"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.upgradeByAgentWithCode(agentId, userId, upgradeCode, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 后台直接升级用户（消耗升级码配额）
     * 
     * 请求参数:
     * - userId: 用户ID（必填）
     * - level: 目标等级 1=高清, 2=超清, 3=超高清, 4=超高帧（必填）
     */
    @PostMapping("/members/upgrade")
    public ResponseEntity<?> upgradeUser(@RequestBody Map<String, Object> request,
                                         @RequestHeader("Authorization") String authHeader,
                                         HttpServletRequest httpRequest) {
        try {
            Long userId = null;
            if (request.get("userId") != null) {
                userId = Long.parseLong(request.get("userId").toString());
            }
            Integer level = null;
            if (request.get("level") != null) {
                level = Integer.parseInt(request.get("level").toString());
            }
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (level == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "目标等级不能为空"));
            }
            if (!com.example.aidevicecontrol.util.LevelNames.isValidLevel(level)) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的等级，有效值: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5="
                        + com.example.aidevicecontrol.util.LevelNames.level5()));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.upgradeByAgentWithLevel(agentId, userId, level, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 辅助方法 ====================
    
    private Long getAgentIdFromToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            return agentRepository.findByUsername(username)
                    .map(Agent::getId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
        }
        throw new RuntimeException("无效的token");
    }
    
    /** 请求体里取字符串（移机接口 body 改成 Map<String,Object> 后用） */
    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    /** 移机「流量跟随」：不传按跟随 */
    private boolean carryTraffic(Map<String, Object> request) {
        Object v = request.get("carryTraffic");
        return !Boolean.FALSE.equals(v) && !"false".equalsIgnoreCase(String.valueOf(v));
    }

    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多个代理时，取第一个
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
    
    // ==================== PC端激活码管理（代理后台） ====================
    
    /**
     * 获取PC端激活码配置
     */
    @GetMapping("/pc-codes/config")
    public ResponseEntity<?> getPcCodeConfig() {
        return ResponseEntity.ok(pcActivationService.getConfig());
    }
    
    /**
     * 获取代理的PC端激活码统计
     */
    @GetMapping("/pc-codes/stats")
    public ResponseEntity<?> getPcCodeStats(@RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            return ResponseEntity.ok(pcActivationService.getAgentCodeStats(agentId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 生成PC端激活码（代理用）
     * 
     * @param level 等级: 1=豪华版, 2=至尊版
     * @param count 数量
     * @param durationMonths 自定义时长（月），不传则使用默认值
     */
    @PostMapping("/pc-codes/generate")
    public ResponseEntity<?> generatePcCodes(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Integer level = (Integer) request.get("level");
            Integer count = (Integer) request.get("count");
            Integer durationMonths = (Integer) request.get("durationMonths");
            
            if (level == null || level < 1 || level > 2) {
                return ResponseEntity.badRequest().body(Map.of("error", "等级必须是1(豪华版)或2(至尊版)"));
            }
            if (count == null || count < 1 || count > 100) {
                return ResponseEntity.badRequest().body(Map.of("error", "数量必须在1-100之间"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            String agentUsername = getAgentUsernameFromToken(authHeader);
            
            var codes = pcActivationService.generateCodes(level, count, durationMonths, agentId, agentUsername);
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "count", codes.size(),
                "codes", codes.stream().map(c -> Map.of(
                    "id", c.getId(),
                    "code", c.getCode(),
                    "level", c.getLevel(),
                    "levelName", c.getLevelName(),
                    "durationMonths", c.getDurationMonths(),
                    "expireAt", c.getExpireAt()
                )).toList(),
                "message", "生成成功"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询代理的PC端激活码列表
     */
    @GetMapping("/pc-codes")
    public ResponseEntity<?> getPcCodes(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Pageable pageable = PageRequest.of(page, size);
            
            Page<?> codes;
            if (keyword != null && !keyword.isEmpty()) {
                // 支持按激活码或使用者昵称/账号搜索（限制为本代理的码）
                codes = pcActivationService.searchCodesByAgent(agentId, keyword, pageable);
            } else {
                codes = pcActivationService.getCodesByAgent(agentId, level, status, pageable);
            }
            
            return ResponseEntity.ok(Map.of(
                "content", codes.getContent(),
                "totalElements", codes.getTotalElements(),
                "totalPages", codes.getTotalPages(),
                "size", codes.getSize(),
                "number", codes.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询代理的PC端激活日志。type = 操作类型（可多个），level = 操作后的等级
     */
    @GetMapping("/pc-codes/logs")
    public ResponseEntity<?> getPcCodeLogs(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(agentLogService.pcLogs(getAgentIdFromToken(authHeader), AgentSearchQuery.of(params), page, size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 旧版：搜索PC端用户（设备级，保留兼容）
     * @deprecated 请使用 /pc-codes/search-user（账号级）
     */
    @Deprecated
    @GetMapping("/pc-codes/search-device")
    public ResponseEntity<?> searchPcDevice(
            @RequestParam String keyword,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            
            // 搜索VIP_CONTROL用户（通过昵称或账号）
            List<User> users = userRepository.findAll().stream()
                    .filter(u -> u.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_CONTROL)
                    .filter(u -> {
                        String kw = keyword.toLowerCase();
                        boolean matchNickname = u.getNickname() != null && u.getNickname().toLowerCase().contains(kw);
                        boolean matchUsername = u.getUsername() != null && u.getUsername().toLowerCase().contains(kw);
                        return matchNickname || matchUsername;
                    })
                    .limit(20)
                    .collect(java.util.stream.Collectors.toList());
            
            List<Map<String, Object>> result = users.stream().map(user -> {
                Map<String, Object> map = new HashMap<>();
                map.put("userId", user.getId());
                map.put("nickname", user.getNickname());
                // 不返回设备号，仅内部使用
                
                // 通过用户的lastPcDeviceId查找设备激活信息
                String deviceId = user.getLastPcDeviceId();
                if (deviceId != null && !deviceId.isEmpty()) {
                    pcDeviceActivationRepository.findByPcDeviceId(deviceId).ifPresent(device -> {
                        map.put("activationLevel", device.getActivationLevel());
                        map.put("activationLevelName", device.getActivationLevelName());
                        map.put("activationExpireAt", device.getActivationExpireAt());
                        map.put("supremeValid", device.isSupremeValid());
                    });
                }
                
                // 如果没有设备记录，显示默认值
                if (!map.containsKey("activationLevel")) {
                    map.put("activationLevel", 1);
                    map.put("activationLevelName", "豪华版");
                    map.put("activationExpireAt", null);
                    map.put("supremeValid", false);
                }
                
                return map;
            }).collect(java.util.stream.Collectors.toList());
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 旧版：代理直接升级PC端设备至至尊版（设备级，消耗配额，保留兼容）
     * @deprecated 请使用 /pc-codes/upgrade-user（账号级）
     *
     * 请求参数:
     * - userId: 用户ID（必填）
     * - durationMonths: 时长（月），不传则使用默认值
     */
    @Deprecated
    @PostMapping("/pc-codes/upgrade-device")
    public ResponseEntity<?> upgradePcDevice(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long userId = null;
            if (request.get("userId") != null) {
                userId = Long.parseLong(request.get("userId").toString());
            }
            Integer durationMonths = null;
            if (request.get("durationMonths") != null) {
                durationMonths = Integer.parseInt(request.get("durationMonths").toString());
            }
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            
            // 查找用户
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            
            // 获取用户关联的设备号
            String pcDeviceId = user.getLastPcDeviceId();
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "该用户尚未使用PC端登录过，无法升级"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            
            Map<String, Object> result = pcActivationService.agentUpgradePcDevice(agentId, pcDeviceId, durationMonths);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 搜索PC端账号（账号级：代理按账号升级PC等级用）
     * 通过昵称或账号搜索 VIP_CONTROL 用户，返回账号级PC等级信息
     */
    @GetMapping("/pc-codes/search-user")
    public ResponseEntity<?> searchPcUser(
            @RequestParam String keyword,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            
            if (keyword.isBlank()) return ResponseEntity.ok(List.of());
            List<User> users = userRepository.findAll(AgentSearchSpecifications.pcUsers(agentId,
                    AgentSearchQuery.of(Map.of("keyword", keyword, "keywordField", "nickname")), false), AgentLogService.newest(0, 20)).getContent();
            
            List<Map<String, Object>> result = users.stream().map(this::pcUserRow).toList();
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * PC 账号列表（分页，带搜索条件，见 AgentSearchQuery）。没写关键词 = 自己开通 / 操作过的；写了 = 昵称 / 账号搜全网。
     * level：2 至尊版 / 1 豪华版；status：valid 至尊版有效 / expired 已过期 / original 开了 PC原画质；
     * timeField：created 注册 / activated 开通 / expire 到期 / login 最近登录。
     * 备注、设备号、开通时间只有自己开通 / 操作过的才返回；密码按 permPcPassword（0 无 / 1 名下 / 2 全网）返回。
     */
    @GetMapping("/pc-codes/users")
    public ResponseEntity<?> getPcUsers(
            @RequestParam Map<String, String> params,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
            int pwdScope = agent.getPermPcPassword();
            Page<User> users = userRepository.findAll(AgentSearchSpecifications.pcUsers(agentId, AgentSearchQuery.of(params),
                            com.example.aidevicecontrol.security.SubAccountPerms.canSearchAll(agent)),
                    AgentLogService.newest(page, size));
            java.util.Set<Long> own = new java.util.HashSet<>();
            if (!users.isEmpty()) {
                List<Long> ids = users.getContent().stream().map(User::getId).toList();
                Long self = com.example.aidevicecontrol.security.SubAccountContext.ownOnlySubId(agentId);
                own.addAll(self != null ? com.example.aidevicecontrol.service.PcActivationService.staffOwned(pcActivationLogRepository, agentId, self, users.getContent())
                        : pcActivationLogRepository.findOperatedUserIds(agentId, ids));
                List<Long> codeIds = self != null ? List.of() : users.getContent().stream().map(User::getPcActivationCodeId).filter(java.util.Objects::nonNull).distinct().toList();
                java.util.Set<Long> ownCodes = new java.util.HashSet<>();
                if (!codeIds.isEmpty()) pcActivationCodeRepository.findAllById(codeIds).stream()
                        .filter(c -> agentId.equals(c.getAgentId())).forEach(c -> ownCodes.add(c.getId()));
                for (User u : users.getContent()) if (ownCodes.contains(u.getPcActivationCodeId())) own.add(u.getId());
            }
            List<Map<String, Object>> content = users.getContent().stream().map(u -> {
                Map<String, Object> m = pcUserRow(u);
                m.put("banned", u.isBanned());
                m.put("own", own.contains(u.getId()));
                if (own.contains(u.getId())) {
                    m.put("remark", u.getRemark());
                    m.put("deviceId", u.getLastPcDeviceId());
                    m.put("pcActivationTime", u.getPcActivationTime());
                    m.put("createdAt", u.getCreatedAt());
                    m.put("lastLoginAt", u.getLastLoginAt());
                }
                putPcPassword(m, u, pwdScope, own.contains(u.getId()));
                return m;
            }).toList();
            return ResponseEntity.ok(Map.of("content", content, "totalElements", users.getTotalElements(),
                    "totalPages", users.getTotalPages(), "size", users.getSize(), "number", users.getNumber()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** PC 账号的密码：没权限的不返回字段。二级密码只有用户在 PC 上开启了才有 */
    static void putPcPassword(Map<String, Object> m, User u, int scope, boolean own) {
        boolean show = scope >= 2 || (scope == 1 && own);
        m.put("canViewPassword", show);
        if (!show) return;
        m.put("passwordPlain", u.getPasswordPlain());
        m.put("secondaryPasswordPlain", u.isPcSecondaryEnabled() ? u.getSecondaryPasswordPlain() : null);
    }

    private Map<String, Object> pcUserRow(User user) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", user.getId());
        map.put("nickname", user.getNickname());
        map.put("pcActivated", user.getPcActivated());
        map.put("pcActivationLevel", user.getPcActivationLevel());
        map.put("pcActivationLevelName", user.getPcActivationLevelName());
        map.put("pcActivationExpireAt", user.getPcActivationExpireAt());
        map.put("pcActivationValid", user.isPcActivationValid());
        map.putAll(com.example.aidevicecontrol.service.PcOriginalService.status(user));
        return map;
    }

    /** 搜索条件「哪个子帐户」的选项。只有二级代理本人能看（子帐户没放行），不要求有管理子帐户的权限 */
    @GetMapping("/sub-account-options")
    public ResponseEntity<?> getSubAccountOptions(@RequestHeader("Authorization") String authHeader) {
        try {
            return ResponseEntity.ok(subAccountService.options(getAgentIdFromToken(authHeader)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    @Autowired
    private com.example.aidevicecontrol.service.PcAccountRenameService pcAccountRenameService;

    /**
     * 修改 PC 账号登录名 / 昵称（可顺带改登录密码），总后台「客户管理 → 权限」开了「修改 PC 账号 / 昵称」才行，全网 PC 账号。
     * POST /api/agent/pc-accounts/{userId}/rename  Body: { newUsername?, newNickname?, newPassword? }
     */
    @PostMapping("/pc-accounts/{userId}/rename")
    public ResponseEntity<?> renamePcAccount(@PathVariable Long userId, @RequestBody Map<String, String> body,
                                             @RequestHeader("Authorization") String authHeader,
                                             HttpServletRequest httpRequest) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!agent.getPermPcRename()) {
                return ResponseEntity.status(403).body(Map.of("error", "您没有修改 PC 账号的权限，请联系总后台开通"));
            }
            pcActivationService.checkStaffScope(agentId, userId, false);
            Map<String, Object> r = new HashMap<>(pcAccountRenameService.rename(userId, body.get("newUsername"),
                    body.get("newNickname"), body.get("newPassword"), null, agentId, agent.getUsername(), getClientIp(httpRequest)));
            r.put("success", true);
            r.put("message", "已修改");
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "修改失败" : e.getMessage()));
        }
    }

    /**
     * 代理直接升级PC端账号至至尊版（账号级，消耗配额）
     * 等级写入账号(User.pc_*)，同一账号在任意设备登录都享受该等级
     */
    @PostMapping("/pc-codes/upgrade-user")
    public ResponseEntity<?> upgradePcUser(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long userId = null;
            if (request.get("userId") != null) {
                userId = Long.parseLong(request.get("userId").toString());
            }
            Integer durationMonths = null;
            if (request.get("durationMonths") != null) {
                durationMonths = Integer.parseInt(request.get("durationMonths").toString());
            }
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            
            Long agentId = getAgentIdFromToken(authHeader);
            
            pcActivationService.checkStaffScope(agentId, userId, true);
            Map<String, Object> result = pcActivationService.agentUpgradePcUser(agentId, userId, durationMonths);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * §59d 代理直接修改PC端账号等级（账号级，不消耗配额，走总后台同一套逻辑）
     * 受「PC端等级修改」权限控制（默认关闭，总后台在客户管理→权限里开通）。
     * POST /api/agent/pc-codes/change-level  Body: { userId, level(1=豪华/2=至尊), durationMonths?, remark? }
     */
    @PostMapping("/pc-codes/change-level")
    public ResponseEntity<?> changePcUserLevel(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!agent.getCanChangePcLevel()) {
                return ResponseEntity.status(403).body(Map.of("error", "您没有PC端等级修改权限，请联系总后台开通"));
            }
            
            Long userId = request.get("userId") != null ? Long.parseLong(request.get("userId").toString()) : null;
            Integer level = request.get("level") != null ? Integer.parseInt(request.get("level").toString()) : null;
            Integer durationMonths = request.get("durationMonths") != null
                    ? Integer.parseInt(request.get("durationMonths").toString()) : null;
            String remark = request.get("remark") != null ? request.get("remark").toString() : null;
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (level == null || level < 1 || level > 2) {
                return ResponseEntity.badRequest().body(Map.of("error", "等级必须是1(豪华版)或2(至尊版)"));
            }
            
            pcActivationService.checkStaffScope(agentId, userId, false);
            String operator = "代理:" + (agent.getNickname() != null && !agent.getNickname().isEmpty()
                    ? agent.getNickname() + "(" + agent.getUsername() + ")" : agent.getUsername());
            Map<String, Object> result = pcActivationService.adminChangeLevel(userId, level, durationMonths, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * §59d 代理直接修改PC端账号到期时间（延长等级时间，账号级，不消耗配额）
     * 受「延长等级时间」权限控制（默认关闭，总后台在客户管理→权限里开通）。
     * POST /api/agent/pc-codes/change-expire  Body: { userId, expireAt(ISO), remark? }
     */
    @PostMapping("/pc-codes/change-expire")
    public ResponseEntity<?> changePcUserExpire(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (!agent.getCanChangePcExpire()) {
                return ResponseEntity.status(403).body(Map.of("error", "您没有延长等级时间权限，请联系总后台开通"));
            }
            
            Long userId = request.get("userId") != null ? Long.parseLong(request.get("userId").toString()) : null;
            String expireAtStr = request.get("expireAt") != null ? request.get("expireAt").toString() : null;
            String remark = request.get("remark") != null ? request.get("remark").toString() : null;
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (expireAtStr == null || expireAtStr.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "到期时间不能为空"));
            }
            
            java.time.LocalDateTime expireAt = java.time.LocalDateTime.parse(expireAtStr);
            pcActivationService.checkStaffScope(agentId, userId, false);
            String operator = "代理:" + (agent.getNickname() != null && !agent.getNickname().isEmpty()
                    ? agent.getNickname() + "(" + agent.getUsername() + ")" : agent.getUsername());
            Map<String, Object> result = pcActivationService.adminChangeExpire(userId, expireAt, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理的PC至尊版配额信息
     */
    @GetMapping("/pc-codes/quota")
    public ResponseEntity<?> getPcQuota(@RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            
            Map<String, Object> quota = new HashMap<>();
            quota.put("quotaPcSupreme", agent.getQuotaPcSupreme());
            quota.put("totalPcSupreme", agent.getTotalPcSupreme());
            quota.put("usedPcSupreme", agent.getTotalPcSupreme() - agent.getQuotaPcSupreme());
            quota.put("quotaPcOriginal", agent.getQuotaPcOriginal());
            quota.put("totalPcOriginal", agent.getTotalPcOriginal());
            
            return ResponseEntity.ok(quota);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 代理管理功能（查看管理的代理 + 转码，添加/移除由Admin后台操作） ====================
    
    /**
     * 获取我管理的代理列表（需要canManageAgents权限）
     */
    @GetMapping("/managed-agents")
    public ResponseEntity<?> getManagedAgents(@RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            
            if (!agent.getCanManageAgents()) {
                return ResponseEntity.badRequest().body(Map.of("error", "您没有代理管理权限"));
            }
            
            List<Map<String, Object>> managedAgents = agentService.getManagedAgents(agentId);
            return ResponseEntity.ok(managedAgents);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 转移配额给管理的代理
     * Body: { "toAgentId": 123, "quotaType": 1, "amount": 10 }
     */
    @PostMapping("/managed-agents/transfer-quota")
    public ResponseEntity<?> transferQuotaToManagedAgent(@RequestBody Map<String, Object> request,
                                                          @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = getAgentIdFromToken(authHeader);
            Long toAgentId = Long.parseLong(request.get("toAgentId").toString());
            Integer quotaType = Integer.parseInt(request.get("quotaType").toString());
            Integer amount = Integer.parseInt(request.get("amount").toString());
            
            agentService.transferQuotaBetweenAgents(agentId, toAgentId, quotaType, amount);
            
            Map<String, Object> result = new HashMap<>();
            result.put("code", 200);
            result.put("message", "配额转移成功");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理账号
     */
    private String getAgentUsernameFromToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            return jwtUtil.getUsernameFromToken(token);
        }
        throw new RuntimeException("无效的token");
    }
}

