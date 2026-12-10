package com.example.ledger.transaction;

import com.example.ledger.account.Account;
import com.example.ledger.account.AccountRepository;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ErrorCode;
import com.example.ledger.common.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostingServiceTest {

    @Mock
    private AccountRepository accounts;
    @Mock
    private TransactionRepository transactions;

    private PostingService posting;

    @BeforeEach
    void setUp() {
        posting = new PostingService(accounts, transactions);
    }

    private static Account account(long id, String currency, String balance) {
        Account account = new Account(1L, "TR" + id, currency);
        ReflectionTestUtils.setField(account, "id", id);
        if (new BigDecimal(balance).signum() > 0) {
            account.credit(new BigDecimal(balance));
        }
        return account;
    }

    private void echoSavedTransaction() {
        when(transactions.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void transferMovesMoneyAndRecordsBalancesAfter() {
        Account source = account(1, "TRY", "100.00");
        Account target = account(2, "TRY", "50.00");
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(source, target));
        echoSavedTransaction();

        FinancialTransaction tx = posting.post(MovementCommand.transfer(1L, 2L, new BigDecimal("30.00"), "k1"));

        assertThat(source.getBalance()).isEqualByComparingTo("70.00");
        assertThat(target.getBalance()).isEqualByComparingTo("80.00");
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(tx.balanceAfterFor(1L)).isEqualByComparingTo("70.00");
        assertThat(tx.balanceAfterFor(2L)).isEqualByComparingTo("80.00");
        assertThat(tx.getReferenceNo()).isNotNull();
    }

    @Test
    void accountsAreAlwaysLockedInAscendingIdOrderRegardlessOfTransferDirection() {
        Account low = account(1, "TRY", "50.00");
        Account high = account(2, "TRY", "100.00");
        // Stub only matches when the ids are passed as [1, 2]; transfer direction is 2 -> 1.
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(low, high));
        echoSavedTransaction();

        posting.post(MovementCommand.transfer(2L, 1L, new BigDecimal("10.00"), null));

        assertThat(high.getBalance()).isEqualByComparingTo("90.00");
        assertThat(low.getBalance()).isEqualByComparingTo("60.00");
    }

    @Test
    void transferWithInsufficientFundsChangesNothingAndSavesNothing() {
        Account source = account(1, "TRY", "10.00");
        Account target = account(2, "TRY", "0");
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(source, target));

        assertThatThrownBy(() -> posting.post(MovementCommand.transfer(1L, 2L, new BigDecimal("10.01"), null)))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INSUFFICIENT_FUNDS));

        assertThat(source.getBalance()).isEqualByComparingTo("10.00");
        assertThat(target.getBalance()).isEqualByComparingTo("0");
        verify(transactions, never()).saveAndFlush(any());
    }

    @Test
    void transferToInactiveAccountIsRejected() {
        Account source = account(1, "TRY", "100.00");
        Account target = account(2, "TRY", "0");
        target.deactivate();
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(source, target));

        assertThatThrownBy(() -> posting.post(MovementCommand.transfer(1L, 2L, new BigDecimal("5.00"), null)))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.ACCOUNT_INACTIVE));
        assertThat(source.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void transferBetweenDifferentCurrenciesIsRejected() {
        Account source = account(1, "TRY", "100.00");
        Account target = account(2, "USD", "0");
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(source, target));

        assertThatThrownBy(() -> posting.post(MovementCommand.transfer(1L, 2L, new BigDecimal("5.00"), null)))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.CURRENCY_MISMATCH));
        assertThat(source.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void unknownAccountIsReportedAsNotFound() {
        Account onlySource = account(1, "TRY", "100.00");
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(onlySource));

        assertThatThrownBy(() -> posting.post(MovementCommand.transfer(1L, 2L, new BigDecimal("5.00"), null)))
                .isInstanceOfSatisfying(ResourceNotFoundException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));
        assertThat(onlySource.getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void depositCreditsTheAccount() {
        Account target = account(1, "TRY", "0");
        when(accounts.lockAllByIdIn(List.of(1L))).thenReturn(List.of(target));
        echoSavedTransaction();

        FinancialTransaction tx = posting.post(MovementCommand.deposit(1L, new BigDecimal("25.50"), null));

        assertThat(target.getBalance()).isEqualByComparingTo("25.50");
        assertThat(tx.getType()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(tx.getSourceAccountId()).isNull();
        assertThat(tx.getTargetAccountId()).isEqualTo(1L);
    }

    @Test
    void withdrawalDebitsTheAccountAndRejectsOverdraft() {
        Account source = account(1, "TRY", "20.00");
        when(accounts.lockAllByIdIn(List.of(1L))).thenReturn(List.of(source));
        echoSavedTransaction();

        posting.post(MovementCommand.withdraw(1L, new BigDecimal("15.00"), null));
        assertThat(source.getBalance()).isEqualByComparingTo("5.00");

        assertThatThrownBy(() -> posting.post(MovementCommand.withdraw(1L, new BigDecimal("5.01"), null)))
                .isInstanceOf(BusinessRuleException.class);
        assertThat(source.getBalance()).isEqualByComparingTo("5.00");
    }

    @Test
    void batchLocksAllAccountsOnceInAscendingOrderAndAppliesItemsInSequence() {
        Account a = account(1, "TRY", "100.00");
        Account b = account(2, "TRY", "0");
        Account c = account(3, "TRY", "0");
        when(accounts.lockAllByIdIn(List.of(1L, 2L, 3L))).thenReturn(List.of(a, b, c));
        when(transactions.saveAllAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // Items name the accounts as 1, 3, 2; they are still locked as [1, 2, 3] in one query.
        List<FinancialTransaction> saved = posting.postAll(List.of(
                MovementCommand.transfer(1L, 3L, new BigDecimal("60.00"), null),
                MovementCommand.transfer(1L, 2L, new BigDecimal("40.00"), null)));

        assertThat(saved).hasSize(2);
        assertThat(a.getBalance()).isEqualByComparingTo("0.00");
        assertThat(b.getBalance()).isEqualByComparingTo("40.00");
        assertThat(c.getBalance()).isEqualByComparingTo("60.00");
    }

    @Test
    void batchReportsTheIndexOfTheItemThatBrokeARule() {
        Account a = account(1, "TRY", "50.00");
        Account b = account(2, "TRY", "0");
        when(accounts.lockAllByIdIn(List.of(1L, 2L))).thenReturn(List.of(a, b));

        assertThatThrownBy(() -> posting.postAll(List.of(
                MovementCommand.transfer(1L, 2L, new BigDecimal("30.00"), null),
                MovementCommand.transfer(1L, 2L, new BigDecimal("30.00"), null))))
                .isInstanceOfSatisfying(BatchItemRejectedException.class, ex -> {
                    assertThat(ex.getIndex()).isEqualTo(1);
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);
                });
        verify(transactions, never()).saveAllAndFlush(any());
    }
}
