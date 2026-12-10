package com.example.ledger.transaction;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * How often a posting is retried when it loses a lock race (lock timeout or deadlock victim).
 * The wait grows linearly with the attempt number: backoff, 2 x backoff, ...
 */
@ConfigurationProperties("app.posting.retry")
public record PostingRetryProperties(int maxAttempts, Duration backoff) {

    public PostingRetryProperties {
        if (maxAttempts < 1) {
            maxAttempts = 3;
        }
        if (backoff == null || backoff.isNegative()) {
            backoff = Duration.ofMillis(50);
        }
    }
}
