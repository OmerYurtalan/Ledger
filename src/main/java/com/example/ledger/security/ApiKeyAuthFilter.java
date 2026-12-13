package com.example.ledger.security;

import com.example.ledger.common.ApiErrorWriter;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.customer.CustomerRepository;
import com.example.ledger.web.RequestLoggingFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
    /** The well-known local default from application.yml; never acceptable in production. */
    static final String DEV_DEFAULT_KEY = "dev-secret-key";
    static final int MIN_PRODUCTION_KEY_LENGTH = 32;
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthFilter.class);

    private final byte[] adminKey;
    private final CustomerRepository customers;
    private final ApiErrorWriter errorWriter;

    public ApiKeyAuthFilter(@Value("${app.security.api-key}") String adminKey,
                            CustomerRepository customers, ApiErrorWriter errorWriter, Environment environment) {
        checkAdminKey(adminKey, environment.acceptsProfiles(Profiles.of("prod")));
        this.adminKey = adminKey.getBytes(StandardCharsets.UTF_8);
        this.customers = customers;
        this.errorWriter = errorWriter;
    }

    /**
     * Fails fast instead of running with a guessable administrator key: in the "prod" profile the
     * local default and short keys stop the application from starting; elsewhere they only warn.
     */
    static void checkAdminKey(String adminKey, boolean production) {
        if (adminKey == null || adminKey.isBlank()) {
            throw new IllegalStateException("app.security.api-key must be configured");
        }
        boolean weak = adminKey.equals(DEV_DEFAULT_KEY) || adminKey.length() < MIN_PRODUCTION_KEY_LENGTH;
        if (weak && production) {
            throw new IllegalStateException("A strong administrator key (API_KEY, at least "
                    + MIN_PRODUCTION_KEY_LENGTH + " characters, not the local default) is required in production");
        }
        if (adminKey.equals(DEV_DEFAULT_KEY)) {
            log.warn("Running with the local default administrator key; set API_KEY before exposing this service");
        }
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
            MDC.put(RequestLoggingFilter.PRINCIPAL_MDC_KEY, principal.get().describe());
            chain.doFilter(request, response);
            return;
        }
        log.warn("Rejected unauthenticated request: {} {}", request.getMethod(), request.getRequestURI());
        response.setHeader("WWW-Authenticate", "ApiKey");
        errorWriter.write(request, response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "Missing or invalid API key");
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
