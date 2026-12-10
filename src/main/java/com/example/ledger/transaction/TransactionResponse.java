package com.example.ledger.transaction;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransactionResponse(
        UUID referenceNo,
        TransactionType type,
        TransactionStatus status,
        Long sourceAccountId,
        Long targetAccountId,
        BigDecimal amount,
        String currency,
        String direction,
        BigDecimal balanceAfter,
        String failureReason,
        Instant createdAt) {

    public static TransactionResponse from(FinancialTransaction tx) {
        return new TransactionResponse(tx.getReferenceNo(), tx.getType(), tx.getStatus(),
                tx.getSourceAccountId(), tx.getTargetAccountId(), tx.getAmount(), tx.getCurrency(),
                null, null, tx.getFailureReason(), tx.getCreatedAt());
    }

    public static TransactionResponse from(FinancialTransaction tx, Long accountId) {
        String direction = null;
        if (accountId.equals(tx.getTargetAccountId())) {
            direction = "IN";
        } else if (accountId.equals(tx.getSourceAccountId())) {
            direction = "OUT";
        }
        return new TransactionResponse(tx.getReferenceNo(), tx.getType(), tx.getStatus(),
                tx.getSourceAccountId(), tx.getTargetAccountId(), tx.getAmount(), tx.getCurrency(),
                direction, tx.balanceAfterFor(accountId), tx.getFailureReason(), tx.getCreatedAt());
    }
}
