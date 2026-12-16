package com.sinku.ratelimiter.redis;

import com.sinku.ratelimiter.service.RateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

public class RedisTokenBucketRateLimiter implements RateLimiter {

    private static final String LUA = """
            local t = redis.call('TIME')
            local nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local capacity = tonumber(ARGV[1])
            local windowMs = tonumber(ARGV[2])
            local refillPerMs = capacity / windowMs

            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local lastMs = tonumber(data[2])
            if tokens == nil or lastMs == nil then
              tokens = capacity
              lastMs = nowMs
            end

            local elapsedMs = math.max(0, nowMs - lastMs)
            tokens = math.min(capacity, tokens + elapsedMs * refillPerMs)

            local allowed = 0
            local retryMs = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            else
              retryMs = math.ceil((1 - tokens) / refillPerMs)
            end

            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', nowMs)
            redis.call('PEXPIRE', KEYS[1], windowMs)
            return {allowed, math.floor(tokens), retryMs}
            """;

    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    private final StringRedisTemplate redis;
    private final int capacity;
    private final long windowMs;

    public RedisTokenBucketRateLimiter(StringRedisTemplate redis, int capacity, long windowMs) {
        this.redis = redis;
        this.capacity = capacity;
        this.windowMs = windowMs;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Decision check(String key) {
        List<Long> result = (List<Long>) redis.execute(
                SCRIPT,
                List.of("rl:token:" + key),
                String.valueOf(capacity),
                String.valueOf(windowMs));

        boolean allowed = result.get(0) == 1L;
        if (allowed) {
            return new Decision(true, result.get(1), 0);
        }

        long retryAfter = Math.max(1, (result.get(2) + 999) / 1000);
        return new Decision(false, 0, retryAfter);
    }
}