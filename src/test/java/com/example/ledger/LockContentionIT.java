package com.example.ledger;

import com.example.ledger.account.AccountRepository;
import com.example.ledger.account.AccountResponse;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.MovementResult;
import com.example.ledger.transaction.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Another transaction holds the account's row lock. A posting must neither hang nor corrupt data:
 * it waits up to lock_timeout, retries a bounded number of times and then answers 409 ACCOUNT_BUSY.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.security.api-key=test-key",
        "spring.datasource.hikari.connection-init-sql=SET lock_timeout = '300ms'",
        "app.posting.retry.max-attempts=3",
        "app.posting.retry.backoff=10ms"
})
class LockContentionIT extends IntegrationTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void postingRetriesAndSucceedsOnceAShortLockIsReleased() throws Exception {
        AccountResponse account = newFundedAccount("100.00");
        CompletableFuture<Void> holder = holdRowLock(account.id(), Duration.ofMillis(450));

        MovementResult result = movements.execute(
                MovementCommand.withdraw(account.id(), new BigDecimal("40.00"), null));

        holder.get(10, TimeUnit.SECONDS);
        assertThat(result.transaction().getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(balanceOf(account.id())).isEqualByComparingTo("60.00");
    }

    @Test
    void postingGivesUpWith409AndRetryAfterWhileTheLockIsHeldTooLong() throws Exception {
        AccountResponse account = newFundedAccount("100.00");
        int rowsBefore = rowsOf(account.id()).size();
        CompletableFuture<Void> holder = holdRowLock(account.id(), Duration.ofSeconds(3));

        mockMvc.perform(post("/api/v1/transactions/withdrawals")
                        .header("X-API-Key", "test-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + account.id() + ",\"amount\":10.00}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.code").value("ACCOUNT_BUSY"));

        holder.get(10, TimeUnit.SECONDS);
        assertThat(balanceOf(account.id())).as("nothing was debited").isEqualByComparingTo("100.00");
        assertThat(rowsOf(account.id())).as("a busy account is not a business failure").hasSize(rowsBefore);
    }

    /** Locks the row in a separate transaction/thread and returns once the lock is actually held. */
    private CompletableFuture<Void> holdRowLock(Long accountId, Duration holdFor) throws InterruptedException {
        CountDownLatch locked = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() ->
                transactionTemplate.executeWithoutResult(status -> {
                    accountRepository.lockAllByIdIn(List.of(accountId));
                    locked.countDown();
                    sleep(holdFor);
                }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
        return holder;
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
