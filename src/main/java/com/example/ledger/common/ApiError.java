package com.example.ledger.common;

import com.example.ledger.web.RequestLoggingFilter;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;

import java.time.Instant;
import java.util.List;

/**
 * Error body of every failed API call. {@code code} is stable and machine-readable,
 * {@code requestId} matches the X-Request-Id header and the server logs of that request.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String requestId,
        List<FieldViolation> violations) {

    public static ApiError of(HttpStatusCode status, ErrorCode code, String message, String path,
                              List<FieldViolation> violations) {
        return new ApiError(Instant.now(), status.value(), code.name(), message, path,
                MDC.get(RequestLoggingFilter.REQUEST_ID_MDC_KEY), violations);
    }

    public record FieldViolation(String field, String message) {
    }
}
