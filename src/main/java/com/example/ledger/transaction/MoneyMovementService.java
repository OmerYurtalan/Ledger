package com.example.ledger.transaction;

import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ConflictException;
import com.example.ledger.common.ErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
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

    private final PostingService posting;
    private final FailureRecorder failureRecorder;
    private final TransactionRepository transactions;
    private final LockConflictRetrier retrier;

    public MoneyMovementService(PostingService posting, FailureRecorder failureRecorder,
                                TransactionRepository transactions, LockConflictRetrier retrier) {
        this.posting = posting;
        this.failureRecorder = failureRecorder;
        this.transactions = transactions;
        this.retrier = retrier;
    }

    public MovementResult execute(MovementCommand command) {
        command.validate();
        String key = command.idempotencyKey();

        if (key != null) {
            Optional<FinancialTransaction> existing = transactions.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return replay(existing.get(), command);
            }
        }

        try {
            return new MovementResult(retrier.run(command.type().name(), () -> posting.post(command)), false);
        } catch (BusinessRuleException ex) {
            failureRecorder.recordQuietly(command, ex.getMessage());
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

    private MovementResult replay(FinancialTransaction existing, MovementCommand command) {
        if (!existing.matches(command)) {
            throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "Idempotency-Key was already used with different request parameters");
        }
        return new MovementResult(existing, true);
    }
}
