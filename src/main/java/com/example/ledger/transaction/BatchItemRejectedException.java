package com.example.ledger.transaction;

import com.example.ledger.common.BusinessRuleException;

/** One item of an all-or-nothing batch broke a business rule, so the whole batch was rolled back. */
public class BatchItemRejectedException extends BusinessRuleException {

    private final int index;

    public BatchItemRejectedException(int index, BusinessRuleException cause) {
        super(cause.getCode(), "Item " + index + ": " + cause.getMessage());
        this.index = index;
        initCause(cause);
    }

    public int getIndex() {
        return index;
    }
}
