package com.example.ledger.security;

import com.example.ledger.account.Account;
import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ForbiddenException;
import com.example.ledger.common.ResourceNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Ownership rules, called by the controllers: the administrator may do anything, a customer
 * only touches their own customer record and their own accounts.
 */
@Component
public class AccessControl {

    private final AccountRepository accounts;

    public AccessControl(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public AuthPrincipal current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        Object principal = attributes == null ? null
                : attributes.getAttribute(ApiKeyAuthFilter.PRINCIPAL_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (principal instanceof AuthPrincipal authPrincipal) {
            return authPrincipal;
        }
        throw new ForbiddenException("No authenticated principal");
    }

    public void requireAdmin() {
        if (!current().admin()) {
            throw new ForbiddenException("This operation requires the administrator key");
        }
    }

    public void requireCustomer(Long customerId) {
        AuthPrincipal principal = current();
        if (!principal.admin() && !customerId.equals(principal.customerId())) {
            throw new ForbiddenException("You can only access your own customer record");
        }
    }

    public void requireAccountOwner(Long accountId) {
        AuthPrincipal principal = current();
        if (principal.admin()) {
            return;
        }
        Account account = accounts.findById(accountId).orElseThrow(() ->
                new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found: " + accountId));
        if (!account.getCustomerId().equals(principal.customerId())) {
            throw new ForbiddenException("Account " + accountId + " does not belong to you");
        }
    }

    /** Every listed account must exist and belong to the caller; checked with a single query. */
    public void requireOwnerOfAll(Collection<Long> accountIds) {
        AuthPrincipal principal = current();
        if (principal.admin()) {
            return;
        }
        Set<Long> wanted = new HashSet<>(accountIds);
        List<Account> found = accounts.findAllById(wanted);
        if (found.size() < wanted.size()) {
            found.forEach(account -> wanted.remove(account.getId()));
            throw new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found: " + wanted);
        }
        found.stream()
                .filter(account -> !account.getCustomerId().equals(principal.customerId()))
                .findFirst()
                .ifPresent(account -> {
                    throw new ForbiddenException("Account " + account.getId() + " does not belong to you");
                });
    }

    /** Passes when the caller owns at least one of the given accounts (null ids are ignored). */
    public void requireOwnerOfAny(Long firstAccountId, Long secondAccountId) {
        AuthPrincipal principal = current();
        if (principal.admin()) {
            return;
        }
        boolean owns = accounts.findAllById(
                        Stream.of(firstAccountId, secondAccountId).filter(Objects::nonNull).toList())
                .stream().anyMatch(account -> account.getCustomerId().equals(principal.customerId()));
        if (!owns) {
            throw new ForbiddenException("This transaction does not involve your accounts");
        }
    }
}
