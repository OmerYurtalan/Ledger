package com.example.ledger.account;

import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import com.example.ledger.customer.CustomerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class AccountService {

    private static final String DEFAULT_CURRENCY = "TRY";

    private final AccountRepository accounts;
    private final CustomerRepository customers;
    private final AccountNumberGenerator numberGenerator;
    private final Clock clock;

    public AccountService(AccountRepository accounts, CustomerRepository customers,
                          AccountNumberGenerator numberGenerator, Clock clock) {
        this.accounts = accounts;
        this.customers = customers;
        this.numberGenerator = numberGenerator;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse open(Long customerId, OpenAccountRequest request) {
        requireCustomer(customerId);
        String currency = request == null || request.currency() == null ? DEFAULT_CURRENCY : request.currency();
        String number;
        do {
            number = numberGenerator.next();
        } while (accounts.existsByAccountNumber(number));
        return AccountResponse.from(accounts.save(new Account(customerId, number, currency)));
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listByCustomer(Long customerId) {
        requireCustomer(customerId);
        return accounts.findByCustomerIdOrderById(customerId).stream().map(AccountResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse get(Long id) {
        return AccountResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public BalanceResponse balance(Long id) {
        Account account = find(id);
        return new BalanceResponse(account.getId(), account.getBalance(), account.getCurrency(), Instant.now(clock));
    }

    /** Takes the same row lock as money movements so a status change never interleaves with a posting. */
    @Transactional
    public AccountResponse changeStatus(Long id, boolean active) {
        Account account = accounts.lockAllByIdIn(List.of(id)).stream().findFirst()
                .orElseThrow(() -> notFound(id));
        if (active) {
            account.activate();
        } else {
            account.deactivate();
        }
        return AccountResponse.from(accounts.saveAndFlush(account));
    }

    private void requireCustomer(Long customerId) {
        if (!customers.existsById(customerId)) {
            throw new ResourceNotFoundException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer not found: " + customerId);
        }
    }

    private Account find(Long id) {
        return accounts.findById(id).orElseThrow(() -> notFound(id));
    }

    private static ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Account not found: " + id);
    }
}
