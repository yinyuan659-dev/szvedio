package com.example.aidevicecontrol.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RedisRcStateStore implements RcStateStore {

    // 线上有两个 Redis 模板（redisTemplate / stringRedisTemplate），按 RedisTemplate<String,String> 要会撞，
    // 所以指名要 StringRedisTemplate（只有一个）。
    private final StringRedisTemplate redis;

    public RedisRcStateStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String get(String key) {
        return redis.opsForValue().get(key);
    }

    @Override
    public void set(String key, String value, Duration ttl) {
        redis.opsForValue().set(key, value, ttl);
    }

    @Override
    public boolean setIfAbsent(String key, String value, Duration ttl) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, value, ttl));
    }

    @Override
    public void delete(String key) {
        redis.delete(key);
    }

    @Override
    public long incr(String key, Duration ttl) {
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) redis.expire(key, ttl);
        return n == null ? 0 : n;
    }

    @Override
    public void expire(String key, Duration ttl) {
        redis.expire(key, ttl);
    }
}
