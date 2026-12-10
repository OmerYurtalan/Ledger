package com.example.ledger.account;

import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.common.ErrorCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private static Account newAccount() {
        return new Account(1L, "TR000000000000000000000001", "TRY");
    }

    @Test
    void newAccountStartsWithZeroBalanceAndIsActive() {
        Account account = newAccount();

        assertThat(account.getBalance()).isEqualByComparingTo("0");
        assertThat(account.isActive()).isTrue();
    }

    @Test
    void creditIncreasesBalance() {
        Account account = newAccount();

        account.credit(new BigDecimal("100.50"));
        account.credit(new BigDecimal("0.25"));

        assertThat(account.getBalance()).isEqualByComparingTo("100.75");
    }

    @Test
    void debitDecreasesBalance() {
        Account account = newAccount();
        account.credit(new BigDecimal("100.00"));

        account.debit(new BigDecimal("40.10"));

        assertThat(account.getBalance()).isEqualByComparingTo("59.90");
    }

    @Test
    void debitOfExactBalanceIsAllowed() {
        Account account = newAccount();
        account.credit(new BigDecimal("10.00"));

        account.debit(new BigDecimal("10.00"));

        assertThat(account.getBalance()).isEqualByComparingTo("0");
    }

    @Test
    void debitBeyondBalanceIsRejectedAndLeavesBalanceUntouched() {
        Account account = newAccount();
        account.credit(new BigDecimal("10.00"));

        assertThatThrownBy(() -> account.debit(new BigDecimal("10.01")))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INSUFFICIENT_FUNDS));
        assertThat(account.getBalance()).isEqualByComparingTo("10.00");
    }

    @Test
    void nonPositiveAmountsAreRejected() {
        Account account = newAccount();

        assertThatThrownBy(() -> account.credit(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.credit(new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.debit(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void inactiveAccountFailsActivityCheckUntilReactivated() {
        Account account = newAccount();
        account.deactivate();

        assertThatThrownBy(account::assertActive)
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.INSUFFICIENT_FUNDS == null ? null : ErrorCode.ACCOUNT_INACTIVE));

        account.activate();
        account.assertActive();
    }
}
