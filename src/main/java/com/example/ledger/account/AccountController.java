package com.example.ledger.account;

import com.example.ledger.security.AccessControl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Accounts")
public class AccountController {

    private final AccountService accountService;
    private final AccessControl access;

    public AccountController(AccountService accountService, AccessControl access) {
        this.accountService = accountService;
        this.access = access;
    }

    @PostMapping("/customers/{customerId}/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Open an account for a customer (currency defaults to TRY)")
    public AccountResponse open(@PathVariable Long customerId,
                                @Valid @RequestBody(required = false) OpenAccountRequest request) {
        access.requireCustomer(customerId);
        return accountService.open(customerId, request);
    }

    @GetMapping("/customers/{customerId}/accounts")
    @Operation(summary = "List a customer's accounts")
    public List<AccountResponse> listByCustomer(@PathVariable Long customerId) {
        access.requireCustomer(customerId);
        return accountService.listByCustomer(customerId);
    }

    @GetMapping("/accounts/{accountId}")
    @Operation(summary = "Account details including current balance")
    public AccountResponse get(@PathVariable Long accountId) {
        access.requireAccountOwner(accountId);
        return accountService.get(accountId);
    }

    @GetMapping("/accounts/{accountId}/balance")
    @Operation(summary = "Current balance")
    public BalanceResponse balance(@PathVariable Long accountId) {
        access.requireAccountOwner(accountId);
        return accountService.balance(accountId);
    }

    @PatchMapping("/accounts/{accountId}/status")
    @Operation(summary = "Activate or deactivate an account")
    public AccountResponse changeStatus(@PathVariable Long accountId,
                                        @Valid @RequestBody UpdateAccountStatusRequest request) {
        access.requireAccountOwner(accountId);
        return accountService.changeStatus(accountId, request.active());
    }
}
