package com.example.E_commerce.ratelimit;

import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Single-JVM store used when app.rate-limit.store=memory and by tests. In a
 * multi-instance deployment use the Redis store so buckets are shared.
 */
public class InMemoryRateLimitStore implements RateLimitStore {

    private static final long DEFAULT_CLEANUP_EVERY_REQUESTS = 10_000L;

    private final ConcurrentHashMap<String, BucketEntry> buckets = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;
    private final long cleanupEveryRequests;
    private final AtomicLong requestCounter = new AtomicLong();

    public InMemoryRateLimitStore() {
        this(System::nanoTime, DEFAULT_CLEANUP_EVERY_REQUESTS);
    }

    public InMemoryRateLimitStore(LongSupplier nanoClock, long cleanupEveryRequests) {
        this.nanoClock = nanoClock;
        this.cleanupEveryRequests = Math.max(1L, cleanupEveryRequests);
    }

    @Override
    public RateLimitDecision tryConsume(String key, long capacity, double tokensPerSecond, Duration bucketTtl) {
        long now = nanoClock.getAsLong();

        BucketEntry entry = buckets.computeIfAbsent(key, ignored -> new BucketEntry(
                new TokenBucket(capacity, tokensPerSecond, nanoClock),
                new AtomicLong(now)));

        entry.lastAccessNanos().set(now);

        RateLimitDecision decision = entry.bucket().tryConsume();

        if (requestCounter.incrementAndGet() % cleanupEveryRequests == 0) {
            removeIdleBuckets(now, bucketTtl.toNanos());
        }

        return decision;
    }

    private void removeIdleBuckets(long now, long idleNanos) {
        Iterator<Map.Entry<String, BucketEntry>> iterator = buckets.entrySet().iterator();

        while (iterator.hasNext()) {
            BucketEntry entry = iterator.next().getValue();
            long idle = now - entry.lastAccessNanos().get();

            if (idle > idleNanos && entry.bucket().isFullAt(now)) {
                iterator.remove();
            }
        }
    }

    private record BucketEntry(TokenBucket bucket, AtomicLong lastAccessNanos) {
    }
}
