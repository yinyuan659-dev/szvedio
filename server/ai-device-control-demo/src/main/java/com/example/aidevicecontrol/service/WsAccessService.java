package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.DeviceBinding;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.DeviceBindingRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 「这个账号能碰哪些手机 / 哪些 PC」：WebSocket 频道、thin-config、activation/device 的归属判断。
 * 心跳每秒一条，结果按账号缓存 60 秒；查不到时距上次加载超过 5 秒就重查一次（刚绑定的马上生效）。
 */
@Service
public class WsAccessService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeviceBindingRepository deviceBindingRepository;

    private static final long TTL_MS = 60_000;
    private static final long RELOAD_MS = 5_000;

    private record Entry(Set<String> values, long at) { }

    private final Map<String, Entry> deviceIdsCache = new ConcurrentHashMap<>();
    private final Map<String, Entry> peersCache = new ConcurrentHashMap<>();

    /** 本账号的 device_id + 本账号作为控制端 ACTIVE 绑定的手机 device_id */
    public boolean canAccessDevice(String username, String deviceId) {
        return contains(deviceIdsCache, username, deviceId, this::loadDeviceIds);
    }

    /** 手机账号 ACTIVE 绑定的控制端用户名（手机回 P2P 信令时 toDevice 填的是 PC 用户名） */
    public boolean isBoundControl(String phoneUsername, String controlUsername) {
        return contains(peersCache, phoneUsername, controlUsername, this::loadControlUsernames);
    }

    private boolean contains(Map<String, Entry> cache, String username, String value, Function<String, Set<String>> loader) {
        if (username == null || username.isBlank() || value == null || value.isBlank()) {
            return false;
        }
        String key = username.trim().toLowerCase();
        String v = value.trim().toLowerCase();
        long now = System.currentTimeMillis();
        Entry e = cache.get(key);
        if (e == null || now - e.at() > TTL_MS || (!e.values().contains(v) && now - e.at() > RELOAD_MS)) {
            e = new Entry(loader.apply(username.trim()), now);
            cache.put(key, e);
        }
        return e.values().contains(v);
    }

    private Set<String> loadDeviceIds(String username) {
        Set<String> s = new HashSet<>();
        try {
            Optional<User> u = userRepository.findByUsername(username);
            if (u.isEmpty()) {
                return s;
            }
            add(s, u.get().getDeviceId());
            for (DeviceBinding b : deviceBindingRepository.findByControlUserIdAndStatus(u.get().getId(), "ACTIVE")) {
                if (b.getDeviceUserId() != null) {
                    userRepository.findById(b.getDeviceUserId()).ifPresent(d -> add(s, d.getDeviceId()));
                }
                add(s, b.getDeviceId());
            }
        } catch (Exception e) {
            System.err.println("[归属判断] 查 " + username + " 的设备失败: " + e.getMessage());
        }
        return s;
    }

    private Set<String> loadControlUsernames(String username) {
        Set<String> s = new HashSet<>();
        try {
            Optional<User> u = userRepository.findByUsername(username);
            if (u.isEmpty()) {
                return s;
            }
            for (DeviceBinding b : deviceBindingRepository.findByDeviceUserIdAndStatus(u.get().getId(), "ACTIVE")) {
                add(s, b.getControlUsername());
                if (b.getControlUserId() != null) {
                    userRepository.findById(b.getControlUserId()).ifPresent(c -> add(s, c.getUsername()));
                }
            }
        } catch (Exception e) {
            System.err.println("[归属判断] 查 " + username + " 的控制端失败: " + e.getMessage());
        }
        return s;
    }

    private static void add(Set<String> s, String v) {
        if (v != null && !v.isBlank()) {
            s.add(v.trim().toLowerCase());
        }
    }
}
