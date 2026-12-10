package com.example.ledger.transaction;

import com.example.ledger.common.AccountBusyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Re-runs a transactional unit of work that lost a lock race (lock timeout or deadlock victim).
 * The failed attempt was rolled back completely, so running it again is safe. Every other
 * exception, business errors included, propagates immediately.
 */
@Component
public class LockConflictRetrier {

    private static final Logger log = LoggerFactory.getLogger(LockConflictRetrier.class);

    private final PostingRetryProperties retry;

    public LockConflictRetrier(PostingRetryProperties retry) {
        this.retry = retry;
    }

    public <T> T run(String operation, Supplier<T> unitOfWork) {
        for (int attempt = 1; ; attempt++) {
            try {
                return unitOfWork.get();
            } catch (PessimisticLockingFailureException ex) {
                if (attempt >= retry.maxAttempts()) {
                    log.warn("Giving up {} after {} attempts: accounts stayed locked", operation, attempt);
                    throw new AccountBusyException("Accounts are busy, please retry shortly", ex);
                }
                log.debug("Lock conflict on {} (attempt {}), retrying", operation, attempt);
                pause(attempt, ex);
            }
        }
    }

    private void pause(int attempt, RuntimeException cause) {
        try {
            Thread.sleep(retry.backoff().toMillis() * attempt);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AccountBusyException("Interrupted while waiting to retry", cause);
        }
    }
}
