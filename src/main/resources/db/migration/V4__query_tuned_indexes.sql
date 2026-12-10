-- Indexes reshaped after looking at the real query plans (EXPLAIN ANALYZE, see docs/ARCHITECTURE.md).

-- Account history: WHERE source_account_id = ? / target_account_id = ? ORDER BY created_at DESC, id DESC.
-- Adding "id" matches the API's tie-breaker, so a page is read straight from the index without a sort.
DROP INDEX idx_tx_source_created;
DROP INDEX idx_tx_target_created;
CREATE INDEX idx_tx_source_created ON transactions (source_account_id, created_at DESC, id DESC)
    WHERE source_account_id IS NOT NULL;
CREATE INDEX idx_tx_target_created ON transactions (target_account_id, created_at DESC, id DESC)
    WHERE target_account_id IS NOT NULL;

-- Summary and periodic reports: currency + time range, summing amount by type/status.
-- INCLUDE makes it a covering index, so these aggregations can run as index-only scans.
DROP INDEX idx_tx_currency_created;
CREATE INDEX idx_tx_currency_created ON transactions (currency, created_at) INCLUDE (type, status, amount);

-- Status statistics: counts per status over a time range, also index-only.
DROP INDEX idx_tx_created;
CREATE INDEX idx_tx_created ON transactions (created_at) INCLUDE (status);

-- Top failure reasons: failed rows are a small fraction of the table, a partial index keeps this tiny.
CREATE INDEX idx_tx_failed_created ON transactions (created_at) INCLUDE (failure_reason)
    WHERE status = 'FAILED';
