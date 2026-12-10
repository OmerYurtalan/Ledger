package com.example.ledger.report;

import com.example.ledger.report.ReportDtos.AccountFlowTotals;
import com.example.ledger.report.ReportDtos.FailureReasonCount;
import com.example.ledger.report.ReportDtos.PeriodicRow;
import com.example.ledger.transaction.TransactionType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregations are done in SQL (GROUP BY / FILTER) so the database does the counting and only
 * a handful of rows reach the JVM, no matter how many transactions exist.
 */
@Repository
public class ReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ReportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<TransactionType, BigDecimal> successfulTotalsByType(String currency, Instant from, Instant to) {
        String sql = """
                SELECT type, COALESCE(SUM(amount), 0) AS total
                FROM transactions
                WHERE status = 'SUCCESS' AND currency = :currency
                  AND created_at >= :from AND created_at < :to
                GROUP BY type
                """;
        MapSqlParameterSource params = range(from, to).addValue("currency", currency);
        Map<TransactionType, BigDecimal> totals = new EnumMap<>(TransactionType.class);
        jdbc.query(sql, params, (rs, rowNum) -> Map.entry(
                        TransactionType.valueOf(rs.getString("type")), rs.getBigDecimal("total")))
                .forEach(entry -> totals.put(entry.getKey(), entry.getValue()));
        return totals;
    }

    public List<PeriodicRow> periodic(String currency, String sqlUnit, Instant from, Instant to) {
        String sql = """
                SELECT date_trunc(CAST(:unit AS text), created_at AT TIME ZONE 'UTC') AS period_start,
                       COUNT(*) AS total_count,
                       COUNT(*) FILTER (WHERE status = 'SUCCESS') AS success_count,
                       COUNT(*) FILTER (WHERE status = 'FAILED') AS failed_count,
                       COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'DEPOSIT'), 0) AS deposit_total,
                       COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'WITHDRAW'), 0) AS withdrawal_total,
                       COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'TRANSFER'), 0) AS transfer_total
                FROM transactions
                WHERE currency = :currency AND created_at >= :from AND created_at < :to
                GROUP BY 1
                ORDER BY 1
                """;
        MapSqlParameterSource params = range(from, to).addValue("currency", currency).addValue("unit", sqlUnit);
        return jdbc.query(sql, params, (rs, rowNum) -> new PeriodicRow(
                rs.getObject("period_start", LocalDateTime.class).toLocalDate(),
                rs.getLong("total_count"),
                rs.getLong("success_count"),
                rs.getLong("failed_count"),
                rs.getBigDecimal("deposit_total"),
                rs.getBigDecimal("withdrawal_total"),
                rs.getBigDecimal("transfer_total")));
    }

    public AccountFlowTotals accountFlow(Long accountId, Instant from, Instant to) {
        String sql = """
                SELECT
                  COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'DEPOSIT'), 0) AS deposits,
                  COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'WITHDRAW'), 0) AS withdrawals,
                  COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'TRANSFER'
                                               AND target_account_id = :accountId), 0) AS transfers_in,
                  COALESCE(SUM(amount) FILTER (WHERE status = 'SUCCESS' AND type = 'TRANSFER'
                                               AND source_account_id = :accountId), 0) AS transfers_out,
                  COUNT(*) FILTER (WHERE status = 'SUCCESS') AS successful,
                  COUNT(*) FILTER (WHERE status = 'FAILED') AS failed
                FROM transactions
                WHERE (source_account_id = :accountId OR target_account_id = :accountId)
                  AND created_at >= :from AND created_at < :to
                """;
        MapSqlParameterSource params = range(from, to).addValue("accountId", accountId);
        return jdbc.queryForObject(sql, params, (rs, rowNum) -> new AccountFlowTotals(
                rs.getBigDecimal("deposits"),
                rs.getBigDecimal("withdrawals"),
                rs.getBigDecimal("transfers_in"),
                rs.getBigDecimal("transfers_out"),
                rs.getLong("successful"),
                rs.getLong("failed")));
    }

    public Map<String, Long> countsByStatus(Instant from, Instant to) {
        String sql = """
                SELECT status, COUNT(*) AS cnt
                FROM transactions
                WHERE created_at >= :from AND created_at < :to
                GROUP BY status
                """;
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query(sql, range(from, to), (rs, rowNum) -> Map.entry(rs.getString("status"), rs.getLong("cnt")))
                .forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }

    public List<FailureReasonCount> topFailureReasons(Instant from, Instant to, int limit) {
        String sql = """
                SELECT failure_reason, COUNT(*) AS cnt
                FROM transactions
                WHERE status = 'FAILED' AND created_at >= :from AND created_at < :to
                GROUP BY failure_reason
                ORDER BY cnt DESC, failure_reason
                LIMIT :limit
                """;
        MapSqlParameterSource params = range(from, to).addValue("limit", limit);
        return jdbc.query(sql, params,
                (rs, rowNum) -> new FailureReasonCount(rs.getString("failure_reason"), rs.getLong("cnt")));
    }

    private static MapSqlParameterSource range(Instant from, Instant to) {
        return new MapSqlParameterSource()
                .addValue("from", OffsetDateTime.ofInstant(from, ZoneOffset.UTC))
                .addValue("to", OffsetDateTime.ofInstant(to, ZoneOffset.UTC));
    }
}
