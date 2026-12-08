package com.example.E_commerce.ratelimit;

import java.time.Duration;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Shared, multi-instance token bucket backed by a single atomic Lua script.
 * The bucket state lives in a Redis hash keyed by rule + identity, and the
 * script uses Redis TIME so all instances share the same clock.
 */
public class RedisRateLimitStore implements RateLimitStore {

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> TOKEN_BUCKET_SCRIPT = RedisScript.of("""
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refillPerSecond = tonumber(ARGV[2])
            local ttlMillis = tonumber(ARGV[3])

            local time = redis.call('TIME')
            local nowMillis = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

            local values = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(values[1])
            local lastRefillMillis = tonumber(values[2])

            if tokens == nil then
                tokens = capacity
            end
            if lastRefillMillis == nil then
                lastRefillMillis = nowMillis
            end

            local elapsedMillis = nowMillis - lastRefillMillis
            if elapsedMillis < 0 then
                elapsedMillis = 0
            end

            tokens = math.min(capacity, tokens + (elapsedMillis / 1000.0) * refillPerSecond)

            local allowed = 0
            local retryAfterMillis = 0

            if tokens >= 1 then
                tokens = tokens - 1
                allowed = 1
            else
                retryAfterMillis = math.ceil((1 - tokens) / refillPerSecond * 1000)
                if retryAfterMillis < 1 then
                    retryAfterMillis = 1
                end
            end

            redis.call('HSET', key, 'tokens', tostring(tokens), 'ts', tostring(nowMillis))
            redis.call('PEXPIRE', key, ttlMillis)

            return {tostring(allowed), tostring(retryAfterMillis)}
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public RedisRateLimitStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public RateLimitDecision tryConsume(String key, long capacity, double tokensPerSecond, Duration bucketTtl) {
        long refillWindowMillis = (long) Math.ceil((capacity / tokensPerSecond) * 1000.0);
        long ttlMillis = Math.max(bucketTtl.toMillis(), Math.max(refillWindowMillis, 1000L));

        List<?> result = redisTemplate.execute(
                TOKEN_BUCKET_SCRIPT,
                List.of(key),
                Double.toString(capacity),
                Double.toString(tokensPerSecond),
                Long.toString(ttlMillis));

        if (result == null || result.size() < 2) {
            return RateLimitDecision.allow();
        }

        boolean allowed = parseDouble(result.get(0)) >= 1.0;
        long retryAfterSeconds = (long) Math.ceil(parseDouble(result.get(1)) / 1000.0);

        return allowed ? RateLimitDecision.allow() : RateLimitDecision.reject(retryAfterSeconds);
    }

    private double parseDouble(Object value) {
        return Double.parseDouble(String.valueOf(value));
    }
}
