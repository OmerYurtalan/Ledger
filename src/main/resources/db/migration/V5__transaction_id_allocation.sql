-- The application reserves transaction ids in blocks of 50 (Hibernate pooled optimizer), which
-- allows JDBC batch inserts for bulk postings. The column default (nextval) keeps working for SQL inserts.
ALTER SEQUENCE transactions_id_seq INCREMENT BY 50;
