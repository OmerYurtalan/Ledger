package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.transaction.FinancialTransaction;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.MovementResult;
import com.example.ledger.transaction.TransactionStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrencyIT extends IntegrationTestBase {

    @Test
    void parallelTransfersInBothDirectionsNeverDeadlockOrLoseMoney() throws Exception {
        List<AccountResponse> accounts = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            accounts.add(newFundedAccount("1000.00"));
        }

        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            int from = random.nextInt(4);
            int to = (from + 1 + random.nextInt(3)) % 4; // always a different account
            Long fromId = accounts.get(from).id();
            Long toId = accounts.get(to).id();
            BigDecimal amount = BigDecimal.valueOf(1 + random.nextInt(80));
            tasks.add(() -> {
                try {
                    movements.execute(MovementCommand.transfer(fromId, toId, amount, null));
                    return true;
                } catch (BusinessRuleException insufficientFunds) {
                    return false;
                }
            });
        }

        List<Boolean> outcomes = runConcurrently(tasks, 16);

        assertThat(outcomes).hasSize(300);
        BigDecimal total = BigDecimal.ZERO;
        for (AccountResponse account : accounts) {
            BigDecimal balance = balanceOf(account.id());
            assertThat(balance).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            assertThat(balance).as("balance equals the sum of successful ledger rows")
                    .isEqualByComparingTo(ledgerNet(account.id()));
            total = total.add(balance);
        }
        assertThat(total).as("money is neither created nor destroyed").isEqualByComparingTo("4000.00");
    }

    @Test
    void concurrentWithdrawalsNeverOverdrawTheAccount() throws Exception {
        AccountResponse account = newFundedAccount("100.00");

        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> {
                try {
                    movements.execute(MovementCommand.withdraw(account.id(), new BigDecimal("10.00"), null));
                    return true;
                } catch (BusinessRuleException insufficientFunds) {
                    return false;
                }
            });
        }

        List<Boolean> outcomes = runConcurrently(tasks, 16);

        assertThat(outcomes.stream().filter(Boolean::booleanValue).count()).isEqualTo(10);
        assertThat(balanceOf(account.id())).isEqualByComparingTo("0");

        List<FinancialTransaction> rows = rowsOf(account.id());
        assertThat(rows.stream().filter(t -> t.getStatus() == TransactionStatus.SUCCESS).count())
                .as("1 deposit + 10 withdrawals").isEqualTo(11);
        assertThat(rows.stream().filter(t -> t.getStatus() == TransactionStatus.FAILED).count())
                .as("rejected attempts stay in the history").isEqualTo(20);
    }

    @Test
    void sameIdempotencyKeySentConcurrentlyExecutesExactlyOnce() throws Exception {
        AccountResponse source = newFundedAccount("500.00");
        AccountResponse target = newFundedAccount("0");
        String key = "idem-" + UUID.randomUUID();

        List<Callable<MovementResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            tasks.add(() -> movements.execute(
                    MovementCommand.transfer(source.id(), target.id(), new BigDecimal("100.00"), key)));
        }

        List<MovementResult> results = runConcurrently(tasks, 12);

        assertThat(results.stream().filter(r -> !r.replayed()).count()).as("exactly one real execution").isEqualTo(1);
        assertThat(results.stream().map(r -> r.transaction().getReferenceNo()).distinct().count())
                .as("every caller sees the same transaction").isEqualTo(1);
        assertThat(balanceOf(source.id())).isEqualByComparingTo("400.00");
        assertThat(balanceOf(target.id())).isEqualByComparingTo("100.00");
    }
}
