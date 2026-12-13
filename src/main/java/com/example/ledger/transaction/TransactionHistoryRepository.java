package com.example.ledger.transaction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Account history in plain SQL.
 * <p>
 * An account appears either as source or as target, so the natural query is
 * {@code WHERE source = ? OR target = ? ORDER BY created_at DESC LIMIT n}. With a large table PostgreSQL
 * often answers that by walking the global created_at index backwards and filtering, which is fast
 * for busy accounts but takes hundreds of milliseconds for quiet ones. Here each side is a separate
 * branch that reads its own (account, created_at, id) index in order and stops after
 * offset + size rows; the two short lists are then merged. Cost depends on the page, not the table.
 */
@Repository
public class TransactionHistoryRepository {

    private static final String COLUMNS = """
            reference_no, type, status, source_account_id, target_account_id, amount, currency,
            source_balance_after, target_balance_after, failure_reason, initiated_by, created_at, id""";

    private final NamedParameterJdbcTemplate jdbc;

    public TransactionHistoryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Page<TransactionResponse> find(TransactionHistoryQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource("accountId", query.accountId());
        String filters = filters(query, params);
        String order = orderBy(query);
        int offset = query.page() * query.size();
        params.addValue("branchLimit", offset + query.size())
                .addValue("limit", query.size())
                .addValue("offset", offset);

        String sql = "SELECT " + COLUMNS + " FROM ("
                + " (SELECT " + COLUMNS + " FROM transactions WHERE source_account_id = :accountId" + filters
                + " ORDER BY " + order + " LIMIT :branchLimit)"
                + " UNION ALL"
                + " (SELECT " + COLUMNS + " FROM transactions WHERE target_account_id = :accountId" + filters
                + " ORDER BY " + order + " LIMIT :branchLimit)"
                + ") history ORDER BY " + order + " LIMIT :limit OFFSET :offset";
        List<TransactionResponse> content = jdbc.query(sql, params, rowMapper(query.accountId()));

        String countSql = "SELECT"
                + " (SELECT COUNT(*) FROM transactions WHERE source_account_id = :accountId" + filters + ")"
                + " + (SELECT COUNT(*) FROM transactions WHERE target_account_id = :accountId" + filters + ")";
        Long total = jdbc.queryForObject(countSql, params, Long.class);

        return new PageImpl<>(content, PageRequest.of(query.page(), query.size()), total == null ? 0 : total);
    }

    /** Optional filters, always as bind parameters. */
    private static String filters(TransactionHistoryQuery query, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>();
        if (query.from() != null) {
            conditions.add("created_at >= :from");
            params.addValue("from", OffsetDateTime.ofInstant(query.from(), ZoneOffset.UTC));
        }
        if (query.to() != null) {
            conditions.add("created_at < :to");
            params.addValue("to", OffsetDateTime.ofInstant(query.to(), ZoneOffset.UTC));
        }
        if (query.type() != null) {
            conditions.add("type = :type");
            params.addValue("type", query.type().name());
        }
        if (query.status() != null) {
            conditions.add("status = :status");
            params.addValue("status", query.status().name());
        }
        if (query.minAmount() != null) {
            conditions.add("amount >= :minAmount");
            params.addValue("minAmount", query.minAmount());
        }
        if (query.maxAmount() != null) {
            conditions.add("amount <= :maxAmount");
            params.addValue("maxAmount", query.maxAmount());
        }
        return conditions.stream().map(condition -> " AND " + condition).reduce("", String::concat);
    }

    /** Column and direction come from enums; "id" is the tie-breaker that keeps pages stable. */
    private static String orderBy(TransactionHistoryQuery query) {
        String direction = query.direction().isAscending() ? "ASC" : "DESC";
        return query.sortBy().column() + " " + direction + ", id " + direction;
    }

    private static RowMapper<TransactionResponse> rowMapper(Long accountId) {
        return (rs, rowNum) -> {
            Long source = nullableLong(rs, "source_account_id");
            Long target = nullableLong(rs, "target_account_id");
            boolean incoming = accountId.equals(target);
            BigDecimal balanceAfter = rs.getBigDecimal(incoming ? "target_balance_after" : "source_balance_after");
            return new TransactionResponse(
                    rs.getObject("reference_no", UUID.class),
                    TransactionType.valueOf(rs.getString("type")),
                    TransactionStatus.valueOf(rs.getString("status")),
                    source,
                    target,
                    rs.getBigDecimal("amount"),
                    rs.getString("currency"),
                    incoming ? "IN" : "OUT",
                    balanceAfter,
                    rs.getString("failure_reason"),
                    rs.getString("initiated_by"),
                    rs.getObject("created_at", OffsetDateTime.class).toInstant());
        };
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
