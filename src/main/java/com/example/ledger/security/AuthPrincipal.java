package com.example.ledger.security;

/** Who is calling: the administrator, or one specific customer. */
public record AuthPrincipal(boolean admin, Long customerId) {

    public static AuthPrincipal asAdmin() {
        return new AuthPrincipal(true, null);
    }

    public static AuthPrincipal asCustomer(Long customerId) {
        return new AuthPrincipal(false, customerId);
    }

    /** Short, non-secret label for logs and rate limiting, e.g. "admin" or "customer:42". */
    public String describe() {
        return admin ? "admin" : "customer:" + customerId;
    }
}
