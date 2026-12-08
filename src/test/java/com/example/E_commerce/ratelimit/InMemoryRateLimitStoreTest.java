package com.example.E_commerce.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class InMemoryRateLimitStoreTest {

    @Test
    void keepsIndependentBucketsPerIdentity() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore(() -> 0L, 10_000);

        assertThat(consume(store, "general:user:1", 2)).isTrue();
        assertThat(consume(store, "general:user:1", 2)).isTrue();
        assertThat(consume(store, "general:user:1", 2)).isFalse();

        assertThat(consume(store, "general:user:2", 2)).isTrue();
    }

    @Test
    void keepsIndependentBucketsPerRule() {
        InMemoryRateLimitStore store = new InMemoryRateLimitStore(() -> 0L, 10_000);

        assertThat(consume(store, "login:ip:127.0.0.1", 1)).isTrue();
        assertThat(consume(store, "login:ip:127.0.0.1", 1)).isFalse();
        assertThat(consume(store, "general:ip:127.0.0.1", 1)).isTrue();
    }

    private boolean consume(InMemoryRateLimitStore store, String key, long capacity) {
        return store.tryConsume(key, capacity, capacity * 60.0, Duration.ofHours(1)).allowed();
    }
}
