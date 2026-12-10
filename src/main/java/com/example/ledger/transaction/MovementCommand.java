package com.example.ledger.transaction;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public record MovementCommand(
        TransactionType type,
        Long sourceAccountId,
        Long targetAccountId,
        BigDecimal amount,
        String idempotencyKey) {

    public static MovementCommand deposit(Long accountId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.DEPOSIT, null, accountId, amount, idempotencyKey);
    }

    public static MovementCommand withdraw(Long accountId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.WITHDRAW, accountId, null, amount, idempotencyKey);
    }

    public static MovementCommand transfer(Long sourceId, Long targetId, BigDecimal amount, String idempotencyKey) {
        return new MovementCommand(TransactionType.TRANSFER, sourceId, targetId, amount, idempotencyKey);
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
