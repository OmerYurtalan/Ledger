package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.InvalidRequestException;
import com.example.ledger.transaction.MovementCommand;
import com.example.ledger.transaction.TransactionHistoryQuery;
import com.example.ledger.transaction.TransactionQueryService;
import com.example.ledger.transaction.TransactionResponse;
import com.example.ledger.transaction.TransactionSortField;
import com.example.ledger.transaction.TransactionStatus;
import com.example.ledger.transaction.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * History of one account against a real database: both sides of a transfer, every filter,
 * sorting and pagination. Fixture: deposit 1000, transfers out 100/200, transfer in 50,
 * withdrawal 30 and one rejected withdrawal of 5000.
 */
class TransactionHistoryIT extends IntegrationTestBase {

    @Autowired
    private TransactionQueryService queries;

    private AccountResponse account;
    private AccountResponse other;

    @BeforeEach
    void createHistory() {
        account = newFundedAccount("1000.00");
        other = newFundedAccount("500.00");
        transfer(account, other, "100.00");
        transfer(account, other, "200.00");
        transfer(other, account, "50.00");
        movements.execute(MovementCommand.withdraw(account.id(), new BigDecimal("30.00"), null));
        try {
            movements.execute(MovementCommand.withdraw(account.id(), new BigDecimal("5000.00"), null));
        } catch (BusinessRuleException expected) {
            // recorded as FAILED
        }
    }

    @Test
    void containsBothSidesOfTransfersWithDirectionAndBalanceAfter() {
        List<TransactionResponse> rows = history(query()).getContent();

        assertThat(rows).hasSize(6);
        TransactionResponse incoming = rows.stream()
                .filter(r -> r.type() == TransactionType.TRANSFER && "IN".equals(r.direction()))
                .findFirst().orElseThrow();
        assertThat(incoming.amount()).isEqualByComparingTo("50.00");
        assertThat(incoming.balanceAfter()).isEqualByComparingTo("750.00");

        TransactionResponse newest = rows.getFirst();
        assertThat(newest.status()).as("default order is newest first").isEqualTo(TransactionStatus.FAILED);
        assertThat(newest.failureReason()).isNotBlank();
    }

    @Test
    void filtersByTypeStatusAndAmountRange() {
        assertThat(history(query().type(TransactionType.TRANSFER)).getTotalElements()).isEqualTo(3);
        assertThat(history(query().status(TransactionStatus.FAILED)).getTotalElements()).isEqualTo(1);

        List<TransactionResponse> midRange = history(query()
                .minAmount("50.00").maxAmount("200.00")).getContent();
        assertThat(midRange).extracting(TransactionResponse::amount)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactlyInAnyOrder(new BigDecimal("100.00"), new BigDecimal("200.00"), new BigDecimal("50.00"));
    }

    @Test
    void filtersByDateRangeWithInclusiveFromAndExclusiveTo() {
        Instant now = Instant.now();
        assertThat(history(query().range(now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.HOURS)))
                .getTotalElements()).isEqualTo(6);
        assertThat(history(query().range(now.plus(1, ChronoUnit.HOURS), now.plus(2, ChronoUnit.HOURS)))
                .getTotalElements()).isZero();
    }

    @Test
    void sortsByAmountAndPagesWithoutGapsOrDuplicates() {
        List<BigDecimal> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            Page<TransactionResponse> result = history(query()
                    .sort(TransactionSortField.AMOUNT, Sort.Direction.ASC).page(page, 2));
            assertThat(result.getTotalElements()).isEqualTo(6);
            assertThat(result.getTotalPages()).isEqualTo(3);
            result.getContent().forEach(r -> seen.add(r.amount()));
        }
        assertThat(seen).hasSize(6).isSortedAccordingTo(BigDecimal::compareTo);
    }

    @Test
    void rejectsInvalidRangesAndTooDeepPages() {
        assertThatThrownBy(() -> query().minAmount("10").maxAmount("5").build())
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> query().page(1000, 100).build())
                .isInstanceOf(InvalidRequestException.class);
    }

    private void transfer(AccountResponse from, AccountResponse to, String amount) {
        movements.execute(MovementCommand.transfer(from.id(), to.id(), new BigDecimal(amount), null));
    }

    private Page<TransactionResponse> history(QueryBuilder builder) {
        return queries.history(builder.build());
    }

    private QueryBuilder query() {
        return new QueryBuilder(account.id());
    }

    /** Keeps the tests readable: only the parameters a test cares about are spelled out. */
    private static final class QueryBuilder {
        private final Long accountId;
        private Instant from;
        private Instant to;
        private TransactionType type;
        private TransactionStatus status;
        private BigDecimal minAmount;
        private BigDecimal maxAmount;
        private int page;
        private int size = 20;
        private TransactionSortField sortBy = TransactionSortField.CREATED_AT;
        private Sort.Direction direction = Sort.Direction.DESC;

        QueryBuilder(Long accountId) {
            this.accountId = accountId;
        }

        QueryBuilder range(Instant from, Instant to) {
            this.from = from;
            this.to = to;
            return this;
        }

        QueryBuilder type(TransactionType type) {
            this.type = type;
            return this;
        }

        QueryBuilder status(TransactionStatus status) {
            this.status = status;
            return this;
        }

        QueryBuilder minAmount(String amount) {
            this.minAmount = new BigDecimal(amount);
            return this;
        }

        QueryBuilder maxAmount(String amount) {
            this.maxAmount = new BigDecimal(amount);
            return this;
        }

        QueryBuilder page(int page, int size) {
            this.page = page;
            this.size = size;
            return this;
        }

        QueryBuilder sort(TransactionSortField sortBy, Sort.Direction direction) {
            this.sortBy = sortBy;
            this.direction = direction;
            return this;
        }

        TransactionHistoryQuery build() {
            return new TransactionHistoryQuery(accountId, from, to, type, status, minAmount, maxAmount,
                    page, size, sortBy, direction);
        }
    }
}
