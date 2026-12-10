package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The append-only rule must hold even for raw SQL that bypasses the application code. */
class TransactionLogIT extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    private long rowCount(Long accountId) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE target_account_id = ?", Long.class, accountId);
        return count == null ? 0 : count;
    }

    @Test
    void deleteIsRejectedByTheDatabase() {
        AccountResponse account = newFundedAccount("10.00");

        assertThatThrownBy(() -> jdbc.update("DELETE FROM transactions WHERE target_account_id = ?", account.id()))
                .hasMessageContaining("append-only");

        assertThat(rowCount(account.id())).isEqualTo(1);
    }

    @Test
    void finalizedRowsCannotBeUpdated() {
        AccountResponse account = newFundedAccount("10.00");

        assertThatThrownBy(() -> jdbc.update("UPDATE transactions SET amount = 1 WHERE target_account_id = ?", account.id()))
                .hasMessageContaining("append-only");

        assertThat(ledgerNet(account.id())).isEqualByComparingTo("10.00");
    }

    @Test
    void truncateIsRejectedByTheDatabase() {
        AccountResponse account = newFundedAccount("10.00");

        assertThatThrownBy(() -> jdbc.execute("TRUNCATE TABLE transactions"))
                .hasMessageContaining("append-only");

        assertThat(rowCount(account.id())).isEqualTo(1);
    }
}
