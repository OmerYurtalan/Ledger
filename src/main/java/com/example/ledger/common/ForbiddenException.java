package com.example.ledger.common;

import org.springframework.http.HttpStatus;

/** The caller is authenticated but not allowed to touch this resource. */
public class ForbiddenException extends ApiException {

    public ForbiddenException(String message) {
        super(ErrorCode.FORBIDDEN, HttpStatus.FORBIDDEN, message);
    }
}
