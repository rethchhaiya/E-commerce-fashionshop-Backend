package com.example.E_commerce.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

import org.junit.jupiter.api.Test;

class TokenBucketTest {

    @Test
    void allowsRequestsUpToCapacity() {
        MutableClock clock = new MutableClock();
        TokenBucket bucket = new TokenBucket(5, 5.0 / 60.0, clock);

        for (int i = 0; i < 5; i++) {
            assertThat(bucket.tryConsume().allowed()).isTrue();
        }

        assertThat(bucket.tryConsume().allowed()).isFalse();
    }

    @Test
    void refillsTokensBasedOnElapsedTime() {
        MutableClock clock = new MutableClock();
        TokenBucket bucket = new TokenBucket(1, 1.0, clock);

        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isFalse();

        clock.advance(Duration.ofSeconds(1));

        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isFalse();
    }

    @Test
    void neverRefillsBeyondCapacity() {
        MutableClock clock = new MutableClock();
        TokenBucket bucket = new TokenBucket(2, 1.0, clock);

        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isFalse();

        clock.advance(Duration.ofHours(10));

        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isTrue();
        assertThat(bucket.tryConsume().allowed()).isFalse();
    }

    @Test
    void rejectsWithRetryAfterWhenEmpty() {
        MutableClock clock = new MutableClock();
        TokenBucket bucket = new TokenBucket(1, 0.5, clock);

        assertThat(bucket.tryConsume().allowed()).isTrue();

        RateLimitDecision decision = bucket.tryConsume();

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.retryAfterSeconds()).isEqualTo(2);
    }

    @Test
    void concurrentRequestsConsumeExactlyCapacity() throws Exception {
        TokenBucket bucket = new TokenBucket(100, 1.0, () -> 0L);

        ExecutorService executor = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        AtomicInteger allowed = new AtomicInteger();

        for (int i = 0; i < 200; i++) {
            futures.add(executor.submit(() -> {
                try {
                    start.await();
                    if (bucket.tryConsume().allowed()) {
                        allowed.incrementAndGet();
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        for (Future<?> future : futures) {
            future.get();
        }

        assertThat(allowed.get()).isEqualTo(100);
    }

    private static final class MutableClock implements LongSupplier {

        private long nanos;

        @Override
        public long getAsLong() {
            return nanos;
        }

        void advance(Duration duration) {
            nanos += duration.toNanos();
        }
    }
}
