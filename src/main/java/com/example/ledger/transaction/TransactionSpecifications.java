package com.example.ledger.transaction;

import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Instant;

public final class TransactionSpecifications {

    private TransactionSpecifications() {
    }

    public static Specification<FinancialTransaction> involvesAccount(Long accountId) {
        return (root, query, cb) -> cb.or(
                cb.equal(root.get("sourceAccountId"), accountId),
                cb.equal(root.get("targetAccountId"), accountId));
    }

    /** Inclusive lower bound. */
    public static Specification<FinancialTransaction> createdFrom(Instant from) {
        if (from == null) {
            return null;
        }
        return (root, query, cb) -> cb.greaterThanOrEqualTo(root.<Instant>get("createdAt"), from);
    }

    /** Exclusive upper bound. */
    public static Specification<FinancialTransaction> createdBefore(Instant to) {
        if (to == null) {
            return null;
        }
        return (root, query, cb) -> cb.lessThan(root.<Instant>get("createdAt"), to);
    }

    public static Specification<FinancialTransaction> ofType(TransactionType type) {
        if (type == null) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    public static Specification<FinancialTransaction> withStatus(TransactionStatus status) {
        if (status == null) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<FinancialTransaction> amountAtLeast(BigDecimal min) {
        if (min == null) {
            return null;
        }
        return (root, query, cb) -> cb.greaterThanOrEqualTo(root.<BigDecimal>get("amount"), min);
    }

    public static Specification<FinancialTransaction> amountAtMost(BigDecimal max) {
        if (max == null) {
            return null;
        }
        return (root, query, cb) -> cb.lessThanOrEqualTo(root.<BigDecimal>get("amount"), max);
    }
}
