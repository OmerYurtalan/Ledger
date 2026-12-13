package com.example.ledger.transaction;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public record MovementCommand(
        TransactionType type,
        Long sourceAccountId,
        Long targetAccountId,
        BigDecimal amount,
        String idempotencyKey,
        String initiatedBy) {

    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 64;

    public static MovementCommand deposit(Long accountId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.DEPOSIT, null, accountId, amount, idempotencyKey, null);
    }

    public static MovementCommand withdraw(Long accountId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.WITHDRAW, accountId, null, amount, idempotencyKey, null);
    }

    public static MovementCommand transfer(Long sourceId, Long targetId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.TRANSFER, sourceId, targetId, amount, idempotencyKey, null);
    }

    /** Same movement, different key (used to derive one key per item of a batch). */
    public MovementCommand withIdempotencyKey(String key) {
        return new MovementCommand(type, sourceAccountId, targetAccountId, amount, key, initiatedBy);
    }

    /** Same movement, recorded as started by the given caller (e.g. "admin" or "customer:42"). */
    public MovementCommand initiatedBy(String caller) {
        return new MovementCommand(type, sourceAccountId, targetAccountId, amount, idempotencyKey, caller);
    }

    /** Rules that need no database: checked before any lock is taken. */
    public void validate() {
        if (idempotencyKey != null
                && (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH)) {
            throw new InvalidRequestException(ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key must be 1-" + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        if (type == TransactionType.TRANSFER && sourceAccountId.equals(targetAccountId)) {
            throw new InvalidRequestException(ErrorCode.SAME_ACCOUNT_TRANSFER,
                    "Source and target accounts must be different");
        }
    }

    /** The account whose currency the movement is denominated in (the debited one, else the credited one). */
    public Long primaryAccountId() {
        return sourceAccountId != null ? sourceAccountId : targetAccountId;
    }

    /** Distinct involved account ids in ascending order: the global lock order. */
    public List<Long> accountIdsInLockOrder() {
        return Stream.of(sourceAccountId, targetAccountId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }
}
