package com.example.ledger;

import com.example.ledger.account.AccountResponse;
import com.example.ledger.account.OpenAccountRequest;
import com.example.ledger.common.BusinessRuleException;
import com.example.ledger.customer.CustomerRequest;
import com.example.ledger.customer.CustomerResponse;
import com.example.ledger.report.ReportDtos.AccountStatement;
import com.example.ledger.report.ReportDtos.FlowSummary;
import com.example.ledger.report.ReportDtos.PeriodicReport;
import com.example.ledger.report.ReportDtos.PeriodicRow;
import com.example.ledger.report.ReportDtos.StatusStats;
import com.example.ledger.report.ReportPeriod;
import com.example.ledger.report.ReportService;
import com.example.ledger.transaction.MovementCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reports against a real database. The fixture uses its own currency (XTS, the ISO code reserved
 * for testing) so system-wide totals are not affected by rows other test classes created.
 * Fixture: A gets 1000 and 200, withdraws 150, sends 300 to B, and fails to withdraw 5000.
 */
class ReportIT extends IntegrationTestBase {

    private static final String CURRENCY = "XTS";

    @Autowired
    private ReportService reports;

    private Instant from;
    private AccountResponse a;
    private AccountResponse b;

    @BeforeEach
    void createMovements() {
        from = Instant.now();
        a = openAccount();
        b = openAccount();
        movements.execute(MovementCommand.deposit(a.id(), new BigDecimal("1000.00"), null));
        movements.execute(MovementCommand.deposit(a.id(), new BigDecimal("200.00"), null));
        movements.execute(MovementCommand.withdraw(a.id(), new BigDecimal("150.00"), null));
        movements.execute(MovementCommand.transfer(a.id(), b.id(), new BigDecimal("300.00"), null));
        try {
            movements.execute(MovementCommand.withdraw(a.id(), new BigDecimal("5000.00"), null));
        } catch (BusinessRuleException expected) {
            // stays in the ledger as FAILED
        }
    }

    @Test
    void summaryCountsOnlySuccessfulMoneyInAndOut() {
        FlowSummary summary = reports.summary(from, later(), CURRENCY);

        assertThat(summary.totalInflow()).isEqualByComparingTo("1200.00");
        assertThat(summary.totalOutflow()).as("the failed 5000 is not counted").isEqualByComparingTo("150.00");
        assertThat(summary.netFlow()).isEqualByComparingTo("1050.00");
        assertThat(summary.transferVolume()).isEqualByComparingTo("300.00");
    }

    @Test
    void dailyReportCountsEveryMovementOnceAndSplitsAmountsByType() {
        PeriodicReport report = reports.periodic(ReportPeriod.DAILY, from, later(), CURRENCY);

        // Normally one row (today); summing keeps the test correct even when it runs across midnight UTC.
        assertThat(report.rows()).isNotEmpty().allSatisfy(row ->
                assertThat(row.periodStart()).isAfterOrEqualTo(LocalDate.now(ZoneOffset.UTC).minusDays(1)));
        assertThat(report.rows().stream().mapToLong(PeriodicRow::totalCount).sum()).isEqualTo(5);
        assertThat(report.rows().stream().mapToLong(PeriodicRow::successCount).sum()).isEqualTo(4);
        assertThat(report.rows().stream().mapToLong(PeriodicRow::failedCount).sum()).isEqualTo(1);
        assertThat(sum(report, PeriodicRow::depositTotal)).isEqualByComparingTo("1200.00");
        assertThat(sum(report, PeriodicRow::withdrawalTotal)).isEqualByComparingTo("150.00");
        assertThat(sum(report, PeriodicRow::transferTotal)).isEqualByComparingTo("300.00");
    }

    @Test
    void accountStatementSeparatesIncomingAndOutgoingMoney() {
        AccountStatement statementA = reports.accountStatement(a.id(), from, later());
        AccountStatement statementB = reports.accountStatement(b.id(), from, later());

        assertThat(statementA.totalIn()).isEqualByComparingTo("1200.00");
        assertThat(statementA.totalOut()).isEqualByComparingTo("450.00");
        assertThat(statementA.netChange()).as("matches the balance change")
                .isEqualByComparingTo(balanceOf(a.id()));
        assertThat(statementA.failedCount()).isEqualTo(1);
        assertThat(statementB.transferInTotal()).isEqualByComparingTo("300.00");
        assertThat(statementB.transferOutTotal()).isEqualByComparingTo("0");
    }

    @Test
    void statusStatisticsIncludeFailureReasons() {
        StatusStats stats = reports.statusStats(from, later());

        assertThat(stats.successCount()).isGreaterThanOrEqualTo(4);
        assertThat(stats.failedCount()).isGreaterThanOrEqualTo(1);
        assertThat(stats.topFailureReasons()).anySatisfy(reason ->
                assertThat(reason.reason()).contains("Insufficient funds"));
        assertThat(stats.successRatePercent()).isBetween(BigDecimal.ZERO, new BigDecimal("100"));
    }

    private AccountResponse openAccount() {
        CustomerResponse customer = customerService.create(
                new CustomerRequest("Report User", "report-" + UUID.randomUUID() + "@example.com"));
        return accountService.open(customer.id(), new OpenAccountRequest(CURRENCY));
    }

    private static BigDecimal sum(PeriodicReport report, Function<PeriodicRow, BigDecimal> column) {
        return report.rows().stream().map(column).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Instant later() {
        return Instant.now().plus(1, ChronoUnit.MINUTES);
    }
}
