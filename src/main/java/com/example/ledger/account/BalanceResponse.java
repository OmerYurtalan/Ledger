package com.example.ledger.account;

import java.math.BigDecimal;
import java.time.Instant;

public record BalanceResponse(Long accountId, BigDecimal balance, String currency, Instant asOf) {
}
