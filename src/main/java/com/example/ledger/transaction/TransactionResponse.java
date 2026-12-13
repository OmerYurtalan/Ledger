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
        String initiatedBy,
        Instant createdAt) {

    public static TransactionResponse from(FinancialTransaction tx) {
        return new TransactionResponse(tx.getReferenceNo(), tx.getType(), tx.getStatus(),
                tx.getSourceAccountId(), tx.getTargetAccountId(), tx.getAmount(), tx.getCurrency(),
                null, null, tx.getFailureReason(), tx.getInitiatedBy(), tx.getCreatedAt());
    }
}
