package com.example.ledger.transaction;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.InvalidRequestException;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionHistoryQuery(
        Long accountId,
        Instant from,
        Instant to,
        TransactionType type,
        TransactionStatus status,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        int page,
        int size,
        TransactionSortField sortBy,
        Sort.Direction direction) {

    public static final int MAX_PAGE_SIZE = 100;
    /** Offset pagination gets slower the deeper it goes; beyond this, narrow the date range instead. */
    public static final int MAX_OFFSET = 10_000;

    public TransactionHistoryQuery {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new InvalidRequestException(ErrorCode.INVALID_DATE_RANGE, "'from' must be before 'to'");
        }
        if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
            throw new InvalidRequestException(ErrorCode.INVALID_AMOUNT_RANGE,
                    "'minAmount' must not be greater than 'maxAmount'");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException(ErrorCode.INVALID_PAGINATION,
                    "page must be >= 0 and size must be between 1 and " + MAX_PAGE_SIZE);
        }
        if ((long) page * size > MAX_OFFSET) {
            throw new InvalidRequestException(ErrorCode.INVALID_PAGINATION,
                    "page * size must not exceed " + MAX_OFFSET + "; use a narrower date range");
        }
    }
}
