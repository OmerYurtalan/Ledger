package com.example.ledger.transaction;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Outcome of a batch; in non-atomic mode some items may have failed while others succeeded. */
public record BatchTransferResult(
        boolean atomic,
        boolean replayed,
        int total,
        int succeeded,
        int failed,
        List<Item> items) {

    public static BatchTransferResult of(boolean atomic, boolean replayed, List<Item> items) {
        int succeeded = (int) items.stream().filter(Item::succeeded).count();
        return new BatchTransferResult(atomic, replayed, items.size(), succeeded, items.size() - succeeded, items);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(int index, boolean succeeded, TransactionResponse transaction, String errorCode, String message) {

        public static Item success(int index, FinancialTransaction transaction) {
            return new Item(index, true, TransactionResponse.from(transaction), null, null);
        }

        public static Item failure(int index, String errorCode, String message) {
            return new Item(index, false, null, errorCode, message);
        }
    }
}
