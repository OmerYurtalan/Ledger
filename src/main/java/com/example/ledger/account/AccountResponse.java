package com.example.ledger.account;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountResponse(
        Long id,
        Long customerId,
        String accountNumber,
        String currency,
        BigDecimal balance,
        boolean active,
        Instant createdAt) {

    public static AccountResponse from(Account a) {
        return new AccountResponse(a.getId(), a.getCustomerId(), a.getAccountNumber(), a.getCurrency(),
                a.getBalance(), a.isActive(), a.getCreatedAt());
    }
}
