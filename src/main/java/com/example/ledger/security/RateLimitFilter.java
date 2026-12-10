package com.example.ledger.security;

import com.example.ledger.common.ApiErrorWriter;
import com.example.ledger.common.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Runs right after authentication, so the limit is per API key rather than per IP address. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final RateLimiter rateLimiter;
    private final ApiErrorWriter errorWriter;

    public RateLimitFilter(RateLimiter rateLimiter, ApiErrorWriter errorWriter) {
        this.rateLimiter = rateLimiter;
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !(request.getAttribute(ApiKeyAuthFilter.PRINCIPAL_ATTRIBUTE) instanceof AuthPrincipal);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        AuthPrincipal principal = (AuthPrincipal) request.getAttribute(ApiKeyAuthFilter.PRINCIPAL_ATTRIBUTE);
        if (rateLimiter.tryAcquire(principal.describe())) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("Rate limit exceeded by {}", principal.describe());
        response.setHeader(HttpHeaders.RETRY_AFTER, "1");
        errorWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS, ErrorCode.RATE_LIMITED,
                "Too many requests, slow down");
    }
}
