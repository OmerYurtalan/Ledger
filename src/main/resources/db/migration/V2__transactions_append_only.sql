-- The transaction log must never lose history: rows cannot be deleted, truncated,
-- or modified once they reach a final status (only PENDING rows may still change state).
CREATE FUNCTION forbid_transaction_mutation() RETURNS trigger AS $$
BEGIN
    IF TG_OP IN ('DELETE', 'TRUNCATE') THEN
        RAISE EXCEPTION 'transactions are append-only: % is not allowed', TG_OP;
END IF;
    IF OLD.status <> 'PENDING' THEN
        RAISE EXCEPTION 'transactions are append-only: finalized rows cannot be updated';
END IF;
RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_transactions_append_only
    BEFORE UPDATE OR DELETE ON transactions
    FOR EACH ROW EXECUTE FUNCTION forbid_transaction_mutation();

CREATE TRIGGER trg_transactions_no_truncate
    BEFORE TRUNCATE ON transactions
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_transaction_mutation();
