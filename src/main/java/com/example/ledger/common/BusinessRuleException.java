package com.example.ledger.common;

import org.springframework.http.HttpStatus;

/**
 * A valid request that violates a business rule (insufficient funds, inactive account, ...).
 */
public class BusinessRuleException extends ApiException {

    public BusinessRuleException(ErrorCode code, String message) {
        super(code, HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}