package com.example.ledger.transaction;

public enum TransactionSortField {
    CREATED_AT("createdAt"),
    AMOUNT("amount");

    private final String property;

    TransactionSortField(String property) {
        this.property = property;
    }

    public String property() {
        return property;
    }
}
