package com.example.ledger.transaction;

public record MovementResult(FinancialTransaction transaction, boolean replayed) {
}
