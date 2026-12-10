package com.example.ledger.transaction;

import com.example.ledger.common.AccountBusyException;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Entry point for every money movement: validation, idempotency and retries.
 * <p>
 * Deliberately NOT transactional: the database transaction lives in {@link PostingService}, so
 * <ul>
 *   <li>a duplicate idempotency key can be resolved after the losing transaction was rolled back,</li>
 *   <li>a posting that lost a lock race (lock timeout / deadlock victim) is retried in a fresh transaction,</li>
 *   <li>a business failure is recorded in its own transaction and survives the rollback.</li>
 * </ul>
 */
@Service
public class MoneyMovementService {

    static final int MAX_IDEMPOTENCY_KEY_LENGTH = 64;
    private static final Logger log = LoggerFactory.getLogger(MoneyMovementService.class);

    private final PostingService posting;
    private final FailureRecorder failureRecorder;
    private final TransactionRepository transactions;
    private final PostingRetryProperties retry;

    public MoneyMovementService(PostingService posting, FailureRecorder failureRecorder,
                                TransactionRepository transactions, PostingRetryProperties retry) {
        this.posting = posting;
        this.failureRecorder = failureRecorder;
        this.transactions = transactions;
        this.retry = retry;
    }

    public MovementResult execute(MovementCommand command) {
        validate(command);
        String key = command.idempotencyKey();

        if (key != null) {
            Optional<FinancialTransaction> existing = transactions.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return replay(existing.get(), command);
            }
        }

        try {
            return new MovementResult(postWithRetry(command), false);
        } catch (BusinessRuleException ex) {
            recordFailureQuietly(command, ex);
            throw ex;
        } catch (DataIntegrityViolationException ex) {
            // Two requests with the same key raced: the unique constraint picked the winner.
            if (key != null) {
                return transactions.findByIdempotencyKey(key)
                        .map(existing -> replay(existing, command))
                        .orElseThrow(() -> ex);
            }
            throw ex;
        }
    }

    /**
     * Lock conflicts are transient: the whole transaction was rolled back, nothing was written,
     * so running it again is safe. Business errors are never retried.
     */
    private FinancialTransaction postWithRetry(MovementCommand command) {
        for (int attempt = 1; ; attempt++) {
            try {
                return posting.post(command);
            } catch (PessimisticLockingFailureException ex) {
                if (attempt >= retry.maxAttempts()) {
                    log.warn("Giving up {} after {} attempts: accounts {} stayed locked",
                            command.type(), attempt, command.accountIdsInLockOrder());
                    throw new AccountBusyException("Accounts are busy, please retry shortly", ex);
                }
                log.debug("Lock conflict on {} (attempt {}), retrying", command.type(), attempt);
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

    private void recordFailureQuietly(MovementCommand command, BusinessRuleException cause) {
        try {
            failureRecorder.record(command, cause.getMessage());
        } catch (RuntimeException recordingError) {
            // The original business error is what the caller must see; never mask it.
            log.warn("Could not record failed {} attempt: {}", command.type(), recordingError.getMessage());
        }
    }

    private void validate(MovementCommand command) {
        String key = command.idempotencyKey();
        if (key != null && (key.isBlank() || key.length() > MAX_IDEMPOTENCY_KEY_LENGTH)) {
            throw new InvalidRequestException(ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key must be 1-" + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        if (command.type() == TransactionType.TRANSFER
                && command.sourceAccountId().equals(command.targetAccountId())) {
            throw new InvalidRequestException(ErrorCode.SAME_ACCOUNT_TRANSFER,
                    "Source and target accounts must be different");
        }
    }

    private MovementResult replay(FinancialTransaction existing, MovementCommand command) {
        if (!existing.matches(command)) {
            throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "Idempotency-Key was already used with different request parameters");
        }
        return new MovementResult(existing, true);
    }
}
