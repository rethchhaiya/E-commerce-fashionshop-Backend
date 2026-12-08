package com.example.E_commerce.ratelimit;

import java.time.Duration;

public interface RateLimitStore {

    RateLimitDecision tryConsume(String key, long capacity, double tokensPerSecond, Duration bucketTtl);
}
