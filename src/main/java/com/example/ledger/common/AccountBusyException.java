package com.example.ledger.common;

import org.springframework.http.HttpStatus;

/**
 * The accounts needed for an operation stayed locked by other transactions for too long
 * (lock timeout or deadlock, even after retrying). Safe for the client to retry later.
 */
public class AccountBusyException extends ApiException {

    public AccountBusyException(String message, Throwable cause) {
        super(ErrorCode.ACCOUNT_BUSY, HttpStatus.CONFLICT, message);
        initCause(cause);
    }
}
