package com.example.ledger.security;

import com.example.ledger.common.ApiError;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.customer.CustomerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Authenticates every /api/** request by its X-API-Key header and stores the resulting
 * {@link AuthPrincipal} on the request. Two kinds of keys exist:
 * <ul>
 *   <li>the administrator key (configuration), full access;</li>
 *   <li>a per-customer key (only its SHA-256 hash is stored), access to that customer's own data.</li>
 * </ul>
 * Swagger UI, OpenAPI docs, the static UI and actuator health stay open.
 * The administrator key is compared in constant time to avoid leaking it through timing.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";
    public static final String PRINCIPAL_ATTRIBUTE = ApiKeyAuthFilter.class.getName() + ".PRINCIPAL";
    private static final int MAX_KEY_LENGTH = 200;
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthFilter.class);

    private final byte[] adminKey;
    private final CustomerRepository customers;
    private final ObjectMapper objectMapper;

    public ApiKeyAuthFilter(@Value("${app.security.api-key}") String adminKey,
                            CustomerRepository customers, ObjectMapper objectMapper) {
        if (adminKey == null || adminKey.isBlank()) {
            throw new IllegalStateException("app.security.api-key must be configured");
        }
        this.adminKey = adminKey.getBytes(StandardCharsets.UTF_8);
        this.customers = customers;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<AuthPrincipal> principal = authenticate(request.getHeader(HEADER));
        if (principal.isPresent()) {
            request.setAttribute(PRINCIPAL_ATTRIBUTE, principal.get());
            chain.doFilter(request, response);
            return;
        }
        log.warn("Rejected unauthenticated request: {} {}", request.getMethod(), request.getRequestURI());
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setHeader("WWW-Authenticate", "ApiKey");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), new ApiError(
                Instant.now(), HttpStatus.UNAUTHORIZED.value(), ErrorCode.UNAUTHORIZED.name(),
                "Missing or invalid API key", request.getRequestURI(), List.of()));
    }

    private Optional<AuthPrincipal> authenticate(String provided) {
        if (provided == null || provided.isBlank() || provided.length() > MAX_KEY_LENGTH) {
            return Optional.empty();
        }
        if (MessageDigest.isEqual(adminKey, provided.getBytes(StandardCharsets.UTF_8))) {
            return Optional.of(AuthPrincipal.asAdmin());
        }
        return customers.findByApiKeyHash(ApiKeys.hash(provided))
                .map(customer -> AuthPrincipal.asCustomer(customer.getId()));
    }
}
