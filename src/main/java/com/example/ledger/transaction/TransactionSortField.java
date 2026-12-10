package com.example.ledger.transaction;

/** Sortable history columns. The SQL column comes from this whitelist, never from user input. */
public enum TransactionSortField {
    CREATED_AT("created_at"),
    AMOUNT("amount");

    private final String column;

    TransactionSortField(String column) {
        this.column = column;
    }

    public String column() {
        return column;
    }
}
