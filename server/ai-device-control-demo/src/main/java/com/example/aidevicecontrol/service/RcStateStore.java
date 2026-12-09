package com.example.aidevicecontrol.service;

import java.time.Duration;

/**
 * PC 远程控制的短期状态（会话、输错次数、在线标记）。线上是 Redis（{@link RedisRcStateStore}），
 * 单元测试换成内存实现，RemoteControlService 的规则不用起 Redis 就能测。
 */
public interface RcStateStore {

    String get(String key);

    void set(String key, String value, Duration ttl);

    /** 不存在才写，返回 true = 写进去了 */
    boolean setIfAbsent(String key, String value, Duration ttl);

    void delete(String key);

    /** 自增并返回新值；第一次自增时设过期时间 */
    long incr(String key, Duration ttl);

    void expire(String key, Duration ttl);
}
