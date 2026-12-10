package com.example.ledger.security;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets a client (e.g. the web UI) find out who its API key belongs to. */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Session")
public class SessionController {

    private final AccessControl access;

    public SessionController(AccessControl access) {
        this.access = access;
    }

    @GetMapping
    @Operation(summary = "Role of the calling API key: administrator, or the customer it belongs to")
    public SessionResponse me() {
        AuthPrincipal principal = access.current();
        return new SessionResponse(principal.admin() ? "ADMIN" : "CUSTOMER", principal.customerId());
    }

    public record SessionResponse(String role, Long customerId) {
    }
}
