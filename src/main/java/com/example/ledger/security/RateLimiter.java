package com.example.ledger.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory token buckets, one per caller. Memory stays bounded because only authenticated
 * callers (the administrator and existing customers) get a bucket.
 * <p>
 * This protects a single instance. With several instances behind a load balancer the same
 * limit belongs in the gateway or in a shared store such as Redis.
 */
@Component
public class RateLimiter {

    private final RateLimitProperties properties;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(RateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public boolean tryAcquire(String caller) {
        if (!properties.enabled()) {
            return true;
        }
        return buckets.computeIfAbsent(caller, ignored -> new Bucket(properties.capacity(), clock.millis()))
                .tryTake(properties, clock.millis());
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillMillis;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefillMillis = now;
        }

        synchronized boolean tryTake(RateLimitProperties limits, long now) {
            double refill = (now - lastRefillMillis) / 1000.0 * limits.refillPerSecond();
            tokens = Math.min(limits.capacity(), tokens + refill);
            lastRefillMillis = now;
            if (tokens < 1) {
                return false;
            }
            tokens -= 1;
            return true;
        }
    }
}
