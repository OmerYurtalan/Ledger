package com.example.ledger.report;

/** Aggregation bucket; the value is the matching PostgreSQL date_trunc unit (weeks start on Monday). */
public enum ReportPeriod {
    DAILY("day"),
    WEEKLY("week"),
    MONTHLY("month");

    private final String sqlUnit;

    ReportPeriod(String sqlUnit) {
        this.sqlUnit = sqlUnit;
    }

    public String sqlUnit() {
        return sqlUnit;
    }
}
