package com.example.aidevicecontrol.util;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Component
public class JwtUtil {
    
    @Value("${jwt.secret}")
    private String secret;
    
    @Value("${jwt.expiration}")
    private Long expiration;
    
    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes());
    }
    
    /**
     * 生成JWT令牌
     */
    public String generateToken(String username, String userType, String deviceId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userType", userType);
        claims.put("deviceId", deviceId);
        
        return Jwts.builder()
                .setClaims(claims)
                .setSubject(username)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + expiration))
                .signWith(getSigningKey())
                .compact();
    }
    
    /** 子帐户（iOS 管理端）的令牌类型；subject = 所属二级代理账号 */
    public static final String SUB_ACCOUNT_TYPE = "AGENT_SUB";

    public String generateSubAccountToken(String agentUsername, Long subAccountId, int version) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("userType", SUB_ACCOUNT_TYPE);
        claims.put("subId", subAccountId);
        claims.put("subVer", version);
        return Jwts.builder()
                .setClaims(claims)
                .setSubject(agentUsername)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + expiration))
                .signWith(getSigningKey())
                .compact();
    }

    public Long getSubAccountIdFromToken(String token) {
        return getClaimsFromToken(token).get("subId") instanceof Number n ? n.longValue() : null;
    }

    public int getSubAccountVersionFromToken(String token) {
        return getClaimsFromToken(token).get("subVer") instanceof Number n ? n.intValue() : -1;
    }

    /**
     * 从令牌中获取用户名
     */
    public String getUsernameFromToken(String token) {
        return getClaimsFromToken(token).getSubject();
    }
    
    /**
     * 从令牌中获取用户类型
     */
    public String getUserTypeFromToken(String token) {
        return (String) getClaimsFromToken(token).get("userType");
    }
    
    /**
     * 从令牌中获取设备ID
     */
    public String getDeviceIdFromToken(String token) {
        return (String) getClaimsFromToken(token).get("deviceId");
    }
    
    public Date getIssuedAtFromToken(String token) {
        return getClaimsFromToken(token).getIssuedAt();
    }
    
    /**
     * 验证令牌是否有效
     */
    public boolean validateToken(String token) {
        try {
            getClaimsFromToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
    
    /**
     * 检查令牌是否过期
     */
    public boolean isTokenExpired(String token) {
        try {
            Date expiration = getClaimsFromToken(token).getExpiration();
            return expiration.before(new Date());
        } catch (JwtException | IllegalArgumentException e) {
            return true;
        }
    }
    
    /**
     * 从令牌中获取声明
     */
    private Claims getClaimsFromToken(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
}