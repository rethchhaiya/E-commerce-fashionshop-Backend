package com.example.E_commerce.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisRateLimitStoreTest {

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisRateLimitStore store;

    @BeforeAll
    static void setUp() {
        connectionFactory = new LettuceConnectionFactory("localhost", 6379);
        connectionFactory.afterPropertiesSet();

        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();

        assumeTrue(isRedisAvailable(), "Redis is not available on localhost:6379; skipping Redis rate limit tests");

        store = new RedisRateLimitStore(redisTemplate);
    }

    @AfterAll
    static void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @BeforeEach
    void clean() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().flushDb();
        }
    }

    @Test
    void allowsUpToCapacityThenRejects() {
        assertThat(consume("cap", 2, 1.0)).isTrue();
        assertThat(consume("cap", 2, 1.0)).isTrue();
        assertThat(consume("cap", 2, 1.0)).isFalse();
    }

    @Test
    void refillsAfterElapsedTime() throws InterruptedException {
        assertThat(consume("refill", 1, 20.0)).isTrue();
        assertThat(consume("refill", 1, 20.0)).isFalse();

        Thread.sleep(120);

        assertThat(consume("refill", 1, 20.0)).isTrue();
    }

    @Test
    void keepsIndependentBucketsPerKey() {
        assertThat(consume("independent-a", 1, 1.0)).isTrue();
        assertThat(consume("independent-a", 1, 1.0)).isFalse();

        assertThat(consume("independent-b", 1, 1.0)).isTrue();
    }

    @Test
    void concurrentRequestsConsumeExactlyCapacity() throws Exception {
        int capacity = 50;
        int attempts = 100;

        ExecutorService executor = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        AtomicInteger allowed = new AtomicInteger();

        for (int i = 0; i < attempts; i++) {
            futures.add(executor.submit(() -> {
                try {
                    start.await();
                    if (consume("concurrent", capacity, 0.0001)) {
                        allowed.incrementAndGet();
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        for (Future<?> future : futures) {
            future.get();
        }

        assertThat(allowed.get()).isEqualTo(capacity);
    }

    private boolean consume(String key, long capacity, double tokensPerSecond) {
        return store.tryConsume(key, capacity, tokensPerSecond, Duration.ofMinutes(1)).allowed();
    }

    private static boolean isRedisAvailable() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.ping();
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
