package com.example.ledger.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Token bucket per authenticated caller: {@code capacity} requests may arrive at once,
 * then {@code refillPerSecond} new requests are allowed every second.
 */
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(boolean enabled, int capacity, int refillPerSecond) {

    public RateLimitProperties {
        if (capacity < 1) {
            capacity = 100;
        }
        if (refillPerSecond < 1) {
            refillPerSecond = 50;
        }
    }
}
