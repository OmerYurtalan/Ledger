package com.example.ledger.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Response models of the reporting API. Time ranges are [from, to). */
public final class ReportDtos {

    private ReportDtos() {
    }

    /** System-wide money in/out for one currency. Only SUCCESS transactions are counted. */
    public record FlowSummary(
            Instant from,
            Instant to,
            String currency,
            BigDecimal totalInflow,
            BigDecimal totalOutflow,
            BigDecimal netFlow,
            BigDecimal transferVolume) {
    }

    public record PeriodicRow(
            LocalDate periodStart,
            long totalCount,
            long successCount,
            long failedCount,
            BigDecimal depositTotal,
            BigDecimal withdrawalTotal,
            BigDecimal transferTotal) {
    }

    public record PeriodicReport(
            ReportPeriod period,
            Instant from,
            Instant to,
            String currency,
            List<PeriodicRow> rows) {
    }

    /** Raw per-account sums straight from SQL. */
    public record AccountFlowTotals(
            BigDecimal deposits,
            BigDecimal withdrawals,
            BigDecimal transfersIn,
            BigDecimal transfersOut,
            long successfulCount,
            long failedCount) {
    }

    public record AccountStatement(
            Long accountId,
            String currency,
            Instant from,
            Instant to,
            BigDecimal depositTotal,
            BigDecimal withdrawalTotal,
            BigDecimal transferInTotal,
            BigDecimal transferOutTotal,
            BigDecimal totalIn,
            BigDecimal totalOut,
            BigDecimal netChange,
            long successfulCount,
            long failedCount) {
    }

    public record FailureReasonCount(String reason, long count) {
    }

    public record StatusStats(
            Instant from,
            Instant to,
            long total,
            long successCount,
            long failedCount,
            long pendingCount,
            BigDecimal successRatePercent,
            List<FailureReasonCount> topFailureReasons) {
    }
}
