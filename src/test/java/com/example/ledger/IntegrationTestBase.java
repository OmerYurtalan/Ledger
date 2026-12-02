package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.account.AccountService;
import com.example.ledger.account.OpenAccountRequest;
import com.example.ledger.customer.CustomerRequest;
import com.example.ledger.customer.CustomerResponse;
import com.example.ledger.customer.CustomerService;
import com.example.ledger.transaction.FinancialTransaction;
import com.example.ledger.transaction.MoneyMovementService;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.TransactionRepository;
import com.example.ledger.transaction.TransactionStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Boots the full application against a real PostgreSQL (Testcontainers). One container is
 * shared by every integration test class (singleton pattern), so Spring's context cache stays valid.
 */
@SpringBootTest
public abstract class IntegrationTestBase {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected CustomerService customerService;
    @Autowired
    protected AccountService accountService;
    @Autowired
    protected MoneyMovementService movements;
    @Autowired
    protected TransactionRepository transactionRepository;

    /** Creates a customer with one TRY account, optionally funded with a deposit. */
    protected AccountResponse newFundedAccount(String initialDeposit) {
        CustomerResponse customer = customerService.create(
                new CustomerRequest("Test User", "user-" + UUID.randomUUID() + "@example.com"));
        AccountResponse account = accountService.open(customer.id(), new OpenAccountRequest("TRY"));
        BigDecimal amount = new BigDecimal(initialDeposit);
        if (amount.signum() > 0) {
            movements.execute(MovementCommand.deposit(account.id(), amount, null));
        }
        return account;
    }

    protected BigDecimal balanceOf(Long accountId) {
        return accountService.get(accountId).balance();
    }

    /** All ledger rows that touch the account, successful or not. */
    protected List<FinancialTransaction> rowsOf(Long accountId) {
        return transactionRepository.findAll().stream()
                .filter(tx -> accountId.equals(tx.getSourceAccountId()) || accountId.equals(tx.getTargetAccountId()))
                .toList();
    }

    /** Sum of successful ledger rows for the account (money in minus money out). */
    protected BigDecimal ledgerNet(Long accountId) {
        BigDecimal net = BigDecimal.ZERO;
        for (FinancialTransaction tx : rowsOf(accountId)) {
            if (tx.getStatus() != TransactionStatus.SUCCESS) {
                continue;
            }
            if (accountId.equals(tx.getTargetAccountId())) {
                net = net.add(tx.getAmount());
            }
            if (accountId.equals(tx.getSourceAccountId())) {
                net = net.subtract(tx.getAmount());
            }
        }
        return net;
    }

    /** Releases all tasks at the same instant to maximise contention, and fails if any task throws. */
    protected <T> List<T> runConcurrently(List<Callable<T>> tasks, int threads) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startSignal = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    startSignal.await();
                    return task.call();
                }));
            }
            startSignal.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}