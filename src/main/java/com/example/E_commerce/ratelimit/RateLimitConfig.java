package com.example.E_commerce.ratelimit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig {

    private static final long CLEANUP_EVERY_REQUESTS = 10_000L;

    @Bean
    @ConditionalOnProperty(name = "app.rate-limit.store", havingValue = "memory")
    public RateLimitStore inMemoryRateLimitStore() {
        return new InMemoryRateLimitStore(System::nanoTime, CLEANUP_EVERY_REQUESTS);
    }

    @Bean
    @ConditionalOnProperty(name = "app.rate-limit.store", havingValue = "redis", matchIfMissing = true)
    public RateLimitStore redisRateLimitStore(StringRedisTemplate stringRedisTemplate) {
        return new RedisRateLimitStore(stringRedisTemplate);
    }
}
