-- Audit trail: who started each money movement ("admin" or "customer:<id>").
-- Nullable: rows written before this version (and internal/test postings) have no recorded caller.
-- The append-only triggers (V2) still forbid changing it afterwards.
ALTER TABLE transactions ADD COLUMN initiated_by VARCHAR(32);
