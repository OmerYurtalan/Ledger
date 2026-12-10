-- Per-customer API keys. Only the SHA-256 hash is stored; the key itself is shown once when issued.
ALTER TABLE customers ADD COLUMN api_key_hash VARCHAR(64) UNIQUE;
