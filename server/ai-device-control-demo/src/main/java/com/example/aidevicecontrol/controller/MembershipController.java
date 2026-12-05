package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.MembershipService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/membership")
@CrossOrigin(origins = "*")
public class MembershipController {
    
    @Autowired
    private MembershipService membershipService;
    
    /**
     * 开通永久会员
     */
    @PostMapping("/upgrade/permanent")
    public ResponseEntity<?> upgradeToPermanent(@RequestParam String deviceId, 
                                              @RequestParam BigDecimal amount) {
        try {
            membershipService.upgradeToPermanent(deviceId, amount);
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "永久会员开通成功");
            response.put("deviceId", deviceId);
            
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 开通按月会员
     */
    @PostMapping("/upgrade/monthly")
    public ResponseEntity<?> upgradeToMonthly(@RequestParam String deviceId,
                                            @RequestParam int months,
                                            @RequestParam BigDecimal amount) {
        try {
            membershipService.upgradeToMonthly(deviceId, months, amount);
            
            Map<String, Object> response = new HashMap<>();
            response.put("message", "按月会员开通成功");
            response.put("deviceId", deviceId);
            response.put("months", months);
            
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 调整试用时间
     */
    @PostMapping("/trial/adjust")
    public ResponseEntity<?> adjustTrialPeriod(@RequestParam String deviceId,
                                             @RequestParam int trialDays) {
        try {
            membershipService.adjustTrialPeriod(deviceId, trialDays);
            
            Map<String, Object> response = new HashMap<>();
            response.put("message", "试用时间调整成功");
            response.put("deviceId", deviceId);
            response.put("trialDays", trialDays);
            
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 检查会员状态
     */
    @GetMapping("/status/{deviceId}")
    public ResponseEntity<?> checkMembershipStatus(@PathVariable("deviceId") String deviceId) {
        try {
            var status = membershipService.checkMembershipStatus(deviceId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("deviceId", deviceId);
            response.put("status", status.getDescription());
            response.put("isActive", status.name().equals("ACTIVE"));
            
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
}