package com.example.ledger.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    private final MutableClock clock = new MutableClock();

    @Test
    void allowsABurstUpToCapacityThenRejects() {
        RateLimiter limiter = new RateLimiter(new RateLimitProperties(true, 3, 1), clock);

        assertThat(limiter.tryAcquire("customer:1")).isTrue();
        assertThat(limiter.tryAcquire("customer:1")).isTrue();
        assertThat(limiter.tryAcquire("customer:1")).isTrue();
        assertThat(limiter.tryAcquire("customer:1")).isFalse();
    }

    @Test
    void tokensComeBackOverTimeButNeverAboveCapacity() {
        RateLimiter limiter = new RateLimiter(new RateLimitProperties(true, 2, 2), clock);
        limiter.tryAcquire("admin");
        limiter.tryAcquire("admin");
        assertThat(limiter.tryAcquire("admin")).isFalse();

        clock.advanceMillis(500); // 0.5 s x 2/s = 1 token
        assertThat(limiter.tryAcquire("admin")).isTrue();
        assertThat(limiter.tryAcquire("admin")).isFalse();

        clock.advanceMillis(60_000);
        assertThat(limiter.tryAcquire("admin")).isTrue();
        assertThat(limiter.tryAcquire("admin")).isTrue();
        assertThat(limiter.tryAcquire("admin")).as("refill is capped at capacity").isFalse();
    }

    @Test
    void eachCallerHasItsOwnBucket() {
        RateLimiter limiter = new RateLimiter(new RateLimitProperties(true, 1, 1), clock);

        assertThat(limiter.tryAcquire("customer:1")).isTrue();
        assertThat(limiter.tryAcquire("customer:1")).isFalse();
        assertThat(limiter.tryAcquire("customer:2")).isTrue();
    }

    @Test
    void disabledLimiterAlwaysAllows() {
        RateLimiter limiter = new RateLimiter(new RateLimitProperties(false, 1, 1), clock);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("admin")).isTrue();
        }
    }

    private static final class MutableClock extends Clock {
        private long millis = 1_000_000;

        void advanceMillis(long delta) {
            millis += delta;
        }

        @Override
        public long millis() {
            return millis;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
